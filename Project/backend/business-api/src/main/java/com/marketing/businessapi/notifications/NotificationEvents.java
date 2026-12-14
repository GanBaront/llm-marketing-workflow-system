package com.marketing.businessapi.notifications;

import com.marketing.businessapi.catalog.CatalogModels.ProductFact;
import com.marketing.businessapi.generation.GenerationModels.CreateTaskResponse;
import com.marketing.businessapi.knowledge.KnowledgeModels.Detail;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import java.util.*;

@RestControllerAdvice
class NotificationEvents implements ResponseBodyAdvice<Object> {
    private final ObjectProvider<Inbox> provider;
    private final String admin;
    private final ObjectProvider<PlatformTransactionManager> transactions;
    private final Set<String> reviewers = new HashSet<>();

    NotificationEvents(ObjectProvider<Inbox> provider,ObjectProvider<PlatformTransactionManager> transactions,@Value("${APP_ADMIN_USER_ID:}") String admin,
                       @Value("${app.knowledge.reviewer-ids:}") String reviewers) {
        this.provider=provider;
        this.transactions=transactions;
        this.admin=admin.strip();
        this.reviewers.add(this.admin);
        for (String id:reviewers.split(",")) this.reviewers.add(id.strip());
    }

    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return method.getContainingClass().getPackageName().startsWith("com.marketing.businessapi.");
    }

    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType type,
             Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(request instanceof ServletServerHttpRequest servlet) || request.getMethod()==HttpMethod.GET) return body;
        var req=servlet.getServletRequest();
        if (!(req.getAttribute("authenticatedUserId") instanceof String user)) return body;
        try {
            var inbox=provider.getIfAvailable();
            if (inbox==null) return body;
            boolean workflow=req.getParameter("workflowProject")!=null;
            String group=UUID.randomUUID().toString();
            if (body instanceof CreateTaskResponse task) track(inbox,user,task,group,workflow);
            if (body instanceof List<?> batch && !batch.isEmpty() && batch.getFirst() instanceof CreateTaskResponse)
                new TransactionTemplate(transactions.getObject()).executeWithoutResult(status->{
                    for (Object item:batch) if(item instanceof CreateTaskResponse task) track(inbox,user,task,group,workflow);
                });
            if (body instanceof ProductFact fact && !fact.confirmed()) {
                inbox.send(user,"fact:"+fact.id()+":"+fact.updatedAt(),"FACT","商品资料待确认",
                    "请核对商品资料「"+fact.name()+"」","/products?facts="+fact.productId(),false);
            }
            if (body instanceof Detail detail && req.getRequestURI().endsWith("/actions")) knowledge(inbox,detail);
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(getClass()).warn("消息事件记录失败，业务结果已保留：{}",e.getClass().getSimpleName());
        }
        return body;
    }

    private void track(Inbox inbox,String user,CreateTaskResponse task,String group,boolean workflow) {
        inbox.db.update("""
            INSERT INTO notification_tasks(task_id,owner_id,batch_id,workflow) VALUES(?,?,?,?)
            ON DUPLICATE KEY UPDATE batch_id=?,done=0,workflow=?
            """,task.taskId(),user,group,workflow,group,workflow);
    }

    private void knowledge(Inbox inbox,Detail detail) {
        var article=detail.article();
        for (var v:detail.versions()) {
            if(v.version()!=article.latestVersion()) continue;
            String key="knowledge:"+article.id()+":"+v.version()+":"+v.revision()+":"+v.status();
            String path="/knowledge?article="+article.id();
            String text="「"+v.title()+"」第 "+v.version()+" 版";
            switch(v.status()) {
                case PENDING -> {
                    var recipients=new HashSet<>(reviewers);
                    inbox.db.query("SELECT user_id,administrator,can_review FROM user_settings",r->{
                        String id=r.getString(1);
                        if(r.getBoolean(2)||r.getBoolean(3))recipients.add(id);
                        else if(r.getObject(3)!=null&&!id.equals(admin))recipients.remove(id);
                    });
                    recipients.forEach(id->inbox.send(id,key,"KNOW_PENDING","知识条目待审核",text,path,false));
                }
                case APPROVED, REJECTED -> inbox.send(v.authorId(),key,"KNOW_RESULT",
                    v.status().name().equals("APPROVED")?"知识审核通过":"知识已退回",text,path,false);
                case PUBLISHED -> {
                    inbox.send(v.authorId(),key,"KNOW_PUBLISHED","知识已发布",text,path,false);
                    inbox.send(admin,key,"KNOW_PUBLISHED","知识已发布",text,path,false);
                }
                default -> { }
            }
        }
    }
}

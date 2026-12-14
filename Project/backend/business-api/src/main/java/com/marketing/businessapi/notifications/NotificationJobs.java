package com.marketing.businessapi.notifications;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
@EnableScheduling
class NotificationJobs {
    private final Inbox inbox;
    private final String admin;
    NotificationJobs(Inbox inbox,@Value("${APP_ADMIN_USER_ID:}") String admin) {
        this.inbox=inbox;
        this.admin=admin.strip();
    }
    record Task(String id,String owner,boolean flow,String mode,String status,String code,String product,int outputs) {}

    @Scheduled(fixedDelay=4000)
    void process() {
        var groups=inbox.db.queryForList("""
            SELECT DISTINCT n.batch_id FROM notification_tasks n JOIN generation_tasks t USING(task_id)
            WHERE n.done=0 AND NOT EXISTS (
              SELECT 1 FROM notification_tasks s JOIN generation_tasks g USING(task_id)
              WHERE s.batch_id=n.batch_id AND g.status IN ('QUEUED','PROCESSING'))
            LIMIT 100
            """,String.class);
        for (String group:groups) {
            var tasks=inbox.db.query("""
                SELECT t.task_id,n.owner_id,n.workflow,t.mode,t.status,COALESCE(t.error_code,''),
                  COALESCE(p.name,''),(SELECT COUNT(*) FROM generation_candidates c WHERE c.task_id=t.task_id)
                FROM notification_tasks n JOIN generation_tasks t USING(task_id)
                LEFT JOIN products p ON p.product_id=t.product_id WHERE n.batch_id=?
                """,(r,i)->new Task(r.getString(1),r.getString(2),r.getBoolean(3),r.getString(4),
                    r.getString(5),r.getString(6),r.getString(7),r.getInt(8)),group);
            if (!tasks.isEmpty()) report(group,tasks);
            inbox.db.update("UPDATE notification_tasks SET done=1 WHERE batch_id=?",group);
        }
    }

    void report(String group,List<Task> tasks) {
        var failures=tasks.stream().filter(t->"FAILED".equals(t.status())).toList();
        long success=tasks.stream().filter(t->"SUCCEEDED".equals(t.status())).count();
        if (failures.isEmpty() && success==0) return;
        var t=failures.isEmpty()?tasks.stream().filter(a->"SUCCEEDED".equals(a.status())).findFirst().orElseThrow():failures.getFirst();
        String link="/tasks?taskId="+t.id();
        String prefix=t.product().isBlank()?"":"「"+t.product()+"」";
        String label=switch(t.mode()) {
            case "TEXT_ONLY" -> "宣传文案";
            case "IMAGE_ONLY" -> "商品图";
            case "REMIX" -> "参考样式";
            case "CUTOUT" -> "智能抠图";
            case "WATERMARK" -> "去除水印";
            default -> "产品精修";
        };
        if (!t.flow()) {
            String kind=switch(t.mode()) {
                case "TEXT_ONLY" -> "COPY";
                case "IMAGE_ONLY" -> "IMAGE";
                case "REMIX" -> "REMIX";
                default -> "PHOTO";
            };
            String title=label+"已完成";
            String text=prefix+(tasks.size()>1?"共 "+tasks.size()+" 项，完成 "+success+" 项":"点击查看生成结果");
            if (!failures.isEmpty()) {
                boolean partial=success>0 || t.outputs()>0;
                kind=partial?"PARTIAL":"FAILED";
                title=label+(partial?"部分完成":"失败");
                text=prefix+(tasks.size()>1?"完成 "+success+" 项，失败 "+failures.size()+" 项。":"")+"点击查看原因";
            }
            inbox.send(t.owner(),"task:"+group,kind,title,text,link,!failures.isEmpty());
        }
        if (failures.stream().anyMatch(a->a.code().matches("(AI_SERVICE|IMAGE_SERVICE|DASHSCOPE|IMAGE_MODEL)_(UNAVAILABLE|NOT_CONFIGURED|INVALID_RESPONSE|RATE_LIMIT|TIMEOUT)"))) {
            inbox.send(t.owner(),"service:"+group,"SERVICE","AI 服务异常","生成服务暂不可用，请查看任务详情",link,true);
        }
        if (t.mode().equals("TEXT_ONLY") && success>0) {
            String review="/reviews?taskId="+t.id();
            if(t.outputs()>0) {
                String body=prefix+"有 "+t.outputs()+" 条候选文案待审核";
                inbox.send(t.owner(),"pending:"+group,"PENDING","新增待审核文案",body,review,false);
                inbox.send(admin,"pending:"+group,"PENDING","新增待审核文案",body,review,false);
            }
            if (inbox.db.queryForObject("SELECT COUNT(*) FROM generation_quality_checks WHERE task_id=? AND passed=0",Long.class,t.id())>0)
                inbox.send(t.owner(),"quality:"+group,"RISK","文案质量提醒",prefix+"有质量检查未通过，请核实",link,true);
        }
    }

    @Scheduled(fixedDelay=10000)
    void reviews() {
        inbox.db.query("""
            SELECT n.owner_id,r.candidate_id,r.status,r.reviewed_at,t.task_id,p.name,
              CONCAT('review:',r.candidate_id,':',UNIX_TIMESTAMP(r.reviewed_at)) AS event_id
            FROM candidate_reviews r JOIN generation_candidates c USING(candidate_id)
            JOIN generation_tasks t USING(task_id) JOIN notification_tasks n USING(task_id)
            JOIN products p ON p.product_id=t.product_id WHERE t.mode='TEXT_ONLY'
            AND NOT EXISTS (SELECT 1 FROM app_notifications a WHERE a.owner_id=n.owner_id
              AND a.event_key=CONCAT('review:',r.candidate_id,':',UNIX_TIMESTAMP(r.reviewed_at)) COLLATE utf8mb4_unicode_ci)
            """,r->{
            boolean ok="APPROVED".equals(r.getString(3));
            inbox.send(r.getString(1),r.getString("event_id"),ok?"APPROVED":"REJECTED",
                ok?"文案审核通过":"文案已退回","「"+r.getString(6)+"」点击查看审核意见",
                "/reviews?taskId="+r.getString(5),false);
        });
    }

    @Scheduled(fixedDelay=60000)
    void campaigns() {
        for (String field:List.of("start_at","end_at")) {
            boolean start=field.equals("start_at");
            inbox.db.query("SELECT u.user_id,c.campaign_id,c.name,c."+field+",UNIX_TIMESTAMP(c."+field+") FROM marketing_campaigns c JOIN users u ON u.status='ACTIVE' "+
                "WHERE c.status "+(start?"IN ('DRAFT','ACTIVE')":"='ACTIVE'")+" AND c."+field+
                " > NOW() AND c."+field+" <= DATE_ADD(NOW(), INTERVAL 24 HOUR)"+
                " AND NOT EXISTS (SELECT 1 FROM app_notifications a WHERE a.owner_id=u.user_id"+
                " AND a.event_key=CONCAT('"+(start?"START":"END")+":',c.campaign_id,':',UNIX_TIMESTAMP(c."+field+")) COLLATE utf8mb4_unicode_ci)",r->{
                String kind=start?"START":"END";
                inbox.send(r.getString(1),kind+":"+r.getString(2)+":"+r.getString(5),kind,
                    start?"营销活动即将开始":"营销活动即将结束","「"+r.getString(3)+"」"+r.getString(4).substring(0,16),
                    "/campaigns?campaign="+r.getString(2),false);
            });
        }
    }
}

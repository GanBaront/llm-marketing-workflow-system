package com.marketing.businessapi.notifications;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import com.marketing.businessapi.workflow.ProjectController;
import com.marketing.businessapi.workspace.Workspace;
import com.marketing.businessapi.notifications.NotificationController.Report;
import com.marketing.businessapi.notifications.NotificationJobs.Task;
import com.marketing.businessapi.knowledge.KnowledgeModels.*;
import com.marketing.businessapi.catalog.CatalogModels.ProductFact;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.GenerationService;
import com.marketing.businessapi.generation.GenerationController;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="NOTIFICATION_TEST_MYSQL",matches="true")
class NotificationIT {
    @org.junit.jupiter.api.AfterEach void clear() { Workspace.clear(); }

    @Test void personalHasNoAuditMessagesAndTeamAccessChangesImmediately() {
        var ds=new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            var db=new JdbcTemplate(ds);
            var inbox=new Inbox(db);
            var api=new NotificationController(inbox,null);
            String user=UUID.randomUUID().toString(),org=UUID.randomUUID().toString(),dept=UUID.randomUUID().toString();
            db.update("INSERT INTO organizations(id,name) VALUES(?,'test')",org);
            db.update("INSERT INTO org_departments(id,organization_id,name) VALUES(?,?,'test')",dept,org);
            member(db,org,user,"REVIEWER");
            Workspace.bind(Workspace.personal(user,false));
            inbox.send(user,"personal","COPY","test","","/tasks",false);
            for(String kind : List.of("PENDING","APPROVED","REJECTED","KNOW_PENDING","KNOW_RESULT"))
                inbox.send(user,kind,kind,"test","","/reviews",false);
            assertEquals(1,inbox.page(user,0,"",false).unread());
            Workspace.bind(Workspace.team(org,"test",user,null,Set.of("REVIEWER"),false));
            assertEquals(0,inbox.page(user,0,"",false).unread());
            inbox.send(user,"review","PENDING","test","","/reviews",false);
            assertEquals(1,inbox.page(user,0,"",false).unread());
            Workspace.bind(Workspace.team(org,"test",user,null,Set.of("MEMBER"),false));
            assertEquals(0,inbox.page(user,0,"",false).unread());
            Workspace.bind(Workspace.team(org,"test",user,dept,Set.of("ADMIN"),false));
            assertEquals(0,inbox.page(user,0,"",false).unread());
            Workspace.bind(Workspace.team(org,"test",user,null,Set.of("REVIEWER"),false));
            api.read(user,Long.MAX_VALUE,true);
            assertEquals(0,inbox.page(user,0,"",false).unread());
            Workspace.bind(Workspace.personal(user,false));
            assertEquals(1,inbox.page(user,0,"",false).unread());
        });
    }

    private void member(JdbcTemplate db, String org, String user, String roles) {
        db.update("""
            INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at)
            VALUES(?,?,'USERNAME',?,NOW(),NOW())
            """,user,user,UUID.randomUUID().toString());
        db.update("INSERT INTO org_members(organization_id,user_id,roles) VALUES(?,?,?)",org,user,roles);
    }

    @Test void allNotificationKinds() {
        var ds=new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            var db=new JdbcTemplate(ds);
            var inbox=new Inbox(db);
            String user=UUID.randomUUID().toString();
            String id=UUID.randomUUID().toString();
            String reviewer=UUID.randomUUID().toString(),other=UUID.randomUUID().toString(),space="o:"+id;
            db.update("INSERT INTO organizations(id,name) VALUES(?,'test')",id);
            member(db,id,user,"OWNER");
            member(db,id,reviewer,"REVIEWER");
            member(db,id,other,"MEMBER");
            Workspace.bind(Workspace.team(id,"test",user,null,Set.of("OWNER"),false));
            db.update("INSERT INTO products(product_id,name,space_id) VALUES(?,'test',?)",id,space);
            db.update("""
                    INSERT INTO generation_tasks(task_id,product_id,mode,copy_tone,image_ratio,status,space_id,creator_id)
                    VALUES(?,?,'TEXT_ONLY','NONE','AUTO','SUCCEEDED',?,?)
                    """,id,id,space,user);
            db.update("INSERT INTO generation_candidates(candidate_id,task_id,hashtags) VALUES(?,?,JSON_ARRAY())",id,id);
            db.update("INSERT INTO generation_quality_checks(task_id,name,passed,message) VALUES(?,'test',0,'test')",id);
            db.update("INSERT INTO notification_tasks(task_id,owner_id,batch_id,workflow) VALUES(?,?,?,0)",id,user,id);
            var jobs=new NotificationJobs(inbox);
            jobs.process();
            db.update("INSERT INTO candidate_reviews(candidate_id,status,reviewed_at) VALUES(?,'APPROVED',NOW(3))",id);
            jobs.reviews();
            db.update("UPDATE candidate_reviews SET status='REJECTED',reviewed_at=DATE_ADD(NOW(3),INTERVAL 1 SECOND) WHERE candidate_id=?",id);
            jobs.reviews();
            var source=new Inbox.Scope(space,null);
            var ok=new Task(id,user,false,"REMIX","SUCCEEDED","","",1,source);
            var fail=new Task(id,user,false,"REMIX","FAILED","AI_SERVICE_UNAVAILABLE","",0,source);
            jobs.report("batch",List.of(ok,fail));
            jobs.report("fail",List.of(fail));
            for (String mode:List.of("IMAGE_ONLY","REMIX","CUTOUT"))
                jobs.report(mode,List.of(new Task(id,user,false,mode,"SUCCEEDED","","",1,source)));
            var projects=mock(ProjectController.class);
            var project=UUID.randomUUID();
            when(projects.get(user,project.toString())).thenReturn(new ProjectController.Project(project.toString(),"demo",1,null,true));
            var api=new NotificationController(inbox,projects);
            for (String scope:List.of("all","batch","single","partial"))
                api.workflow(user,new Report(UUID.randomUUID(),project,scope.equals("partial")?"batch":scope,
                    scope.equals("single")?0:1,scope.equals("single")||scope.equals("partial")?1:0,null));
            var beans=new StaticListableBeanFactory();
            beans.addBean("inbox",inbox);
            var events=new NotificationEvents(beans.getBeanProvider(Inbox.class),null);
            var req=new MockHttpServletRequest("POST","/knowledge/versions/1/actions");
            req.setAttribute("authenticatedUserId",user);
            var http=new ServletServerHttpRequest(req);
            for(Status state:List.of(Status.PENDING,Status.APPROVED,Status.PUBLISHED)) {
                var version=new Version(1,1,"test","","",state,user,"",null,null,null,null,null,null,null,null,null,false);
                var summary=new Summary(id,"general",false,"test",state,1,null,null);
                events.beforeBodyWrite(new Detail(summary,List.of(version),null),null,null,null,http,null);
            }
            events.beforeBodyWrite(new ProductFact(1,id,"test","","AI_INFERRED",false,null,null),null,null,null,http,null);
            db.update("""
                INSERT INTO marketing_campaigns(campaign_id,product_id,name,objective,target_audience,channels,theme,
                copy_tone,status,start_at,end_at,space_id) VALUES(?,?,'test','test','test',JSON_ARRAY(),'test','PROFESSIONAL',
                'ACTIVE',DATE_ADD(NOW(),INTERVAL 1 HOUR),DATE_ADD(NOW(),INTERVAL 2 HOUR),?)
                """,id,id,space);
            jobs.campaigns();
            jobs.campaigns();
            assertEquals(2,db.queryForObject("SELECT COUNT(DISTINCT kind) FROM app_notifications WHERE target=?",Integer.class,"/campaigns?campaign="+id));
            var kinds=inbox.page(user,0,"",false).items().stream().map(Inbox.Item::kind).collect(Collectors.toSet());
            assertEquals(Set.of("COPY","IMAGE","REMIX","PHOTO","FAILED","PARTIAL","SERVICE","FLOW_DONE","FLOW_FAILED",
                "FLOW_PARTIAL","FLOW_BATCH","APPROVED","REJECTED","RISK","FACT","KNOW_RESULT","KNOW_PUBLISHED","START","END"),kinds);
            Workspace.bind(Workspace.team(id,"test",reviewer,null,Set.of("REVIEWER"),false));
            assertEquals(Set.of("PENDING","KNOW_PENDING","START","END"),inbox.page(reviewer,0,"",false).items()
                    .stream().map(Inbox.Item::kind).collect(Collectors.toSet()));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM app_notifications WHERE owner_id=?",Integer.class,other));
        });
    }

    @Test void deliveryAndIsolation() {
        var ds=new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            var db=new JdbcTemplate(ds);
            var inbox=new Inbox(db);
            var api=new NotificationController(inbox,null);
            var jobs=new NotificationJobs(inbox);
            String user=UUID.randomUUID().toString(), other=UUID.randomUUID().toString();
            Workspace.bind(Workspace.personal(user,false));
            String task=UUID.randomUUID().toString();
            db.update("""
                INSERT INTO generation_tasks(task_id,mode,copy_tone,image_ratio,status,space_id,creator_id)
                VALUES(?,'REMIX','NONE','AUTO','SUCCEEDED',?,?)
                """,task,Workspace.key(),user);
            var beans=new StaticListableBeanFactory();
            beans.addBean("inbox",inbox);
            var advice=new NotificationEvents(beans.getBeanProvider(Inbox.class),null);
            var service=mock(GenerationService.class);
            when(service.createTask(any())).thenReturn(new CreateTaskResponse(task,TaskStatus.QUEUED,java.time.OffsetDateTime.now()));
            var mvc=MockMvcBuilders.standaloneSetup(new GenerationController(service,null),api)
                    .setControllerAdvice(advice).build();
            try {
                mvc.perform(post("/api/v1/generation-tasks").requestAttr("authenticatedUserId",user)
                    .contentType("application/json").content("""
                      {"productId":"p","mode":"TEXT_ONLY","copyTone":"PROFESSIONAL","imageRatio":"SQUARE_1_1"}
                      """)).andExpect(status().isAccepted());
            } catch(Exception e) {throw new AssertionError(e);}
            jobs.process();
            jobs.process();
            jobs.campaigns();
            jobs.reviews();
            try {
                mvc.perform(get("/api/v1/notifications").requestAttr("authenticatedUserId",user))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(1))
                    .andExpect(jsonPath("$.items[0].target").value("/tasks?taskId="+task));
            } catch(Exception e) {throw new AssertionError(e);}
            var page=inbox.page(user,0,"",true);
            assertEquals(1,page.unread());
            assertEquals("REMIX",page.items().getFirst().kind());
            api.read(other,page.latest(),true);
            assertEquals(0,inbox.page(other,0,"",false).items().size());
            assertEquals(1,inbox.page(user,0,"",true).unread());
            api.read(user,page.latest(),false);
            assertEquals(0,inbox.page(user,0,"",true).unread());
            api.preference(user,new NotificationController.Preference("FAILED",true));
            inbox.send(user,"a","FAILED","fail","test","/tasks",true);
            assertEquals(0,inbox.page(user,0,"",true).unread());
            api.preference(user,new NotificationController.Preference("FAILED",false));
            for(int i=0;i<2;i++)inbox.send(user,"b","FAILED","fail","test","/tasks",true);
            assertEquals(1,inbox.page(user,0,"FAILED",true).items().size());
            assertEquals(2,inbox.page(user,0,"",false).items().size());
        });
    }
}

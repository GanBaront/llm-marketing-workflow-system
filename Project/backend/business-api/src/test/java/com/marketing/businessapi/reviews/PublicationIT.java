package com.marketing.businessapi.reviews;

import com.marketing.businessapi.workspace.Workspace;
import com.marketing.businessapi.dashboard.DashboardController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="WORKSPACE_TEST_MYSQL",matches="true")
class PublicationIT {
    private final String org = UUID.randomUUID().toString();
    private final String id = UUID.randomUUID().toString();

    private void as(String user, String... roles) {
        Workspace.bind(Workspace.team(org,"test",user,"d1",Set.of(roles),false));
    }
    @AfterEach void clear() { Workspace.clear(); }

    @Test void teamPublicationRequiresIndependentReviewAndPersonalHasNoQueue() {
        var ds=new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            var db=new JdbcTemplate(ds);
            var api=new ReviewController(db);
            var dashboard=new DashboardController(db);
            var approve=new ReviewController.ReviewDecision("APPROVED","已核验");
            as("author","CREATOR","REVIEWER");
            db.update("INSERT INTO products(space_id,product_id,name) VALUES(?,?,'商品')",Workspace.key(),id);
            db.update("""
                INSERT INTO generation_tasks(space_id,creator_id,space_department,task_id,product_id,mode,copy_tone,image_ratio,status)
                VALUES(?,'author','d1',?,?,'TEXT_ONLY','NONE','AUTO','SUCCEEDED')
                """,Workspace.key(),id,id);
            db.update("INSERT INTO generation_candidates(candidate_id,task_id,hashtags) VALUES(?,?,JSON_ARRAY())",id,id);
            db.update("""
                INSERT INTO marketing_assets(asset_id,name,space_id,space_department,creator_id,media_type,mime_type,file_path,file_size)
                VALUES(?,'样图',?,'d1','author','IMAGE','image/png','unused',1)
                """,id,Workspace.key());
            assertEquals(2,dashboard.summary().pendingReviews());
            assertFalse(api.list("PENDING",1,20,id).items().getFirst().canDecide());
            assertThrows(ResponseStatusException.class,()->api.decide(id,approve));
            assertThrows(ResponseStatusException.class,()->api.decideImage(id,approve));
            as("operator","OPERATOR");
            assertThrows(ResponseStatusException.class,()->api.publish(id));
            assertThrows(ResponseStatusException.class,()->api.publishImage(id));
            assertThrows(ResponseStatusException.class,()->api.images("PENDING",1,20,""));
            Workspace.bind(Workspace.team(org,"test","admin","other",Set.of("ADMIN"),false));
            assertEquals(0,api.images("ALL",1,20,"").total());
            assertThrows(ResponseStatusException.class,()->api.decide(id,approve));
            as("reviewer","REVIEWER");
            assertEquals(1,api.images("PENDING",1,20,"").items().size());
            api.decide(id,approve);
            api.decideImage(id,approve);
            assertEquals(0,dashboard.summary().pendingReviews());
            assertThrows(ResponseStatusException.class,()->api.publish(id));
            as("operator","OPERATOR");
            api.publish(id);
            api.publishImage(id);
            assertTrue(api.list("APPROVED",1,20,id).items().getFirst().published());
            assertTrue(api.images("APPROVED",1,20,"").items().getFirst().published());
            assertThrows(ResponseStatusException.class,()->api.publishImage(id));
            Workspace.bind(Workspace.personal("author",false));
            assertThrows(ResponseStatusException.class,()->api.publish(id));
            assertThrows(ResponseStatusException.class,()->api.images("ALL",1,20,""));
            String local=UUID.randomUUID().toString();
            db.update("""
                INSERT INTO marketing_assets(asset_id,name,space_id,creator_id,media_type,mime_type,file_path,file_size)
                VALUES(?,'个人图',?,'author','IMAGE','image/png','unused',1)
                """,local,Workspace.key());
            api.publishImage(local);
            assertEquals(0,dashboard.summary().pendingReviews());
            assertEquals("DIRECT",db.queryForObject("SELECT status FROM image_reviews WHERE asset_id=?",String.class,local));
        });
    }
}

package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.image.ImageTaskStore;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="KNOWLEDGE_TEST_MYSQL",matches="true")
class TaskDeletionIT {
    @Test void deletesPartialOutputAndTaskWhileKeepingSource(@TempDir Path dir) throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        var db = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var controller = new TaskDeletionController(db,dir.toString());
        var store = new ImageTaskStore(db,null,null,dir.toString());
        String id = "qa_"+UUID.randomUUID(), src=id+"_src", out=id+"_out";
        Path root=Files.createDirectory(dir.resolve("materials"));
        try {
            for (String asset : new String[]{src,out}) {
                Files.write(root.resolve(asset+".png"),new byte[]{1});
                db.update("INSERT INTO marketing_assets(asset_id,name,media_type,mime_type,file_path,file_size) VALUES(?,?,'IMAGE','image/png',?,1)",asset,asset,asset+".png");
            }
            db.update("INSERT INTO generation_tasks(task_id,mode,copy_tone,image_ratio,status) VALUES(?,'IMAGE_ONLY','NONE','AUTO','PROCESSING')",id);
            db.update("INSERT INTO generation_image_inputs(task_id,reference_asset_id,brief) VALUES(?,?,JSON_OBJECT())",id,src);
            db.update("INSERT INTO generation_image_outputs(task_id,image_role,asset_id,model,duration_ms,width_px,height_px) VALUES(?,'MAIN',?,'test',1,1,1)",id,out);
            assertEquals(1,controller.preview(id));
            tx.executeWithoutResult(s->{controller.delete(id);s.setRollbackOnly();});
            assertTrue(Files.exists(root.resolve(out+".png")));
            assertEquals(1,controller.preview(id));
            tx.executeWithoutResult(s->controller.delete(id));
            tx.executeWithoutResult(s->controller.delete(id));
            assertTrue(Files.exists(root.resolve(src+".png")));
            assertFalse(Files.exists(root.resolve(out+".png")));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM generation_tasks WHERE task_id=?",Integer.class,id));
            assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->store.saveOutput(id,null,null,null,0)));
            db.update("INSERT INTO generation_tasks(task_id,mode,copy_tone,image_ratio,status) VALUES(?,'REMIX','NONE','AUTO','SUCCEEDED')",id);
            db.update("INSERT INTO generation_candidates(candidate_id,task_id,sort_order,copy_title,copy_body,hashtags,image_url) VALUES(?,?,1,'test','',JSON_ARRAY(),?)",id,id,"/api/v1/materials/"+src+"/file");
            db.update("INSERT INTO candidate_reviews(candidate_id,status) VALUES(?,'PENDING')",id);
            assertEquals(1,controller.preview(id));
            tx.executeWithoutResult(s->controller.delete(id));
            assertFalse(Files.exists(root.resolve(src+".png")));
        } finally {
            for(String table:new String[]{"candidate_reviews","generation_candidates"}) db.update("DELETE FROM "+table+" WHERE candidate_id=?",id);
            for(String table:new String[]{"generation_image_outputs","generation_image_inputs","generation_tasks"}) db.update("DELETE FROM "+table+" WHERE task_id=?",id);
            db.update("DELETE FROM marketing_assets WHERE asset_id IN (?,?)",src,out);
        }
    }
}

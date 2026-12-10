package com.marketing.businessapi.materials;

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

@EnabledIfEnvironmentVariable(named="KNOWLEDGE_TEST_MYSQL", matches="true")
class MaterialDeletionIT {
    @Test void deletionHidesAssetClearsCandidateAndRemovesFile(@TempDir Path dir) throws Exception {
        var source = new DriverManagerDataSource(System.getenv("DB_URL"), System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var db = new JdbcTemplate(source);
        var controller = new MaterialsController(db, dir.toString());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String id = "ast_qa_" + suffix, task = "gen_qa_" + suffix;
        Path file = Files.createDirectory(dir.resolve("materials")).resolve(id + ".png");
        Files.write(file, new byte[]{1});
        try {
            db.update("INSERT INTO marketing_assets(asset_id,name,media_type,mime_type,file_path,file_size) VALUES(?,?,'IMAGE','image/png',?,1)", id,id,file.getFileName().toString());
            db.update("INSERT INTO generation_tasks(task_id,mode,copy_tone,image_ratio,status,progress,stage) VALUES(?,'IMAGE_ONLY','PROFESSIONAL','SQUARE_1_1','SUCCEEDED',100,'完成')",task);
            db.update("INSERT INTO generation_candidates(candidate_id,task_id,sort_order,copy_title,copy_body,hashtags,image_url) VALUES(?,?,1,'测试','',JSON_ARRAY(),?)",id,task,"/api/v1/materials/"+id+"/file");
            db.update("INSERT INTO generation_image_inputs(task_id,reference_asset_id,brief) VALUES(?,?,JSON_OBJECT())",task,id);
            db.update("INSERT INTO generation_image_outputs(task_id,image_role,asset_id,model,duration_ms,width_px,height_px) VALUES(?,'MAIN',?,'test',1,1,1)",task,id);
            tx.executeWithoutResult(status -> {controller.delete(id); status.setRollbackOnly();});
            assertTrue(Files.exists(file));
            tx.executeWithoutResult(status -> controller.delete(id));
            assertFalse(Files.exists(file));
            assertEquals(0,controller.list(id,"ALL","",1,20).total());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM generation_candidates WHERE task_id=? AND image_url IS NULL",Integer.class,task));
            assertEquals(410,assertThrows(ResponseStatusException.class,()->controller.file(id)).getStatusCode().value());
        } finally {
            db.update("DELETE FROM generation_image_outputs WHERE task_id=?",task);
            db.update("DELETE FROM generation_image_inputs WHERE task_id=?",task);
            db.update("DELETE FROM generation_candidates WHERE task_id=?",task);
            db.update("DELETE FROM generation_tasks WHERE task_id=?",task);
            db.update("DELETE FROM marketing_assets WHERE asset_id=?",id);
        }
    }
}

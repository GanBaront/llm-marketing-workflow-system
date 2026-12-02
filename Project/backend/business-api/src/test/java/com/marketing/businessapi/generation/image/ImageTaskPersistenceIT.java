/*
 * 测试目标：验证 ImageTaskStore 在真实 MySQL 环境下的图片任务持久化与恢复行为（需环境变量 PRODUCT_IMAGE_TEST_MYSQL）。
 * 覆盖点：部分失败后重试复用已存图片并最终读回完整文件；拒绝未关联原图、未确认事实、重复模块及空计划的创建请求。
 */
package com.marketing.businessapi.generation.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ProductImages.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.sql.DataSource;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ImageTaskPersistenceIT.Config.class)
@Transactional
@EnabledIfEnvironmentVariable(named="PRODUCT_IMAGE_TEST_MYSQL", matches="true")
class ImageTaskPersistenceIT {
    @Configuration(proxyBeanMethods=false)
    @EnableTransactionManagement
    @Import({ImageTaskStore.class, GenerationTaskRepository.class})
    static class Config {
        @Bean DataSource db() {
            return new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        }
        @Bean JdbcTemplate jdbc(DataSource db) { return new JdbcTemplate(db); }
        @Bean DataSourceTransactionManager tm(DataSource db) { return new DataSourceTransactionManager(db); }
        @Bean ObjectMapper json() { return new ObjectMapper().findAndRegisterModules(); }
    }
    @TempDir static Path storage;
    @DynamicPropertySource static void props(DynamicPropertyRegistry r) { r.add("app.storage-dir",() -> storage.toString()); }
    @Autowired JdbcTemplate jdbc;
    @Autowired ImageTaskStore store;
    @Autowired GenerationTaskRepository tasks;
    private final ImageOrchestratorClient ai=mock(ImageOrchestratorClient.class);
    private final String key="img_it_"+UUID.randomUUID().toString().substring(0,8);
    private String fact;

    @BeforeEach void prepare() throws Exception {
        jdbc.update("INSERT INTO products(product_id,name,is_demo) VALUES(?,?,1)",key,"测试草莓");
        jdbc.update("INSERT INTO product_facts(product_id,fact_name,fact_value,source_type,is_confirmed) VALUES(?,'规格','300克/盒','USER_CONFIRMED',1)",key);
        fact=jdbc.queryForObject("SELECT CAST(fact_id AS CHAR) FROM product_facts WHERE product_id=?",String.class,key);
        Files.createDirectories(storage.resolve("materials"));
        Path src=storage.resolve("materials").resolve(key+".jpg");
        Files.write(src,picture(32,32).jpeg());
        jdbc.update("""
                INSERT INTO marketing_assets(asset_id,name,media_type,mime_type,file_path,file_size,product_id)
                VALUES(?,'测试原图','IMAGE','image/jpeg',?,?,?)
                """,key,src.getFileName().toString(),Files.size(src),key);
    }

    private Rendered picture(int w,int h) throws Exception {
        var out=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),"jpeg",out);
        return new Rendered(out.toByteArray(),"controlled-test-image",w,h);
    }
    private CreateTaskRequest request(String ref,String selected, Role role) {
        var shot = new ShotInput(role, "草莓鲜果盒", "300克/盒", selected == null ? List.of() : List.of(selected), "浅色背景", null);
        return new CreateTaskRequest(key,null,GenerationMode.IMAGE_ONLY,CopyTone.PROFESSIONAL,ImageRatio.SQUARE_1_1,
                null,ref,"红色鲜果，透明盒装",List.of(shot));
    }

    @Test void remixWithoutProductIsListedAndLinksToSavedAsset() throws Exception {
        var rendered = picture(320, 400);
        String id = store.saveReplica(Role.DETAIL, rendered);
        var listed = tasks.listTasks(null, null, id, 1, 10);
        assertEquals(1, listed.total());
        assertNull(listed.items().get(0).productId());
        var detail = tasks.findById(id);
        assertEquals(TaskStatus.SUCCEEDED, detail.status());
        var output = detail.result().candidates().get(0);
        assertEquals("爆款复刻详情图", output.copyTitle());
        String file = jdbc.queryForObject("SELECT file_path FROM marketing_assets WHERE CONCAT('/api/v1/materials/',asset_id,'/file')=? AND product_id IS NULL",
                String.class, output.imageUrl());
        assertArrayEquals(rendered.jpeg(), Files.readAllBytes(storage.resolve("materials").resolve(file)));
    }

    @Test void persistsPartialSetReusesSavedImagesAndReadsCompletedFiles() throws Exception {
        var service=new ImageTaskService(store,ai,tasks,mock(ThreadPoolExecutor.class));
        var both=new CreateTaskRequest(key,null,GenerationMode.IMAGE_ONLY,CopyTone.PROFESSIONAL,ImageRatio.SQUARE_1_1,
                null,key,"红色鲜果",List.of(
                new ShotInput(Role.MAIN,"草莓鲜果盒","",List.of(fact),null,null),
                new ShotInput(Role.SELLING_POINT,"一盒 300 克","300克/盒\n2-8℃ 冷藏",List.of(fact),"浅色背景",null)));
        String id=store.create(both).taskId();
        when(ai.render(any(),any(),argThat(s -> s != null && s.role()==Role.MAIN))).thenReturn(picture(1200,1200));
        when(ai.render(any(),any(),argThat(s -> s != null && s.role()==Role.SELLING_POINT))).thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT","超时"))
                .thenReturn(picture(1200,1600));
        service.renderMissing(id);
        var partial=service.withImages(tasks.findById(id));
        assertEquals(TaskStatus.FAILED,partial.status());
        var main=partial.result().candidates().get(0).images().get(0);
        assertEquals(Role.MAIN,main.role());
        assertEquals("草莓鲜果盒 · 首图主视觉",jdbc.queryForObject("SELECT name FROM marketing_assets WHERE asset_id=?",String.class,main.assetId()));
        store.enqueueRetry(id);
        service.renderMissing(id);
        var done=service.withImages(tasks.findById(id));
        assertEquals(TaskStatus.SUCCEEDED,done.status());
        assertEquals("2 张图片已保存",done.stage());
        assertEquals(1,done.imageRetryCount());
        assertEquals(key,done.imageInput().referenceAssetId());
        assertEquals("红色鲜果",done.imageInput().description());
        assertEquals("300克/盒\n2-8℃ 冷藏",done.imageInput().shots().get(1).text());
        assertEquals("300克/盒",done.imageInput().shots().get(1).facts().get(0).value());
        var images=done.result().candidates().get(0).images();
        assertEquals(List.of(Role.MAIN,Role.SELLING_POINT),images.stream().map(Output::role).toList());
        assertEquals(main.assetId(),images.get(0).assetId());
        for (var image:images) {
            String file=jdbc.queryForObject("SELECT file_path FROM marketing_assets WHERE asset_id=?",String.class,image.assetId());
            var decoded=ImageIO.read(storage.resolve("materials").resolve(file).toFile());
            assertEquals(image.width(),decoded.getWidth());
            assertEquals(image.height(),decoded.getHeight());
        }
        verify(ai,times(1)).render(any(),any(),argThat(s -> s != null && s.role()==Role.MAIN));
        assertThrows(ResponseStatusException.class,()->store.enqueueRetry(id));
    }

    @Test void rejectsUnlinkedReferencesUnconfirmedFactsAndBrokenPlans() {
        assertThrows(ResponseStatusException.class,()->store.create(request("other",fact,Role.MAIN)));
        jdbc.update("UPDATE product_facts SET is_confirmed=0 WHERE product_id=?",key);
        assertThrows(ResponseStatusException.class,()->store.create(request(key,fact,Role.MAIN)));
        jdbc.update("UPDATE product_facts SET is_confirmed=1 WHERE product_id=?",key);
        var duplicate=new CreateTaskRequest(key,null,GenerationMode.IMAGE_ONLY,CopyTone.PROFESSIONAL,ImageRatio.SQUARE_1_1,
                null,key,null,List.of(new ShotInput(Role.MAIN,"主图",null,List.of(),null,null),new ShotInput(Role.MAIN,"再来一张",null,List.of(),null,null)));
        assertEquals("每种用途只能生成一张图片，请调整第 2 张。",assertThrows(ResponseStatusException.class,()->store.create(duplicate)).getReason());
        assertEquals("请规划 1 至 10 张图片。",assertThrows(ResponseStatusException.class,
                () -> store.create(new CreateTaskRequest(key,null,GenerationMode.IMAGE_ONLY,CopyTone.PROFESSIONAL,ImageRatio.SQUARE_1_1,null,key,null,List.of()))).getReason());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM generation_tasks WHERE product_id=?",Integer.class,key));
    }
}

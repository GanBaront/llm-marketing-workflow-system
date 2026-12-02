/*
 * 测试目标：对两个演示商品执行端到端真人出图验证（需环境变量 RUN_LIVE_PRODUCT_IMAGES）。
 * 覆盖点：读取演示原图后创建或复用既有图片任务，轮询至完成并校验各模块成图文件、尺寸与所用模型。
 */
package com.marketing.businessapi.generation.image;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.GenerationService;
import com.marketing.businessapi.generation.image.ProductImages.Role;
import com.marketing.businessapi.generation.image.ProductImages.ShotInput;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import com.marketing.businessapi.generation.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_LIVE_PRODUCT_IMAGES", matches = "true")
class ProductImageDemoIT {
    // A verification context must not run the application's startup recovery against active jobs.
    @MockitoBean GenerationService copyService;
    @Autowired ImageTaskService imageTasks;
    @Autowired GenerationTaskRepository tasks;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    private static final String COMPOSITION = "浅色背景，自然侧光，保留完整商品与原包装。";
    private static final List<Role> PLAN = List.of(Role.MAIN, Role.SCENE, Role.SELLING_POINT, Role.DETAIL);

    @Test void renderAndReopenBothDemoProductSets() throws Exception {
        assertEquals("marketing_content_platform", jdbc.queryForObject("SELECT DATABASE()", String.class));
        verifySet("prd_demo_fresh_strawberry", "草莓鲜果盒 · AI 合成演示原图", "strawberry.png");
        verifySet("prd_demo_digital_earbuds", "D1 耳机 · AI 合成演示原图", "d1-earbuds.png");
    }

    private void verifySet(String productId, String demoName, String filename) throws Exception {
        assertEquals(1, jdbc.queryForObject("SELECT is_demo FROM products WHERE product_id=?", Integer.class, productId));
        var references = jdbc.queryForList("""
                SELECT asset_id FROM marketing_assets WHERE product_id=? AND status='ACTIVE' AND media_type='IMAGE'
                  AND name IN (?,?) ORDER BY created_at DESC,asset_id LIMIT 1
                """, String.class, productId, demoName, filename);
        assertFalse(references.isEmpty(), () -> "请先为演示商品上传 " + filename);
        String reference = references.get(0);
        var product = products.findGenerationContext(productId);
        String title = product.name().replaceFirst("^演示\\s*", "");
        var facts = product.confirmedFacts();
        var request = new CreateTaskRequest(productId, null, GenerationMode.IMAGE_ONLY, CopyTone.PROFESSIONAL,
                ImageRatio.SQUARE_1_1, null, reference, null, PLAN.stream().map(role -> new ShotInput(role, title,
                        role == Role.MAIN ? "" : facts.get(0).name() + " " + facts.get(0).value(), List.of(facts.get(0).id()), COMPOSITION, null)).toList());
        String id = resumeOrCreate(request);
        System.out.println("IMAGE_DEMO " + productId + " " + id);
        Instant deadline = Instant.now().plus(Duration.ofMinutes(26));
        TaskResponse result;
        do {
            result = imageTasks.withImages(tasks.findById(id));
            if (result.status() == TaskStatus.SUCCEEDED || result.status() == TaskStatus.FAILED) break;
            Thread.sleep(1200);
        } while (Instant.now().isBefore(deadline));
        assertEquals(TaskStatus.SUCCEEDED, result.status(), () -> "Image task " + id + " returned "
                + tasks.findById(id).error());
        assertEquals(reference, result.imageInput().referenceAssetId());
        var outputs = result.result().candidates().get(0).images();
        assertEquals(PLAN, outputs.stream().map(ProductImages.Output::role).toList());
        for (var image : outputs) {
            assertEquals("qwen-image-3.0-pro", image.model());
            var path = jdbc.queryForObject("SELECT file_path FROM marketing_assets WHERE asset_id=? AND product_id=?",
                    String.class, image.assetId(), productId);
            var file = Path.of(System.getenv("APP_STORAGE_DIR"), "materials", path);
            assertTrue(Files.isRegularFile(file));
            var bitmap = ImageIO.read(file.toFile());
            assertEquals(image.width(), bitmap.getWidth());
            assertEquals(image.height(), bitmap.getHeight());
            System.out.println("IMAGE_FILE " + image.role() + " " + image.assetId() + " " + image.durationMs() + "ms");
        }
    }

    private String resumeOrCreate(CreateTaskRequest request) {
        var shots = request.imageShots();
        var prior = jdbc.queryForList("""
                SELECT t.task_id FROM generation_tasks t JOIN generation_image_inputs i ON t.task_id=i.task_id
                WHERE t.product_id=? AND i.reference_asset_id=?
                ORDER BY (t.status='SUCCEEDED') DESC,t.created_at DESC
                """, String.class, request.productId(), request.referenceAssetId());
        for (String id : prior) {
            var task = imageTasks.withImages(tasks.findById(id));
            var brief = task.imageInput();
            if (!sameShots(brief, shots)) continue;
            if (task.status() == TaskStatus.QUEUED || task.status() == TaskStatus.PROCESSING) return id;
            if (task.status() == TaskStatus.SUCCEEDED && task.result() != null) {
                var outputs = task.result().candidates().get(0).images();
                if (outputs.size() == shots.size() && outputs.stream().allMatch(o -> "qwen-image-3.0-pro".equals(o.model()))) return id;
            }
            if (task.status() == TaskStatus.FAILED && task.imageRetryCount() == 0) return imageTasks.retry(id).taskId();
        }
        return imageTasks.create(request).taskId();
    }

    private static boolean sameShots(ProductImages.Brief brief, List<ShotInput> wanted) {
        if (brief.shots() == null || brief.shots().size() != wanted.size()) return false;
        for (int i = 0; i < wanted.size(); i++) {
            var saved = brief.shots().get(i);
            var shot = wanted.get(i);
            if (saved.role() != shot.role() || !shot.title().equals(saved.title())
                    || !shot.text().equals(saved.text()) || !COMPOSITION.equals(saved.composition())) return false;
        }
        return true;
    }
}

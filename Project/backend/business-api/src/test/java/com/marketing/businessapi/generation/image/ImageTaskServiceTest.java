/*
 * 测试目标：验证 ImageTaskService 图片任务渲染、装配与分析的内存单元逻辑。
 * 覆盖点：按计划顺序渲染各模块并保留部分成功结果、失败重试只补缺失图；结果按确认计划排序并暴露原图摘要；分析的参数校验与确认事实绑定；特写聚焦框规则与 JPEG 解码尺寸校验。
 */
package com.marketing.businessapi.generation.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ProductImages.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImageTaskServiceTest {
    private final ImageTaskStore store = mock(ImageTaskStore.class);
    private final ImageOrchestratorClient ai = mock(ImageOrchestratorClient.class);
    private final GenerationTaskRepository tasks = mock(GenerationTaskRepository.class);
    private final ImageTaskService service = new ImageTaskService(store, ai, tasks, mock(ThreadPoolExecutor.class));
    private final ConfirmedFact port = new ConfirmedFact("1","接口","USB-C");
    private final Shot main = new Shot(Role.MAIN, "D1 耳机", "", List.of(), null, null);
    private final Shot scene = new Shot(Role.SCENE, "通勤伴侣", "USB-C 快充", List.of(port), "桌面近景", null);
    private final Brief brief = new Brief("p", "D1", "ref", "/ref", "黑色充电盒", List.of(main, scene));
    private final Reference reference = new Reference("image/png", new byte[]{1});
    private final Output primary = new Output(Role.MAIN, "a", "/a", "fixture", 120, 1200,1200);
    private final Rendered rendered = new Rendered(new byte[]{1}, "fixture", 1200,1600);

    private void givenInput(int retried) {
        when(store.input("t")).thenReturn(new ImageTaskStore.Input(brief,retried));
        when(store.reference("p","ref")).thenReturn(reference);
    }

    @Test void rendersEveryPlannedShotInOrderAndKeepsPartialResults() {
        givenInput(0);
        when(store.outputs("t")).thenReturn(List.of()).thenReturn(List.of(primary));
        when(ai.render(brief,reference,main)).thenReturn(rendered);
        when(ai.render(brief,reference,scene)).thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT","模型超时。"));
        service.renderMissing("t");
        var order = inOrder(ai, tasks);
        order.verify(tasks).markProcessing("t",10,"正在生成第 1/2 张 · 首图主视觉");
        order.verify(ai).render(brief,reference,main);
        order.verify(tasks).markProcessing("t",53,"正在生成第 2/2 张 · 使用场景");
        order.verify(ai).render(brief,reference,scene);
        verify(store).saveOutput(eq("t"),eq(brief),eq(Role.MAIN),eq(rendered),anyLong());
        verify(tasks).failTask("t","IMAGE_TIMEOUT","已保留成功的图片。模型超时。");
        verify(store,never()).finish(anyString(), anyInt());
    }

    @Test void recoveryOnlyGeneratesTheMissingShots() {
        givenInput(1);
        when(store.outputs("t")).thenReturn(List.of(primary));
        when(ai.render(brief,reference,scene)).thenReturn(rendered);
        service.renderMissing("t");
        verify(ai,never()).render(any(),any(),eq(main));
        verify(store).saveOutput(eq("t"),eq(brief),eq(Role.SCENE),eq(rendered),anyLong());
        verify(store).finish("t",2);
    }

    @Test void imagesFollowTheConfirmedPlanInsteadOfStorageOrder() {
        givenInput(0);
        when(store.outputs("t")).thenReturn(List.of(new Output(Role.SCENE,"b","/b","fixture",1,1200,1600), primary));
        var now = OffsetDateTime.now();
        var result = service.withImages(new TaskResponse("t",TaskStatus.SUCCEEDED,100,null,null,null,now,now,null,GenerationMode.IMAGE_ONLY,null,null));
        assertEquals(List.of(Role.MAIN,Role.SCENE), result.result().candidates().get(0).images().stream().map(Output::role).toList());
        assertEquals(List.of("首图主视觉尺寸与文件","使用场景尺寸与文件"),
                result.result().qualityChecks().stream().map(QualityCheck::name).toList());
        assertEquals(brief, result.imageInput());
    }

    @Test void failedTaskStillExposesSavedImageAndOriginalBrief() {
        givenInput(0);
        when(store.outputs("t")).thenReturn(List.of(primary));
        var now = OffsetDateTime.now();
        var task = new TaskResponse("t",TaskStatus.FAILED,100,"FAILED",null,new TaskError("IMAGE_TIMEOUT","超时"),
                now,now,null,GenerationMode.IMAGE_ONLY,null,null);
        var result = service.withImages(task);
        assertEquals(List.of(primary), result.result().candidates().get(0).images());
        assertEquals("黑色充电盒", result.imageInput().description());
        assertEquals(0, result.imageRetryCount());
        assertEquals(TaskStatus.FAILED, result.status());
    }

    @Test void analysisResolvesConfirmedFactsAndCoversSelectedModules() {
        var facts = List.of(port);
        var selected = List.of(Role.MAIN, Role.SCENE);
        when(store.reference("p","ref")).thenReturn(reference);
        when(store.productName("p")).thenReturn("D1");
        when(store.facts("p",List.of("1"))).thenReturn(facts);
        when(ai.analyze(reference,"D1",facts,"黑色",selected)).thenReturn(new Plan("黑色充电盒","自然光",List.of(
                new PlanShot(Role.MAIN,"D1",null,List.of(),null,null), new PlanShot(Role.MAIN,"重复",null,List.of(),null,null)),"vision"));
        assertEquals("请选择商品和原图。", assertThrows(ResponseStatusException.class,
                () -> service.analyze(new Draft("p",null,null,null,null))).getReason());
        assertEquals("每个模块只能选择一次，请重新选择要生成的模块。", assertThrows(ResponseStatusException.class,
                () -> service.analyze(new Draft("p","ref",null,null,List.of(Role.MAIN, Role.MAIN)))).getReason());
        var error = assertThrows(ResponseStatusException.class,
                () -> service.analyze(new Draft("p","ref",List.of("1"),"黑色",selected)));
        assertEquals("原图分析未返回所选模块的出图方案，请重试。", error.getReason());
        when(ai.analyze(reference,"D1",List.of(),null,List.of())).thenReturn(new Plan("黑色充电盒","自然光",List.of(
                new PlanShot(Role.MAIN,"D1",null,List.of(),null,null), new PlanShot(Role.SCENE,"通勤",null,List.of("1"),null,null)),"vision"));
        assertEquals(2, service.analyze(new Draft("p","ref",null,null,null)).shots().size());
    }

    @Test void closeupsCarryTheirFramedPartToTheWorkflowAndOtherModulesDoNot() {
        var focus = new Focus(List.of(430, 760, 660, 900), "充电仓正面的 USB-C 接口");
        var detail = new Shot(Role.DETAIL, "USB-C 接口特写", "", List.of(), "侧光微距", focus);
        var misplaced = new Shot(Role.SCENE, "通勤", "", List.of(), "桌面", focus);
        var body = ImageOrchestratorClient.renderBody(brief, reference, detail);
        assertEquals(focus, body.get("focus"));
        assertEquals("DETAIL", body.get("role"));
        assertFalse(ImageOrchestratorClient.renderBody(brief, reference, misplaced).containsKey("focus"));
        assertFalse(ImageOrchestratorClient.renderBody(brief, reference, main).containsKey("focus"));
    }

    @Test void aFramedPartMustBeAUsablePartOfThePhoto() {
        var store = new ImageTaskStore(mock(JdbcTemplate.class), new ObjectMapper(), mock(GenerationTaskRepository.class), ".");
        var focus = new Focus(List.of(430, 760, 660, 900), " 充电仓正面的 USB-C 接口 ");
        assertEquals(new Focus(List.of(430, 760, 660, 900), "充电仓正面的 USB-C 接口"), store.focus(Role.DETAIL, focus, 1));
        // Modules shot on the whole product never carry a part, however the request was filled in.
        assertNull(store.focus(Role.MAIN, focus, 1));
        assertNull(store.focus(Role.DETAIL, null, 1));
        for (Focus bad : List.of(new Focus(List.of(900, 100, 950, 200), "太小"),
                new Focus(List.of(0, 0, 1000, 1000), "整图"), new Focus(List.of(600, 100, 400, 200), "反了"),
                new Focus(List.of(0, 0, 300), "缺坐标"), new Focus(List.of(0, 0, 300, 300), " ")))
            assertEquals("第 2 张图片的特写部位无效，请重新 AI 分析，或改用整图。",
                    assertThrows(ResponseStatusException.class, () -> store.focus(Role.DETAIL, bad, 2)).getReason());
        assertEquals(Role.values().length, ProductImages.MAX_SHOTS);
    }

    @Test void verifiesDecodedJpegDimensionsBeforePublishing() throws Exception {
        var encoded = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(24, 32, BufferedImage.TYPE_INT_RGB), "JPEG", encoded);
        var bytes = encoded.toByteArray();
        assertTrue(ImageOrchestratorClient.hasExpectedPixels(new Rendered(bytes, "test", 24, 32)));
        assertFalse(ImageOrchestratorClient.hasExpectedPixels(new Rendered(bytes, "test", 32, 24)));
        var emptyJpeg = new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        assertFalse(ImageOrchestratorClient.hasExpectedPixels(new Rendered(emptyJpeg, "test", 24, 32)));
    }
}

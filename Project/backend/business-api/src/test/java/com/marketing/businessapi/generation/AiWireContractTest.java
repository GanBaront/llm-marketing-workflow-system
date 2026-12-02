/*
 * 测试目标：验证与 AI 编排服务之间的 JSON 线上协议（wire contract）序列化/反序列化约定。
 * 覆盖点：内部请求按 Python 蛇形命名序列化；超限时优先裁剪指引知识保留确认事实；内部响应（含节点时间戳与工作流追踪快照）可正确解析并转换为公开结构。
 */
package com.marketing.businessapi.generation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.GenerationModels.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiWireContractTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void serializesInternalRequestUsingPythonSnakeCaseFields() throws Exception {
        var fact = new ConfirmedFact("f1", "工艺", "低温萃取");
        var product = new GenerationProductContext("p1", "茶", "饮品", "品牌", null, null, List.of(fact));
        var request = new AiOrchestratorClient.AiGenerationRequest("gen_1", product, null, "FRESH_NATURAL", "清爽",
                List.of(new PublishedKnowledge("k1", "general", 2, "编辑资料", null, "核对规格")));

        String json = mapper.writeValueAsString(request);

        assertEquals("k1", mapper.readTree(json).at("/published_knowledge/0/article_id").asText());
        assertTrue(json.contains("\"task_id\":\"gen_1\""));
        assertTrue(json.contains("\"brand_name\":\"品牌\""));
        assertTrue(json.contains("\"confirmed_facts\""));
    }

    @Test
    void limitsWireBytesByDroppingGuidanceBeforeFacts() throws Exception {
        var facts = java.util.stream.IntStream.range(0, 42)
                .mapToObj(i -> new ConfirmedFact("f" + i, "规格", "甲".repeat(2000))).toList();
        var product = new GenerationProductContext("p", "茶", "食品", "", null, null, facts);
        var sources = java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> new PublishedKnowledge("k" + i, "general", 1, "指引", null, "乙".repeat(1800))).toList();
        var request = new AiOrchestratorClient.AiGenerationRequest("t", product, null, "WARM", null, sources);
        var bytes = AiOrchestratorClient.encodeRequest(mapper, request);
        var body = mapper.readTree(bytes);
        assertTrue(bytes.length <= 256 * 1024);
        assertEquals(facts.size(), body.at("/product/confirmed_facts").size());
        assertTrue(body.get("published_knowledge").size() < sources.size());
    }

    @Test
    void parsesInternalResponseIncludingNodeTimestamps() throws Exception {
        AiCopyResponse response = mapper.readValue("""
                {"status":"SUCCEEDED","candidate":{"copy_title":"清爽茶",
                 "copy_body":"低温萃取","hashtags":["清爽"],"fact_ids":["f1"]},
                 "quality_checks":[{"name":"事实引用检查","passed":true,"message":"通过"}],
                 "executions":[{"node_key":"prepare_context","status":"SUCCEEDED",
                 "started_at":"2026-11-04T10:00:00Z","finished_at":"2026-11-04T10:00:00Z",
                 "duration_ms":0}],"workflow_version":"fresh-copy-v1",
                 "workflow_trace":{"category":"fresh","template_version":"fresh-copy-v1","channels":["小红书"],
                   "selected_facts":[{"id":"f1","name":"规格","value":"300克"}],"omitted_fact_count":1,
                   "cited_fact_ids":["f1"],"model":{"name":"fixture","temperature":0.4,"timeout_seconds":45},
                   "rewrite_reasons":[]}}
                """, AiCopyResponse.class);

        assertEquals("SUCCEEDED", response.status());
        assertEquals("prepare_context", response.executions().get(0).nodeKey());
        assertEquals(List.of("f1"), response.candidate().factIds());
        var snapshot = response.workflowTrace();
        assertEquals("fresh-copy-v1", snapshot.templateVersion());
        assertEquals("300克", snapshot.selectedFacts().getFirst().value());
        assertEquals(45.0, snapshot.model().timeoutSeconds());
        var publicJson = mapper.valueToTree(new WorkflowTrace(snapshot, List.of()));
        assertEquals("f1", publicJson.at("/context/citedFactIds/0").textValue());
        org.junit.jupiter.api.Assertions.assertNull(snapshot.knowledgeSources());
        assertEquals(snapshot, mapper.treeToValue(publicJson.get("context"), WorkflowSnapshot.class));
    }
}

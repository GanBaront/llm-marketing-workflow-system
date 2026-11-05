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
        var request = new AiOrchestratorClient.AiGenerationRequest("gen_1", product, null, "FRESH_NATURAL", "清爽");

        String json = mapper.writeValueAsString(request);

        assertTrue(json.contains("\"task_id\":\"gen_1\""));
        assertTrue(json.contains("\"brand_name\":\"品牌\""));
        assertTrue(json.contains("\"confirmed_facts\""));
    }

    @Test
    void parsesInternalResponseIncludingNodeTimestamps() throws Exception {
        AiCopyResponse response = mapper.readValue("""
                {"status":"SUCCEEDED","candidate":{"copy_title":"清爽茶",
                 "copy_body":"低温萃取","hashtags":["清爽"],"fact_ids":["f1"]},
                 "quality_checks":[{"name":"事实引用检查","passed":true,"message":"通过"}],
                 "executions":[{"node_key":"prepare_context","status":"SUCCEEDED",
                 "started_at":"2026-11-04T10:00:00Z","finished_at":"2026-11-04T10:00:00Z",
                 "duration_ms":0}],"workflow_version":"copy-v1"}
                """, AiCopyResponse.class);

        assertEquals("SUCCEEDED", response.status());
        assertEquals("prepare_context", response.executions().get(0).nodeKey());
        assertEquals(List.of("f1"), response.candidate().factIds());
    }
}

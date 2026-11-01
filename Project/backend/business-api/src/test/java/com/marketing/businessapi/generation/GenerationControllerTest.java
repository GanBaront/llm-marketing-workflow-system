package com.marketing.businessapi.generation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GenerationControllerTest {
    @Autowired MockMvc mockMvc;

    @Test
    void listsDemoProductsAndCreatesQueryableTask() throws Exception {
        mockMvc.perform(get("/api/v1/products").param("status", "active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].demo").value("DEMO"));

        String response = mockMvc.perform(post("/api/v1/generation-tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"prd_tea_001","mode":"TEXT_AND_IMAGE",
                                 "copyTone":"FRESH_NATURAL","imageRatio":"PORTRAIT_3_4",
                                 "requirements":"夏日清爽"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andReturn().getResponse().getContentAsString();

        String taskId = com.jayway.jsonpath.JsonPath.read(response, "$.taskId");
        mockMvc.perform(get("/api/v1/generation-tasks/{taskId}", taskId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.candidates[0].copyTitle").exists());
    }

    @Test
    void rejectsInvalidPayloadAndMissingTask() throws Exception {
        mockMvc.perform(post("/api/v1/generation-tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/generation-tasks/{taskId}", "missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
}

/*
 * 测试目标：验证 ReviewController 审核列表与审核决策接口的行为。
 * 覆盖点：待审核列表分页查询与 APPROVED 过滤条件；非法决策状态被拒绝；决策记录写入操作人用户 ID。
 */
package com.marketing.businessapi.reviews;

import com.marketing.businessapi.common.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(value = ReviewController.class, properties = "app.auth.session-enabled=false")
@Import(ApiExceptionHandler.class)
class ReviewControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;

    @Test void listsPendingCandidateReviews() throws Exception {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(""), eq(""))).thenReturn(1L);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(""), eq(""), anyInt(), anyInt()))
                .thenReturn(java.util.List.of(new ReviewController.ReviewItem("can_1","gen_1","Tea","Title","Body","[]","PENDING",null,java.time.LocalDateTime.now(),null,null)));
        mvc.perform(get("/api/v1/reviews"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"));
    }

    @Test void notificationLinkScopesBothQueriesToTask() throws Exception {
        mvc.perform(get("/api/v1/reviews").param("taskId","gen_1").param("status","ALL"))
                .andExpect(status().isOk());
        verify(jdbc).queryForObject(contains("t.task_id=?"),eq(Long.class),eq("gen_1"),eq("gen_1"));
        verify(jdbc).query(contains("t.task_id=?"),any(org.springframework.jdbc.core.RowMapper.class),
                eq("gen_1"),eq("gen_1"),eq(20),eq(0));
    }

    @Test void rejectsUnknownDecisionStatus() throws Exception {
        mvc.perform(put("/api/v1/reviews/can_1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void recordsTheSessionUserForEachDecision() throws Exception {
        for (String suffix : java.util.List.of("a", "b")) {
            String userId = "usr_" + suffix;
            String candidateId = "can_" + suffix;
            when(jdbc.update(anyString(), eq(candidateId), eq("APPROVED"), eq(userId),
                    eq("已核对"), eq(candidateId))).thenReturn(1);
            mvc.perform(put("/api/v1/reviews/{id}", candidateId)
                            .requestAttr("authenticatedUserId", userId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"APPROVED\",\"comment\":\"已核对\"}"))
                    .andExpect(status().isOk());
            verify(jdbc).update(anyString(), eq(candidateId), eq("APPROVED"), eq(userId),
                    eq("已核对"), eq(candidateId));
        }
    }

    @Test void approvedFilterUsesApprovedStatusForRowsAndCount() throws Exception {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(""), eq(""))).thenReturn(0L);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(""), eq(""), anyInt(), anyInt()))
                .thenReturn(java.util.List.of());
        mvc.perform(get("/api/v1/reviews").param("status", "APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        verify(jdbc).queryForObject(org.mockito.ArgumentMatchers.contains("COALESCE(r.status,'PENDING')='APPROVED'"), eq(Long.class), eq(""), eq(""));
        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("COALESCE(r.status,'PENDING')='APPROVED'"),
                any(org.springframework.jdbc.core.RowMapper.class), eq(""), eq(""), anyInt(), anyInt());
    }
}

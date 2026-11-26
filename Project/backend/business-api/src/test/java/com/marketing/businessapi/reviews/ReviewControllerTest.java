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
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(1L);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), anyInt(), anyInt()))
                .thenReturn(java.util.List.of(new ReviewController.ReviewItem("can_1","gen_1","Tea","Title","Body","[]","PENDING",null,java.time.LocalDateTime.now())));
        mvc.perform(get("/api/v1/reviews"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"));
    }

    @Test void rejectsUnknownDecisionStatus() throws Exception {
        mvc.perform(put("/api/v1/reviews/can_1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test void approvedFilterUsesApprovedStatusForRowsAndCount() throws Exception {
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), anyInt(), anyInt()))
                .thenReturn(java.util.List.of());
        mvc.perform(get("/api/v1/reviews").param("status", "APPROVED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        verify(jdbc).queryForObject(org.mockito.ArgumentMatchers.contains("COALESCE(r.status,'PENDING')='APPROVED'"), eq(Long.class));
        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("COALESCE(r.status,'PENDING')='APPROVED'"),
                any(org.springframework.jdbc.core.RowMapper.class), anyInt(), anyInt());
    }
}

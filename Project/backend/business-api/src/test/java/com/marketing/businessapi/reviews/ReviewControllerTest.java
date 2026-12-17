package com.marketing.businessapi.reviews;

import com.marketing.businessapi.workspace.Workspace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewControllerTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final ReviewController reviews=new ReviewController(jdbc);

    @BeforeEach void setup() { Workspace.bind(Workspace.team("a","team","me",null,Set.of("REVIEWER"),false)); }
    @AfterEach void cleanup() { Workspace.clear(); }

    @Test void scopesListAndCountToTheSameTaskAndSpace() {
        for (String status:List.of("PENDING","ALL","APPROVED")) {
            reviews.list(status,1,20,"gen");
            verify(jdbc).queryForObject(contains("t.task_id=?"),eq(Long.class),eq("o:a"),isNull(),isNull(),
                eq("gen"),eq("gen"),eq(status),eq(status));
            verify(jdbc).query(contains("t.task_id=?"),any(RowMapper.class),eq("o:a"),isNull(),isNull(),
                eq("gen"),eq("gen"),eq(status),eq(status),eq(20),eq(0L));
        }
    }

    @Test void rejectsUnknownDecisionStatus() {
        var ex=assertThrows(ResponseStatusException.class,()->reviews.decide("x",new ReviewController.ReviewDecision("PENDING","")));
        assertEquals(400,ex.getStatusCode().value());
        verifyNoInteractions(jdbc);
    }

    @Test void recordsSessionUserAndRejectsSelfReview() {
        when(jdbc.queryForList(anyString(),eq(String.class),eq("x"),eq("o:a"),isNull(),isNull()))
            .thenReturn(List.of("me")).thenReturn(List.of("other"));
        var decision=new ReviewController.ReviewDecision("APPROVED","已核对");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->reviews.decide("x",decision)).getStatusCode().value());
        reviews.decide("x",decision);
        verify(jdbc).update(contains("INSERT INTO candidate_reviews"),eq("x"),eq("APPROVED"),eq("me"),eq("已核对"));
    }
}

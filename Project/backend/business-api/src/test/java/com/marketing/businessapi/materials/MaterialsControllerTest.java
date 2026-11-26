package com.marketing.businessapi.materials;

import com.marketing.businessapi.common.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(value = MaterialsController.class, properties = "app.auth.session-enabled=false")
@Import(ApiExceptionHandler.class)
class MaterialsControllerTest {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;

    @Test void rejectsUnsupportedMimeBeforeWritingFile() throws Exception {
        var file = new MockMultipartFile("file", "x.svg", "image/svg+xml", "<svg/>".getBytes());
        mvc.perform(multipart("/api/v1/materials").file(file).param("name", "x.svg"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(jdbc);
    }

    @Test void rejectsInvalidPageSize() throws Exception {
        mvc.perform(get("/api/v1/materials").param("pageSize", "101"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(jdbc);
    }
}

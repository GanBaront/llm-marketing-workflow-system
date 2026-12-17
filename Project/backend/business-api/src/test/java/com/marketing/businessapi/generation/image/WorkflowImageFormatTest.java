package com.marketing.businessapi.generation.image;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.materials.MaterialsController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkflowImageFormatTest {
    @org.junit.jupiter.api.BeforeEach void workspace() { Workspace.bind(Workspace.personal("author",false)); }
    @org.junit.jupiter.api.AfterEach void clear() { Workspace.clear(); }
    @TempDir Path storage;
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    byte[] png() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    @Test void legacyJpgDownloadsAsPngAndCanBeUploadedAgain() throws Exception {
        var controller = new MaterialsController(jdbc, storage.toString());
        var bytes = png();
        Files.write(Files.createDirectories(storage.resolve("materials")).resolve("old.jpg"), bytes);
        when(jdbc.queryForList(anyString(), eq(String.class),eq("old"),eq("p:author"),eq("author"),eq(true),isNull(),isNull())).thenReturn(List.of("old.jpg"));
        var response = controller.file("old");
        assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
        assertArrayEquals(bytes, response.getBody());
        var file = new MockMultipartFile("file", "input.png", response.getHeaders().getContentType().toString(), response.getBody());
        when(jdbc.queryForObject(contains("FROM products"),eq(Boolean.class),eq("p:author"),eq("product"),isNull(),isNull()))
                .thenReturn(true);
        controller.upload(file, "input.png", "[]", "product", null, true);
    }

    @Test void remixStoredUsingActualFormatDespiteJpegLabel() throws Exception {
        var store = new ImageTaskStore(jdbc, null, null, storage.toString());
        when(jdbc.update(startsWith("UPDATE generation_tasks"), anyString(), eq("wf_test"))).thenReturn(1);
        var bytes = png();
        var result = new ImageTaskStore.ToolOutput("remix", Base64.getEncoder().encodeToString(bytes), false, "test");
        TransactionSynchronizationManager.initSynchronization();
        try {
            store.completeTool("wf_test", List.of(result));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        try (var files = Files.list(storage.resolve("materials"))) {
            Path saved = files.findFirst().orElseThrow();
            assertTrue(saved.toString().endsWith(".png"));
            assertArrayEquals(bytes, Files.readAllBytes(saved));
            verify(jdbc).update(contains("INSERT INTO marketing_assets"),eq("p:author"),isNull(),eq("author"),anyString(), eq("remix"),
                eq("image/png"), eq(saved.getFileName().toString()), eq(bytes.length), isNull(), eq("WORKFLOW_PREVIEW"));
        }
    }
}

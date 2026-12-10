package com.marketing.businessapi.catalog;

import com.marketing.businessapi.catalog.CatalogModels.ProductRequest;
import com.marketing.businessapi.catalog.repository.CatalogRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.*;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="KNOWLEDGE_TEST_MYSQL", matches="true")
class ProductImageRemovalIT {
    @TempDir Path storage;
    final String id = "qa_" + UUID.randomUUID();
    final String asset = "ast_" + UUID.randomUUID().toString().replace("-", "").substring(0,16);
    final String url = "/api/v1/materials/" + asset + "/file";
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    CatalogService service;
    Path file;

    @BeforeEach void setup() throws Exception {
        var source = new DriverManagerDataSource(System.getenv("DB_URL"), System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
        jdbc = new JdbcTemplate(source);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        service = new CatalogService(new CatalogRepository(jdbc), new ProductImages(jdbc, storage.toString()));
        file = Files.createDirectory(storage.resolve("materials")).resolve(asset+".png");
        Files.write(file, new byte[]{1,2,3});
        jdbc.update("INSERT INTO products(product_id,name,image_url) VALUES(?,?,?)",id,"测试商品",url);
        jdbc.update("INSERT INTO marketing_assets(asset_id,name,media_type,mime_type,file_path,file_size) VALUES(?,'test','IMAGE','image/png',?,3)",asset,file.getFileName().toString());
    }

    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM marketing_assets WHERE asset_id=?",asset);
        jdbc.update("DELETE FROM products WHERE product_id IN (?,?)",id,id+"_other");
    }

    void remove(String expected) {
        service.updateProduct(id,new ProductRequest("测试商品",null,null,"","ACTIVE",false,expected));
    }

    @Test void createdProductOwnsUploadedCover() {
        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE products SET image_url=NULL WHERE product_id=?", id);
            var product = service.createProduct(new ProductRequest("测试主图", null, null, url, "ACTIVE", false, null));
            assertEquals(product.id(), jdbc.queryForObject(
                    "SELECT product_id FROM marketing_assets WHERE asset_id=?", String.class, asset));
            status.setRollbackOnly();
        });
    }

    @Test void committedRemovalDeletesLinkRecordAndFile() throws Exception {
        tx.executeWithoutResult(status -> remove(asset));
        assertEquals("",jdbc.queryForObject("SELECT image_url FROM products WHERE product_id=?",String.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM marketing_assets WHERE asset_id=?",Integer.class,asset));
        try (var files = Files.list(file.getParent())) { assertEquals(0,files.count()); }
    }

    @Test void sharedImageSurvives() {
        jdbc.update("INSERT INTO products(product_id,name,image_url) VALUES(?,?,?)",id+"_other","共用图片",url);
        tx.executeWithoutResult(status -> remove(asset));
        assertTrue(Files.exists(file));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM marketing_assets WHERE asset_id=?",Integer.class,asset));
    }

    @Test void rollbackRestoresOriginalAndStaleRemovalIsRejected() {
        tx.executeWithoutResult(status -> {remove(asset); status.setRollbackOnly();});
        assertTrue(Files.exists(file));
        assertEquals(url,jdbc.queryForObject("SELECT image_url FROM products WHERE product_id=?",String.class,id));
        assertThrows(ResponseStatusException.class,() -> tx.executeWithoutResult(status -> remove("ast_1234567890abcdef")));
        assertTrue(Files.exists(file));
    }
}

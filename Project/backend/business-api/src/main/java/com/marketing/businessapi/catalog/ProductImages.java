package com.marketing.businessapi.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class ProductImages {
    private static final Pattern LOCAL = Pattern.compile("/api/v1/materials/(ast_[a-f0-9]{16})/file");
    private final JdbcTemplate jdbc;
    private final Path directory;

    ProductImages(JdbcTemplate jdbc, @Value("${app.storage-dir:./storage}") String storage) {
        this.jdbc = jdbc;
        this.directory = Path.of(storage).toAbsolutePath().normalize().resolve("materials");
    }

    void lockNewImage(String url) {
        var match = LOCAL.matcher(url == null ? "" : url);
        if (match.matches() && pathsForUpdate(match.group(1)).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "主图素材已删除，请重新上传");
    }

    void checkOriginal(String product, String asset, String nextUrl) {
        String original = jdbc.queryForObject("SELECT image_url FROM products WHERE product_id=? FOR UPDATE",
                String.class, product);
        if (!url(asset).equals(original) || original.equals(nextUrl))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "商品主图已变更，请重新打开商品后再操作");
    }

    private static String url(String asset) { return "/api/v1/materials/" + asset + "/file"; }

    private java.util.List<String> pathsForUpdate(String asset) {
        return jdbc.queryForList("SELECT file_path FROM marketing_assets WHERE asset_id=? FOR UPDATE", String.class, asset);
    }

    void removeUnused(String asset) {
        var paths = pathsForUpdate(asset);
        if (paths.isEmpty()) return;
        String url = url(asset);
        boolean linked = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM products WHERE image_url=?)
                    OR EXISTS(SELECT 1 FROM generation_candidates WHERE image_url=?)
                    OR EXISTS(SELECT 1 FROM generation_image_inputs WHERE reference_asset_id=?)
                    OR EXISTS(SELECT 1 FROM generation_image_outputs WHERE asset_id=?)
                    OR EXISTS(SELECT 1 FROM creative_projects WHERE LOCATE(?,CAST(board AS CHAR))>0)
                """, Boolean.class, url, url, asset, asset, asset));
        if (linked) return;
        Path file = directory.resolve(paths.getFirst()).normalize();
        if (!directory.equals(file.getParent()) || !file.getFileName().toString().matches(asset + "\\.(jpg|png|gif|webp)"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "无法确认主图存储位置");
        jdbc.update("DELETE FROM marketing_assets WHERE asset_id=?", asset);
        // Stage in the same directory so a database rollback can restore the original file.
        Path staged = directory.resolve(".removing-" + UUID.randomUUID());
        try {
            Files.move(file, staged);
        } catch (NoSuchFileException missing) {
            return;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "无法移除主图文件，请检查存储目录", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { Files.deleteIfExists(staged); }
                catch (IOException e) { throw new UncheckedIOException("主图已解除关联，临时文件清理失败", e); }
            }

            @Override public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try { Files.move(staged, file); }
                catch (IOException e) { throw new UncheckedIOException("主图文件回滚失败", e); }
            }
        });
    }
}

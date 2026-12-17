package com.marketing.businessapi.materials;

import com.marketing.businessapi.workspace.Workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

public final class MaterialFiles {
    private MaterialFiles() {}

    /** Caller owns the transaction; false means the asset was already absent. */
    public static boolean delete(org.springframework.jdbc.core.JdbcTemplate jdbc, Path root, String id) {
        var paths = jdbc.queryForList("SELECT file_path FROM marketing_assets WHERE asset_id=? AND space_id=? AND status<>'DELETED' FOR UPDATE", String.class, id,Workspace.key());
        if (paths.isEmpty()) return false;
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM image_reviews WHERE asset_id=? AND (status='APPROVED' OR published_at IS NOT NULL))",Boolean.class,id)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"审核通过的图片已锁定");
        Path file = root.resolve(paths.getFirst()).normalize();
        if (!root.equals(file.getParent())) throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件路径无效");
        String url = "/api/v1/materials/" + id + "/file";
        jdbc.update("UPDATE products SET image_url=NULL WHERE image_url=? AND space_id=?", url, Workspace.key());
        jdbc.update("UPDATE generation_candidates c JOIN generation_tasks t USING(task_id) SET c.image_url=NULL WHERE c.image_url=? AND t.space_id=?", url, Workspace.key());
        // Historical image inputs and outputs keep their foreign keys, even after their file is gone.
        jdbc.update("UPDATE marketing_assets SET status='DELETED' WHERE asset_id=?", id);
        MaterialFiles.removeOnCommit(file);
        return true;
    }

    public static void removeOnCommit(Path file) {
        // Stage in the same directory so a database rollback can restore the original file.
        Path staged = file.resolveSibling(".removing-" + UUID.randomUUID());
        try {
            Files.move(file, staged);
        } catch (NoSuchFileException missing) {
            return;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "无法移除图片文件，请检查存储目录", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { Files.deleteIfExists(staged); }
                catch (IOException e) { throw new UncheckedIOException("图片已解除关联，临时文件清理失败", e); }
            }

            @Override public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try { Files.move(staged, file); }
                catch (IOException e) { throw new UncheckedIOException("图片文件回滚失败", e); }
            }
        });
    }
}

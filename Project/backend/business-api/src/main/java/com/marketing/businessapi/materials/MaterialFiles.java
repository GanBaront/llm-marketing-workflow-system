package com.marketing.businessapi.materials;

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

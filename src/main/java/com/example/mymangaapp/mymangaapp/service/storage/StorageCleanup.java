package com.example.mymangaapp.mymangaapp.service.storage;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;

@Component @Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class StorageCleanup {

    ObjectStorage objectStorage;
    ExecutorService storageExecutor;

    // Xoá các files trong prefix sau khi transaction commit, chạy nền ko chặn request
    public void deletePrefixAfterCommit(String prefix) {

        Assert.state(TransactionSynchronizationManager.isSynchronizationActive(),
                "deletePrefixAfterCommit phải được gọi trong @Transactional");

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storageExecutor.execute(() -> {
                    try {
                        objectStorage.deleteFilesWithPrefix(prefix, Instant.MAX);   // mọi file dưới prefix
                    } catch (Exception e) {
                        // chỉ để lại file thừa, không ảnh hưởng dữ liệu
                        log.error("Không xóa được file với prefix {}", prefix, e);
                    }
                });
            }
        });

    }

    public void deleteKeysAfterCommit(List<String> keys) {
        if (keys.isEmpty()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storageExecutor.execute(() -> {
                    try {
                        objectStorage.deleteFiles(keys);
                    } catch (Exception e) {
                        log.error("Could not delete {} replaced objects", keys.size(), e);
                    }
                });
            }
        });
    }

    public void deleteKeysAsync(List<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        List<String> snapshot = List.copyOf(keys);
        storageExecutor.execute(() -> {
            try {
                objectStorage.deleteFiles(snapshot);
            } catch (Exception e) {
                log.error("Không dọn được {} file rác trên R2, key đầu tiên {}", snapshot.size(), snapshot.getFirst(), e);
            }
        });
    }

    // Dọn rác nếu transaction bị rollback (chạy nền để không chặn luồng HTTP)
    public void registerDeleteOnRollback(List<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        // Kiểm tra xem luồng hiện tại có đang nằm trong 1 Transaction thật hay không
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return;
        }

        List<String> snapshot = List.copyOf(keys);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                deleteKeysAsync(snapshot);
                log.warn("Transaction không commit, đã xếp lịch dọn {} file trên R2", snapshot.size());
            }
        });
    }

}

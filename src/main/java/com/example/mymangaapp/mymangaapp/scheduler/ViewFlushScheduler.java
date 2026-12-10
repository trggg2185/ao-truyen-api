package com.example.mymangaapp.mymangaapp.scheduler;

import com.example.mymangaapp.mymangaapp.service.ChapterViewService;
import com.example.mymangaapp.mymangaapp.service.ChapterViewService.ViewBatch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Component
public class ViewFlushScheduler {

    private static final int BATCH_SIZE = 500;
    private static final Duration LOCK_TTL = Duration.ofMinutes(4);

    private final ChapterViewService viewService;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final SchedulerLock schedulerLock;

    public ViewFlushScheduler(ChapterViewService viewService, JdbcTemplate jdbc,
                              PlatformTransactionManager transactionManager,
                              SchedulerLock schedulerLock) {
        this.viewService = viewService;
        this.jdbc = jdbc;
        this.schedulerLock = schedulerLock;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Scheduled(cron = "0 */5 * * * *")
    public void flushViews() {
        schedulerLock.runWithLock("view-flush", LOCK_TTL, this::doFlushViews);
    }

    private void doFlushViews() {
        ViewBatch batch = viewService.claimPendingViews();
        if (batch == null) return;

        int remaining = batch.views().size();
        do {
            Integer processed = transactions.execute(status -> flushNext(batch));
            if (processed == null || processed < 0) return;
            remaining = batch.views().size() - processed;
        } while (remaining > 0);

        viewService.acknowledge(batch.id());
    }

    private int flushNext(ViewBatch batch) {
        jdbc.update("""
                INSERT INTO view_flush_checkpoint (id, batch_id, processed) VALUES (1, NULL, 0)
                ON DUPLICATE KEY UPDATE id = 1
                """);
        Checkpoint checkpoint = jdbc.queryForObject(
                "SELECT batch_id, processed FROM view_flush_checkpoint WHERE id = 1 FOR UPDATE",
                (rs, row) -> new Checkpoint(rs.getString(1), rs.getInt(2)));
        if (!viewService.isCurrent(batch.id())) return -1;

        int start = batch.id().equals(checkpoint.id()) ? checkpoint.processed() : 0;
        int end = Math.min(start + BATCH_SIZE, batch.views().size());
        if (start < end) {
            updateCounts(batch.views().subList(start, end));
            jdbc.update("UPDATE view_flush_checkpoint SET batch_id = ?, processed = ? WHERE id = 1",
                    batch.id(), end);
        }
        return end;
    }

    private void updateCounts(List<Map.Entry<String, Long>> views) {
        Map<String, Long> chapterDeltas = new HashMap<>();
        views.forEach(view -> chapterDeltas.put(view.getKey(), view.getValue()));

        Object[] chapterIds = chapterDeltas.keySet().toArray();
        String query = "SELECT id, manga_id FROM chapter WHERE id IN (" + placeholders(chapterIds.length) + ")";
        List<ChapterRow> candidates = jdbc.query(query,
                (rs, row) -> new ChapterRow(rs.getString(1), rs.getString(2)), chapterIds);
        Object[] mangaIds = candidates.stream().map(ChapterRow::mangaId).distinct().toArray();
        if (mangaIds.length == 0) return;

        Set<String> lockedMangas = Set.copyOf(jdbc.queryForList(
                "SELECT id FROM manga WHERE id IN (" + placeholders(mangaIds.length) + ") ORDER BY id FOR UPDATE",
                String.class, mangaIds));

        // All chapter editors lock their parent manga first. Re-read after acquiring those locks.
        List<ChapterRow> chapters = jdbc.query(query,
                (rs, row) -> new ChapterRow(rs.getString(1), rs.getString(2)), chapterIds).stream()
                .filter(chapter -> lockedMangas.contains(chapter.mangaId())).toList();
        Map<String, Long> byManga = new TreeMap<>();
        for (ChapterRow chapter : chapters) {
            byManga.merge(chapter.mangaId(), chapterDeltas.get(chapter.id()), Long::sum);
        }
        jdbc.batchUpdate("UPDATE chapter SET views = COALESCE(views, 0) + ? WHERE id = ?",
                chapters.stream().map(chapter -> new Object[]{chapterDeltas.get(chapter.id()), chapter.id()}).toList());
        jdbc.batchUpdate("UPDATE manga SET total_views = COALESCE(total_views, 0) + ? WHERE id = ?",
                byManga.entrySet().stream().map(entry -> new Object[]{entry.getValue(), entry.getKey()}).toList());
    }

    private String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private record Checkpoint(String id, int processed) {}
    private record ChapterRow(String id, String mangaId) {}
}

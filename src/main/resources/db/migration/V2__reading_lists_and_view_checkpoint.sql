CREATE TABLE bookmark (
    id VARCHAR(255) NOT NULL PRIMARY KEY,
    user_id VARCHAR(255) NOT NULL,
    manga_id VARCHAR(255) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_bookmark_user_manga UNIQUE (user_id, manga_id),
    CONSTRAINT fk_bookmark_user FOREIGN KEY (user_id) REFERENCES user (id) ON DELETE CASCADE,
    CONSTRAINT fk_bookmark_manga FOREIGN KEY (manga_id) REFERENCES manga (id) ON DELETE CASCADE,
    INDEX ix_bookmark_user_created (user_id, created_at, id)
) ENGINE=InnoDB;

CREATE TABLE reading_history (
    id VARCHAR(255) NOT NULL PRIMARY KEY,
    user_id VARCHAR(255) NOT NULL,
    manga_id VARCHAR(255) NOT NULL,
    last_chapter_id VARCHAR(255) NOT NULL,
    last_read_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_history_user_manga UNIQUE (user_id, manga_id),
    CONSTRAINT fk_history_user FOREIGN KEY (user_id) REFERENCES user (id) ON DELETE CASCADE,
    CONSTRAINT fk_history_manga FOREIGN KEY (manga_id) REFERENCES manga (id) ON DELETE CASCADE,
    CONSTRAINT fk_history_chapter FOREIGN KEY (last_chapter_id) REFERENCES chapter (id) ON DELETE CASCADE,
    INDEX ix_history_user_read (user_id, last_read_at, id)
) ENGINE=InnoDB;

CREATE TABLE view_flush_checkpoint (
    id INT NOT NULL PRIMARY KEY,
    batch_id VARCHAR(36),
    processed INT NOT NULL
) ENGINE=InnoDB;

CREATE INDEX ix_manga_latest_chapter ON manga (latest_chapter_at, id);
CREATE INDEX ix_manga_total_views ON manga (total_views, id);
CREATE INDEX ix_manga_created ON manga (created_at, id);
CREATE INDEX ix_chapter_manga_created ON chapter (manga_id, created_at, id);
CREATE INDEX ix_join_user_status ON group_join_request (user_id, status);

UPDATE manga m
LEFT JOIN (
    SELECT manga_id, chapter_index, created_at,
        ROW_NUMBER() OVER (PARTITION BY manga_id ORDER BY created_at DESC, id DESC) AS publication_rank,
        SUM(COALESCE(views, 0)) OVER (PARTITION BY manga_id) AS total_views
    FROM chapter
) latest ON latest.manga_id = m.id AND latest.publication_rank = 1
SET m.latest_chapter_at = latest.created_at,
    m.latest_chapter_index = latest.chapter_index,
    m.total_views = COALESCE(latest.total_views, 0);

INSERT INTO sequence_counter (name, next_value, created_at, updated_at)
SELECT 'MANGA', source.max_sequence + 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM (SELECT COALESCE(MAX(sequence_number), 0) AS max_sequence FROM manga) source
ON DUPLICATE KEY UPDATE next_value = GREATEST(next_value, source.max_sequence + 1);

INSERT INTO sequence_counter (name, next_value, created_at, updated_at)
SELECT 'TRANSGROUP', source.max_sequence + 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
FROM (SELECT COALESCE(MAX(sequence_number), 0) AS max_sequence FROM trans_group) source
ON DUPLICATE KEY UPDATE next_value = GREATEST(next_value, source.max_sequence + 1);

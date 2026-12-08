CREATE TABLE notification (
    id VARCHAR(255) NOT NULL PRIMARY KEY,
    recipient_id VARCHAR(255) NOT NULL,
    actor_id VARCHAR(255) NULL,
    type VARCHAR(40) NOT NULL,
    title VARCHAR(200) NOT NULL,
    message VARCHAR(500) NOT NULL,
    target_url VARCHAR(500) NULL,
    is_read BIT(1) NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_notification_recipient FOREIGN KEY (recipient_id) REFERENCES user (id) ON DELETE CASCADE,
    CONSTRAINT fk_notification_actor FOREIGN KEY (actor_id) REFERENCES user (id) ON DELETE SET NULL,
    INDEX ix_notification_recipient_created (recipient_id, created_at),
    INDEX ix_notification_recipient_read_created (recipient_id, is_read, created_at),
    INDEX ix_notification_created (created_at)
) ENGINE=InnoDB;

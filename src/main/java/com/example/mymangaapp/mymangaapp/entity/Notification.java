package com.example.mymangaapp.mymangaapp.entity;

import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(
        name = "notification",
        indexes = {
                @Index(name = "ix_notification_recipient_created", columnList = "recipient_id, created_at"),
                @Index(name = "ix_notification_recipient_read_created", columnList = "recipient_id, is_read, created_at"),
                @Index(name = "ix_notification_created", columnList = "created_at")
        }
)
public class Notification extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    User recipient;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    User actor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40, columnDefinition = "VARCHAR(40)")
    NotificationType type;

    @Column(nullable = false, length = 200)
    String title;

    @Column(nullable = false, length = 500)
    String message;

    @Column(name = "target_url", length = 500)
    String targetUrl;

    @Column(name = "is_read", nullable = false)
    boolean read;
}

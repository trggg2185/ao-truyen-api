package com.example.mymangaapp.mymangaapp.entity;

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
        name = "comment",
        indexes = {
                @Index(name = "ix_comment_manga_root", columnList = "manga_id, chapter_id, created_at"),
                @Index(name = "ix_comment_chapter_root", columnList = "chapter_id, parent_comment_id, created_at"),
                @Index(name = "ix_comment_parent_created", columnList = "parent_comment_id, created_at")
        }
)
public class Comment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manga_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    Manga manga;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chapter_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    Chapter chapter;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_comment_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    Comment parentComment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_to_user_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    User replyToUser;

    @Column(nullable = false, length = 1000)
    String content;

    @Column(nullable = false)
    boolean edited;
}

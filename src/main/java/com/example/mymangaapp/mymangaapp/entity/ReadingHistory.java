package com.example.mymangaapp.mymangaapp.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Getter
@Entity
@Table(name = "reading_history", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "manga_id"}))
public class ReadingHistory extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manga_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Manga manga;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "last_chapter_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Chapter lastChapter;

    @Column(nullable = false)
    private Instant lastReadAt;
}

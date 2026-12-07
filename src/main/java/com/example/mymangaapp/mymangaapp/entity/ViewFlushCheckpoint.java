package com.example.mymangaapp.mymangaapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** MySQL progress for the current immutable Redis view batch. */
@Entity
public class ViewFlushCheckpoint {
    @Id
    private int id;

    @Column(length = 36)
    private String batchId;

    @Column(nullable = false)
    private int processed;
}

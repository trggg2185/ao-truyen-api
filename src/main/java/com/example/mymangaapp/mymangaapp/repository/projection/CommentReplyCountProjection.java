package com.example.mymangaapp.mymangaapp.repository.projection;

public interface CommentReplyCountProjection {

    String getParentId();

    long getReplyCount();
}

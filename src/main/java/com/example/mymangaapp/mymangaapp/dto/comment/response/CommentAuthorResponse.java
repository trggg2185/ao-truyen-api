package com.example.mymangaapp.mymangaapp.dto.comment.response;

import com.example.mymangaapp.mymangaapp.dto.transgroup.response.TransGroupSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CommentAuthorResponse {

    String id;
    String username;
    String displayName;
    String avatar;
    UserStatus status;
    boolean admin;
    String groupRole;
    TransGroupSummaryResponse transGroup;
}

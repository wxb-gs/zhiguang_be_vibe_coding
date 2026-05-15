package com.tongji.comment.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentRow {
    private Long id;
    private Long knowpostId;
    private Long userId;
    private String userNickname;
    private String userAvatar;
    private String content;
    private Integer likeCount;
    private String status;
    private Boolean isPinned;
    private Instant createdAt;
}

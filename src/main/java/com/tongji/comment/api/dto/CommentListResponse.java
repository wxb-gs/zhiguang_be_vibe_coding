package com.tongji.comment.api.dto;

import java.time.Instant;
import java.util.List;

public record CommentListResponse(
        List<CommentItem> items,
        Long cursor
) {
    public record CommentItem(
            Long id,
            Long userId,
            String userNickname,
            String userAvatar,
            String content,
            Integer likeCount,
            Boolean liked,
            Boolean isPinned,
            String status,
            Instant createdAt
    ) {}
}

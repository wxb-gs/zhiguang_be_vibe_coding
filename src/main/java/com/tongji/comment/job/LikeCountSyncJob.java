package com.tongji.comment.job;

import com.tongji.comment.mapper.CommentMapper;
import com.tongji.comment.model.Comment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Component
public class LikeCountSyncJob {

    private final CommentMapper commentMapper;
    private final StringRedisTemplate redis;

    public LikeCountSyncJob(CommentMapper commentMapper,
                            StringRedisTemplate redis) {
        this.commentMapper = commentMapper;
        this.redis = redis;
    }

    @Scheduled(fixedRate = 300_000)
    public void syncLikeCounts() {
        Set<String> keys = redis.keys("cmt:like:cnt:*");
        if (keys == null || keys.isEmpty()) return;

        List<Comment> updates = new ArrayList<>();
        for (String key : keys) {
            try {
                String commentIdStr = key.substring("cmt:like:cnt:".length());
                long commentId = Long.parseLong(commentIdStr);

                String val = redis.opsForValue().get(key);
                if (val == null) continue;

                int cnt = Integer.parseInt(val);
                updates.add(Comment.builder()
                        .id(commentId)
                        .likeCount(cnt)
                        .build());
            } catch (Exception ignored) {
            }
        }

        if (!updates.isEmpty()) {
            commentMapper.batchUpdateLikeCount(updates);
        }
    }
}

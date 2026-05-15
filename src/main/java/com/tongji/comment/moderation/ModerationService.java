package com.tongji.comment.moderation;

import com.tongji.comment.mapper.CommentMapper;
import com.tongji.user.mapper.UserMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class ModerationService {

    private final CommentMapper commentMapper;
    private final UserMapper userMapper;
    private final StringRedisTemplate redis;

    private static final int UPGRADE_CHECK_COUNT = 20;
    private static final int DOWNGRADE_THRESHOLD = 3;

    public ModerationService(CommentMapper commentMapper,
                              UserMapper userMapper,
                              StringRedisTemplate redis) {
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
        this.redis = redis;
    }

    /**
     * 根据用户级别决定评论初始状态。
     */
    public String determineInitialStatus(long userId) {
        String tier = getUserTier(userId);
        return switch (tier) {
            case "TRUSTED" -> "APPROVED";
            case "RESTRICTED" -> "HIDDEN_PENDING";
            default -> "PENDING_REVIEW";
        };
    }

    /**
     * 获取用户评论级别，默认 NORMAL。
     */
    private String getUserTier(long userId) {
        String cached = redis.opsForValue().get("cmt:tier:" + userId);
        if (cached != null) return cached;

        String tier = userMapper.getCommentTier(userId);
        if (tier == null) tier = "NORMAL";
        redis.opsForValue().set("cmt:tier:" + userId, tier, java.time.Duration.ofHours(1));
        return tier;
    }

    /**
     * 审核通过后，检查是否满足升级条件。
     */
    public void onApproved(long userId) {
        int recentApproved = commentMapper.countRecentApproved(userId, UPGRADE_CHECK_COUNT);
        if (recentApproved >= UPGRADE_CHECK_COUNT) {
            userMapper.updateCommentTier(userId, "TRUSTED");
            redis.opsForValue().set("cmt:tier:" + userId, "TRUSTED", java.time.Duration.ofHours(1));
        }
    }

    /**
     * 审核拒绝后，检查是否满足降级条件。
     */
    public void onRejected(long userId) {
        int violations = commentMapper.countConfirmedViolations(userId);
        if (violations >= DOWNGRADE_THRESHOLD) {
            userMapper.updateCommentTier(userId, "RESTRICTED");
            redis.opsForValue().set("cmt:tier:" + userId, "RESTRICTED", java.time.Duration.ofHours(1));
        }
    }
}

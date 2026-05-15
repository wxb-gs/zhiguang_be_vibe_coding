package com.tongji.comment.service.impl;

import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.api.dto.CommentListResponse;
import com.tongji.comment.mapper.CommentMapper;
import com.tongji.comment.model.Comment;
import com.tongji.comment.model.CommentRow;
import com.tongji.comment.service.CommentService;
import com.tongji.comment.moderation.ModerationService;
import com.tongji.common.exception.BusinessException;
import com.tongji.common.exception.ErrorCode;
import com.tongji.counter.event.CounterEvent;
import com.tongji.counter.event.CounterEventProducer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class CommentServiceImpl implements CommentService {

    private final CommentMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final CounterEventProducer counterEventProducer;
    private final ModerationService moderationService;

    public CommentServiceImpl(CommentMapper mapper,
                               StringRedisTemplate redis,
                               ObjectMapper objectMapper,
                               CounterEventProducer counterEventProducer,
                               ModerationService moderationService) {
        this.mapper = mapper;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.counterEventProducer = counterEventProducer;
        this.moderationService = moderationService;
    }

    // ---- create ----

    @Override
    @Transactional
    public long create(long userId, long knowpostId, CommentCreateRequest request) {
        long id = ThreadLocalRandom.current().nextLong(Long.MAX_VALUE);
        String status = moderationService.determineInitialStatus(userId);

        Comment comment = Comment.builder()
                .id(id)
                .knowpostId(knowpostId)
                .userId(userId)
                .content(request.content())
                .likeCount(0)
                .status(status)
                .isPinned(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        mapper.insert(comment);

        // 仅审核通过才计入 counter
        if ("APPROVED".equals(status)) {
            publishCommentDelta(knowpostId, userId, 1);
        }

        // 写入 Redis ZSet（最新排序），审核中/已通过都写
        double score = (double) System.currentTimeMillis();
        redis.opsForZSet().add("cmt:time:" + knowpostId, String.valueOf(id), score);
        redis.expire("cmt:time:" + knowpostId, Duration.ofHours(2));

        // 热度 ZSet 初始化 score = 时间戳
        redis.opsForZSet().add("cmt:hot:" + knowpostId, String.valueOf(id), score);

        return id;
    }

    // ---- list ----

    @Override
    public CommentListResponse list(Long knowpostId, Long currentUserId, String sort, int limit, Long cursor) {
        String zsetKey = "cmt:" + ("hot".equals(sort) ? "hot:" : "time:") + knowpostId;

        double max = cursor == null ? Double.POSITIVE_INFINITY : cursor.doubleValue();
        double min = Double.NEGATIVE_INFINITY;
        Set<String> cached = redis.opsForZSet()
                .reverseRangeByScore(zsetKey, min, max, 0, limit);

        List<CommentRow> rows;
        if (cached != null && !cached.isEmpty()) {
            List<Long> ids = new ArrayList<>(cached.size());
            for (String s : cached) ids.add(Long.valueOf(s));
            rows = loadCommentRows(ids, knowpostId);
            if (rows == null || rows.isEmpty()) {
                rows = loadFromDbAndFillCache(knowpostId, zsetKey, sort, limit, null);
            }
        } else {
            rows = loadFromDbAndFillCache(knowpostId, zsetKey, sort, limit, null);
        }

        // 组装响应
        List<CommentListResponse.CommentItem> items = new ArrayList<>();
        Long nextCursor = null;

        if (rows != null && !rows.isEmpty()) {
            List<Long> commentIds = rows.stream().map(CommentRow::getId).toList();
            List<Long> likedIds = Collections.emptyList();
            if (currentUserId != null) {
                likedIds = loadUserLikeStatus(knowpostId, currentUserId, commentIds);
            }

            for (CommentRow row : rows) {
                items.add(new CommentListResponse.CommentItem(
                        row.getId(),
                        row.getUserId(),
                        row.getUserNickname(),
                        row.getUserAvatar(),
                        row.getContent(),
                        row.getLikeCount(),
                        likedIds.contains(row.getId()),
                        row.getIsPinned(),
                        row.getStatus(),
                        row.getCreatedAt()
                ));
            }

            CommentRow last = rows.get(rows.size() - 1);
            nextCursor = last.getCreatedAt().toEpochMilli();
        }

        return new CommentListResponse(items, nextCursor);
    }

    private List<CommentRow> loadFromDbAndFillCache(Long knowpostId, String zsetKey,
                                                     String sort, int limit, Long cursor) {
        int fetchSize = Math.max(limit, 100);
        if ("hot".equals(sort)) {
            List<CommentRow> hotRows = mapper.listByKnowpostHot(knowpostId, fetchSize, 0);
            for (CommentRow r : hotRows) {
                double score = r.getLikeCount() != null ? r.getLikeCount().doubleValue() : 0.0;
                redis.opsForZSet().add(zsetKey, String.valueOf(r.getId()), score);
            }
            redis.expire(zsetKey, Duration.ofHours(2));
            return hotRows.size() > limit ? hotRows.subList(0, limit) : hotRows;
        } else {
            Map<Long, Map<String, Object>> rowMap = mapper.listRowsByKnowpost(knowpostId, fetchSize, 0);
            fillZSet(zsetKey, rowMap, "id", "created_at", null);
            redis.expire(zsetKey, Duration.ofHours(2));
        }
        return mapper.listByKnowpost(knowpostId, limit, 0);
    }

    private List<CommentRow> loadCommentRows(List<Long> ids, Long knowpostId) {
        List<CommentRow> all = mapper.listByKnowpost(knowpostId, 1000, 0);
        if (all == null || all.isEmpty()) return Collections.emptyList();
        List<CommentRow> result = new ArrayList<>();
        for (CommentRow row : all) {
            if (ids.contains(row.getId())) {
                result.add(row);
            }
        }
        return result;
    }

    private List<Long> loadUserLikeStatus(Long knowpostId, Long userId, List<Long> commentIds) {
        String redisKey = "cmt:liked:" + knowpostId + ":" + userId;
        Set<String> cached = redis.opsForSet().members(redisKey);
        if (cached != null && !cached.isEmpty()) {
            return cached.stream().map(Long::valueOf).toList();
        }
        List<Long> dbLiked = mapper.listLikedCommentIds(commentIds, userId);
        if (!dbLiked.isEmpty()) {
            for (Long cid : dbLiked) {
                redis.opsForSet().add(redisKey, String.valueOf(cid));
            }
        }
        redis.expire(redisKey, Duration.ofMinutes(30));
        return dbLiked;
    }

    // ---- delete ----

    @Override
    @Transactional
    public void delete(long userId, long commentId) {
        int affected = mapper.softDelete(commentId, userId);
        if (affected == 0) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        Comment c = mapper.findById(commentId);
        redis.opsForZSet().remove("cmt:time:" + c.getKnowpostId(), String.valueOf(commentId));
        redis.opsForZSet().remove("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId));
    }

    @Override
    @Transactional
    public void deleteByPostAuthor(long userId, long commentId) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        Long postAuthorId = mapper.getKnowpostAuthorId(c.getKnowpostId());
        if (postAuthorId == null || !postAuthorId.equals(userId)) {
            throw new BusinessException(ErrorCode.COMMENT_ACCESS_DENIED);
        }
        mapper.softDeleteByPostAuthor(commentId, c.getKnowpostId());
        redis.opsForZSet().remove("cmt:time:" + c.getKnowpostId(), String.valueOf(commentId));
        redis.opsForZSet().remove("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId));
    }

    // ---- helpers ----

    private void publishCommentDelta(long knowpostId, long userId, int delta) {
        try {
            counterEventProducer.publish(new CounterEvent("knowpost", String.valueOf(knowpostId), "comment", 3, userId, delta));
        } catch (Exception ignored) {}
    }

    private void fillZSet(String key, Map<Long, Map<String, Object>> rows,
                          String idField, String tsField, Long cursor) {
        for (Map<String, Object> r : rows.values()) {
            Object idObj = r.get(idField);
            Object tsObj = r.get(tsField);
            if (idObj == null || tsObj == null) continue;
            long score = tsScore(tsObj);
            if (cursor == null || score <= cursor) {
                redis.opsForZSet().add(key, String.valueOf(idObj), score);
            }
        }
    }

    private long tsScore(Object tsObj) {
        if (tsObj instanceof java.sql.Timestamp ts) return ts.getTime();
        if (tsObj instanceof java.util.Date d) return d.getTime();
        return System.currentTimeMillis();
    }

    // ---- like / unlike ----

    @Override
    @Transactional
    public void like(long userId, long commentId) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        int exists = mapper.existsLike(commentId, userId);
        if (exists > 0) {
            throw new BusinessException(ErrorCode.COMMENT_ALREADY_LIKED);
        }

        long id = ThreadLocalRandom.current().nextLong(Long.MAX_VALUE);
        mapper.insertLike(id, commentId, userId);

        // Redis 计数 +1
        redis.opsForValue().increment("cmt:like:cnt:" + commentId);

        // Redis 用户点赞状态追加
        String likedKey = "cmt:liked:" + c.getKnowpostId() + ":" + userId;
        redis.opsForSet().add(likedKey, String.valueOf(commentId));

        // 更新热度 ZSet score
        String cntStr = redis.opsForValue().get("cmt:like:cnt:" + commentId);
        double hotScore = cntStr != null ? Double.parseDouble(cntStr) : c.getLikeCount().doubleValue();
        redis.opsForZSet().add("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId), hotScore);
    }

    @Override
    @Transactional
    public void unlike(long userId, long commentId) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        int exists = mapper.existsLike(commentId, userId);
        if (exists == 0) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_LIKED);
        }

        mapper.deleteLike(commentId, userId);

        // Redis 计数 -1
        redis.opsForValue().decrement("cmt:like:cnt:" + commentId);

        // Redis 用户点赞状态移除
        String likedKey = "cmt:liked:" + c.getKnowpostId() + ":" + userId;
        redis.opsForSet().remove(likedKey, String.valueOf(commentId));

        // 热度降分
        String cntStr = redis.opsForValue().get("cmt:like:cnt:" + commentId);
        double hotScore = cntStr != null ? Math.max(0, Double.parseDouble(cntStr)) : 0.0;
        redis.opsForZSet().add("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId), hotScore);
    }

    // ---- pin ----

    @Override
    @Transactional
    public void pin(long userId, long commentId, boolean isPinned) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        Long postAuthorId = mapper.getKnowpostAuthorId(c.getKnowpostId());
        if (postAuthorId == null || !postAuthorId.equals(userId)) {
            throw new BusinessException(ErrorCode.COMMENT_ACCESS_DENIED);
        }

        mapper.pin(commentId, isPinned);
    }

    // ---- report ----

    @Override
    @Transactional
    public void report(long reporterId, long commentId, String reason) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        int exists = mapper.existsReport(commentId, reporterId);
        if (exists > 0) {
            throw new BusinessException(ErrorCode.COMMENT_ALREADY_REPORTED);
        }

        long id = ThreadLocalRandom.current().nextLong(Long.MAX_VALUE);
        mapper.insertReport(id, commentId, reporterId, reason);
    }

    // ---- approve / reject ----

    @Override
    @Transactional
    public void approve(long commentId) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        boolean wasNotApproved = !"APPROVED".equals(c.getStatus());
        mapper.updateStatus(commentId, "APPROVED");

        if (wasNotApproved) {
            publishCommentDelta(c.getKnowpostId(), c.getUserId(), 1);
            moderationService.onApproved(c.getUserId());
        }
    }

    @Override
    @Transactional
    public void reject(long commentId) {
        Comment c = mapper.findById(commentId);
        if (c == null) {
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }

        mapper.updateStatus(commentId, "REJECTED");
        moderationService.onRejected(c.getUserId());

        redis.opsForZSet().remove("cmt:time:" + c.getKnowpostId(), String.valueOf(commentId));
        redis.opsForZSet().remove("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId));
    }
}

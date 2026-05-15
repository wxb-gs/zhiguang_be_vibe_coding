# 评论模块实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为知光社区新增评论模块，支持知文下扁平评论的发表、列表、点赞、举报、置顶与分级审核。

**Architecture:** 评论主存 MySQL，Redis ZSet 维护评论列表缓存（Redis → DB 两层读链路，Caffeine 本地缓存延后到 v2），评论计数走 counter 模块 SDS idx=3，评论点赞计数走 Redis INCR + 异步刷 DB，点赞关系走 DB + Redis Set 缓存。遵循项目 relation 模块的构造函数注入和 controller 模式，knowpost feed 的缓存回填模式。

**Tech Stack:** Spring Boot 3.x, MyBatis 3.0.3, Redis (StringRedisTemplate), MySQL, Kafka (counter events), Lombok

---

### Task 1: SQL schema DDL

**Files:**
- Create: `src/main/resources/sql/comment_schema.sql`

- [ ] **Step 1: Write the DDL file**

```sql
-- ============================================================
-- 评论系统建表脚本
-- ============================================================

CREATE TABLE comment (
    id BIGINT PRIMARY KEY,
    knowpost_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    content TEXT NOT NULL COMMENT '富文本内容 JSON',
    like_count INT NOT NULL DEFAULT 0 COMMENT '点赞数（异步刷新兜底）',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING_REVIEW' COMMENT 'APPROVED/PENDING_REVIEW/HIDDEN_PENDING/REJECTED/DELETED',
    is_pinned TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_knowpost_status (knowpost_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论表';

CREATE TABLE comment_like (
    id BIGINT PRIMARY KEY,
    comment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_comment_user (comment_id, user_id),
    INDEX idx_comment_id (comment_id),
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论点赞表';

CREATE TABLE comment_report (
    id BIGINT PRIMARY KEY,
    comment_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    reason VARCHAR(255) NOT NULL DEFAULT '' COMMENT '举报原因',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/HANDLED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_comment_id (comment_id),
    INDEX idx_reporter (reporter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论举报表';

-- user 表新增 comment_tier 字段
ALTER TABLE users ADD COLUMN comment_tier VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT 'TRUSTED/NORMAL/RESTRICTED';
```

- [ ] **Step 2: Execute the DDL against local MySQL**

Run: Connect to local MySQL and execute `src/main/resources/sql/comment_schema.sql`
Expected: Tables created successfully, user table altered.

- [ ] **Step 3: Commit**

```bash
git add src/main/resources/sql/comment_schema.sql
git commit -m "feat(comment): add comment DDL schema"
```

---

### Task 2: Model classes

**Files:**
- Create: `src/main/java/com/tongji/comment/model/Comment.java`
- Create: `src/main/java/com/tongji/comment/model/CommentLike.java`
- Create: `src/main/java/com/tongji/comment/model/CommentReport.java`
- Create: `src/main/java/com/tongji/comment/model/CommentRow.java`

- [ ] **Step 1: Write Comment.java**

```java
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
public class Comment {
    private Long id;
    private Long knowpostId;
    private Long userId;
    private String content;
    private Integer likeCount;
    private String status;
    private Boolean isPinned;
    private Instant createdAt;
    private Instant updatedAt;
}
```

- [ ] **Step 2: Write CommentLike.java**

```java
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
public class CommentLike {
    private Long id;
    private Long commentId;
    private Long userId;
    private Instant createdAt;
}
```

- [ ] **Step 3: Write CommentReport.java**

```java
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
public class CommentReport {
    private Long id;
    private Long commentId;
    private Long reporterId;
    private String reason;
    private String status;
    private Instant createdAt;
}
```

- [ ] **Step 4: Write CommentRow.java**

CommentRow is used for list queries that JOIN user info, following the KnowPostFeedRow pattern.

```java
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
```

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/tongji/comment/model/
git commit -m "feat(comment): add model classes"
```

---

### Task 3: Error codes

**Files:**
- Modify: `src/main/java/com/tongji/common/exception/ErrorCode.java`

- [ ] **Step 1: Add comment error codes**

Add the following entries to the `ErrorCode` enum, before the closing `;`:

```java
COMMENT_NOT_FOUND("COMMENT_NOT_FOUND", "评论不存在"),
COMMENT_ACCESS_DENIED("COMMENT_ACCESS_DENIED", "无权操作该评论"),
COMMENT_ALREADY_REPORTED("COMMENT_ALREADY_REPORTED", "已举报过该评论"),
COMMENT_ALREADY_LIKED("COMMENT_ALREADY_LIKED", "已点赞过该评论"),
COMMENT_NOT_LIKED("COMMENT_NOT_LIKED", "未点赞该评论，无法取消"),
```

Edit: Add the new entries to the enum in `src/main/java/com/tongji/common/exception/ErrorCode.java`.

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/common/exception/ErrorCode.java
git commit -m "feat(comment): add comment error codes"
```

---

### Task 4: Mapper interface + XML

**Files:**
- Create: `src/main/java/com/tongji/comment/mapper/CommentMapper.java`
- Create: `src/main/resources/mapper/CommentMapper.xml`

- [ ] **Step 1: Write CommentMapper.java**

```java
package com.tongji.comment.mapper;

import com.tongji.comment.model.Comment;
import com.tongji.comment.model.CommentRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.MapKey;

import java.util.List;
import java.util.Map;

@Mapper
public interface CommentMapper {

    int insert(Comment comment);

    Comment findById(@Param("id") Long id);

    List<CommentRow> listByKnowpost(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @MapKey("id")
    Map<Long, Map<String, Object>> listRowsByKnowpost(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    int softDelete(@Param("id") Long id, @Param("userId") Long userId);

    int softDeleteByPostAuthor(@Param("id") Long id, @Param("knowpostId") Long knowpostId);

    int updateStatus(@Param("id") Long id, @Param("status") String status);

    int pin(@Param("id") Long id, @Param("isPinned") Boolean isPinned);

    int updateLikeCount(@Param("id") Long id, @Param("likeCount") Integer likeCount);

    /** 批量更新点赞数（异步刷新用） */
    int batchUpdateLikeCount(@Param("list") List<Comment> list);

    /** 查找所有可能过期的 like_count（Redis 中有值但 DB 未同步的） */
    List<Comment> listRecentActive(@Param("sinceMinutes") int sinceMinutes);

    // ---- comment_like ----

    int insertLike(@Param("id") Long id,
                   @Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    int deleteLike(@Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    int existsLike(@Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    /** 批量查询指定评论中当前用户的点赞状态 */
    List<Long> listLikedCommentIds(@Param("commentIds") List<Long> commentIds,
                                    @Param("userId") Long userId);

    int countLikes(@Param("commentId") Long commentId);

    /** 按点赞数排序的评论列表 */
    List<CommentRow> listByKnowpostHot(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    // ---- comment_report ----

    int insertReport(@Param("id") Long id,
                     @Param("commentId") Long commentId,
                     @Param("reporterId") Long reporterId,
                     @Param("reason") String reason);

    int existsReport(@Param("commentId") Long commentId,
                     @Param("reporterId") Long reporterId);

    /** 统计用户被确认违规的举报次数 */
    int countConfirmedViolations(@Param("userId") Long userId);

    /** 统计用户最近 N 条评论的审核通过数（用于升级判定） */
    int countRecentApproved(@Param("userId") Long userId,
                            @Param("limit") int limit);

    /** 获取知文作者 ID */
    Long getKnowpostAuthorId(@Param("knowpostId") Long knowpostId);
}
```

- [ ] **Step 2: Write CommentMapper.xml**

```xml
<?xml version="1.0" encoding="UTF-8" ?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="com.tongji.comment.mapper.CommentMapper">

    <resultMap id="CommentResultMap" type="com.tongji.comment.model.Comment">
        <id property="id" column="id" />
        <result property="knowpostId" column="knowpost_id" />
        <result property="userId" column="user_id" />
        <result property="content" column="content" />
        <result property="likeCount" column="like_count" />
        <result property="status" column="status" />
        <result property="isPinned" column="is_pinned" />
        <result property="createdAt" column="created_at" />
        <result property="updatedAt" column="updated_at" />
    </resultMap>

    <insert id="insert" parameterType="com.tongji.comment.model.Comment">
        INSERT INTO comment (id, knowpost_id, user_id, content, like_count, status, is_pinned, created_at, updated_at)
        VALUES (#{id}, #{knowpostId}, #{userId}, #{content}, #{likeCount}, #{status}, #{isPinned}, #{createdAt}, #{updatedAt})
    </insert>

    <select id="findById" parameterType="long" resultMap="CommentResultMap">
        SELECT * FROM comment WHERE id = #{id}
    </select>

    <select id="listByKnowpost" resultType="com.tongji.comment.model.CommentRow">
        SELECT
            c.id,
            c.knowpost_id AS knowpostId,
            c.user_id AS userId,
            u.nickname AS userNickname,
            u.avatar AS userAvatar,
            c.content,
            c.like_count AS likeCount,
            c.status,
            c.is_pinned AS isPinned,
            c.created_at AS createdAt
        FROM comment c
        JOIN users u ON c.user_id = u.id
        WHERE c.knowpost_id = #{knowpostId}
          AND c.status IN ('APPROVED', 'PENDING_REVIEW')
          AND c.is_pinned = 0
        ORDER BY c.created_at DESC
        LIMIT #{limit} OFFSET #{offset}
    </select>

    <select id="listRowsByKnowpost" resultType="java.util.HashMap">
        SELECT
            c.id,
            c.knowpost_id AS knowpost_id,
            c.user_id AS user_id,
            c.content,
            c.like_count AS like_count,
            c.status,
            c.is_pinned AS is_pinned,
            c.created_at
        FROM comment c
        WHERE c.knowpost_id = #{knowpostId}
          AND c.status IN ('APPROVED', 'PENDING_REVIEW')
        ORDER BY c.created_at DESC
        LIMIT #{limit} OFFSET #{offset}
    </select>

    <update id="softDelete">
        UPDATE comment
        SET status = 'DELETED', updated_at = NOW()
        WHERE id = #{id} AND user_id = #{userId} AND status != 'DELETED'
    </update>

    <update id="softDeleteByPostAuthor">
        UPDATE comment
        SET status = 'DELETED', updated_at = NOW()
        WHERE id = #{id} AND status != 'DELETED'
    </update>

    <update id="updateStatus">
        UPDATE comment SET status = #{status}, updated_at = NOW() WHERE id = #{id}
    </update>

    <update id="pin">
        UPDATE comment SET is_pinned = #{isPinned}, updated_at = NOW() WHERE id = #{id}
    </update>

    <update id="updateLikeCount">
        UPDATE comment SET like_count = #{likeCount}, updated_at = NOW() WHERE id = #{id}
    </update>

    <update id="batchUpdateLikeCount" parameterType="java.util.List">
        <foreach collection="list" item="item" separator=";">
            UPDATE comment SET like_count = #{item.likeCount}, updated_at = NOW() WHERE id = #{item.id}
        </foreach>
    </update>

    <select id="listRecentActive" resultMap="CommentResultMap">
        SELECT * FROM comment
        WHERE updated_at >= DATE_SUB(NOW(), INTERVAL #{sinceMinutes} MINUTE)
          AND status IN ('APPROVED', 'PENDING_REVIEW')
    </select>

    <!-- comment_like -->
    <insert id="insertLike">
        INSERT INTO comment_like (id, comment_id, user_id, created_at)
        VALUES (#{id}, #{commentId}, #{userId}, NOW())
    </insert>

    <delete id="deleteLike">
        DELETE FROM comment_like WHERE comment_id = #{commentId} AND user_id = #{userId}
    </delete>

    <select id="existsLike" resultType="int">
        SELECT COUNT(*) FROM comment_like WHERE comment_id = #{commentId} AND user_id = #{userId}
    </select>

    <select id="listLikedCommentIds" resultType="long">
        SELECT comment_id FROM comment_like
        WHERE comment_id IN
        <foreach collection="commentIds" item="id" open="(" separator="," close=")">
            #{id}
        </foreach>
        AND user_id = #{userId}
    </select>

    <select id="countLikes" resultType="int">
        SELECT COUNT(*) FROM comment_like WHERE comment_id = #{commentId}
    </select>

    <select id="listByKnowpostHot" resultType="com.tongji.comment.model.CommentRow">
        SELECT
            c.id,
            c.knowpost_id AS knowpostId,
            c.user_id AS userId,
            u.nickname AS userNickname,
            u.avatar AS userAvatar,
            c.content,
            c.like_count AS likeCount,
            c.status,
            c.is_pinned AS isPinned,
            c.created_at AS createdAt
        FROM comment c
        JOIN users u ON c.user_id = u.id
        WHERE c.knowpost_id = #{knowpostId}
          AND c.status IN ('APPROVED', 'PENDING_REVIEW')
          AND c.is_pinned = 0
        ORDER BY c.like_count DESC, c.created_at DESC
        LIMIT #{limit} OFFSET #{offset}
    </select>

    <!-- comment_report -->
    <insert id="insertReport">
        INSERT INTO comment_report (id, comment_id, reporter_id, reason, status, created_at)
        VALUES (#{id}, #{commentId}, #{reporterId}, #{reason}, 'PENDING', NOW())
    </insert>

    <select id="existsReport" resultType="int">
        SELECT COUNT(*) FROM comment_report
        WHERE comment_id = #{commentId} AND reporter_id = #{reporterId}
    </select>

    <select id="countConfirmedViolations" resultType="int">
        SELECT COUNT(*) FROM comment_report
        WHERE comment_id IN (SELECT id FROM comment WHERE user_id = #{userId})
          AND status = 'HANDLED'
    </select>

    <select id="countRecentApproved" resultType="int">
        SELECT COUNT(*) FROM (
            SELECT id FROM comment
            WHERE user_id = #{userId}
            ORDER BY created_at DESC
            LIMIT #{limit}
        ) t WHERE id IN (
            SELECT id FROM comment WHERE user_id = #{userId} AND status = 'APPROVED'
        )
    </select>

    <select id="getKnowpostAuthorId" resultType="long">
        SELECT creator_id FROM know_posts WHERE id = #{knowpostId}
    </select>

</mapper>
```

- [ ] **Step 3: Verify compilation**

Run: `mvn clean compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/tongji/comment/mapper/CommentMapper.java src/main/resources/mapper/CommentMapper.xml
git commit -m "feat(comment): add mapper interface and XML"
```

---

### Task 5: Service interface

**Files:**
- Create: `src/main/java/com/tongji/comment/service/CommentService.java`

- [ ] **Step 1: Write CommentService.java**

```java
package com.tongji.comment.service;

import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.api.dto.CommentListResponse;

public interface CommentService {

    /** 发表评论，返回评论 ID */
    long create(long userId, long knowpostId, CommentCreateRequest request);

    /** 查询评论列表（游标分页），返回列表响应含 cursor */
    CommentListResponse list(Long knowpostId, Long currentUserId, String sort, int limit, Long cursor);

    /** 删除评论（作者本人） */
    void delete(long userId, long commentId);

    /** 删除评论（知文作者） */
    void deleteByPostAuthor(long userId, long commentId);

    /** 点赞 */
    void like(long userId, long commentId);

    /** 取消点赞 */
    void unlike(long userId, long commentId);

    /** 举报 */
    void report(long reporterId, long commentId, String reason);

    /** 置顶 */
    void pin(long userId, long commentId, boolean isPinned);

    /** 审核通过 */
    void approve(long commentId);

    /** 审核拒绝 */
    void reject(long commentId);
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/comment/service/CommentService.java
git commit -m "feat(comment): add service interface"
```

---

### Task 6: Service implementation — create, delete, list

**Files:**
- Create: `src/main/java/com/tongji/comment/service/impl/CommentServiceImpl.java`

- [ ] **Step 1: Write CommentServiceImpl.java (skeleton + constructor)**

```java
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

        // 热度 ZSet 初始化 score = 0 + 时间衰减
        redis.opsForZSet().add("cmt:hot:" + knowpostId, String.valueOf(id), score);

        return id;
    }

    // ---- list ----

    @Override
    public CommentListResponse list(Long knowpostId, Long currentUserId, String sort, int limit, Long cursor) {
        String zsetKey = "cmt:" + ("hot".equals(sort) ? "hot:" : "time:") + knowpostId;

        // 先查置顶评论
        // 置顶评论不参与缓存分页逻辑，单独查
        // 简化：v1 暂不处理置顶在列表中的排序问题，按 ZSet 游标分页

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
                // 缓存命中但 DB 读不到数据（可能是过期脏数据），回退到 DB 查询
                rows = loadFromDbAndFillCache(knowpostId, zsetKey, sort, limit, cursor != null ? maxValue : null);
            }
        } else {
            rows = loadFromDbAndFillCache(knowpostId, zsetKey, sort, limit, null);
        }

        // 组装响应
        List<CommentListResponse.CommentItem> items = new ArrayList<>();
        Long nextCursor = null;

        if (rows != null && !rows.isEmpty()) {
            // 查询当前用户的点赞状态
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

            // 游标：最后一条的创建时间戳
            CommentRow last = rows.get(rows.size() - 1);
            nextCursor = last.getCreatedAt().toEpochMilli();
        }

        return new CommentListResponse(items, nextCursor);
    }

    private List<CommentRow> loadFromDbAndFillCache(Long knowpostId, String zsetKey,
                                                     String sort, int limit, Long cursor) {
        int fetchSize = Math.max(limit, 100);
        Map<Long, Map<String, Object>> rows;
        // 从 DB 读取数据并根据 sort 选择查询
        if ("hot".equals(sort)) {
            // 热度排序走 DB 直接查
            List<CommentRow> hotRows = mapper.listByKnowpostHot(knowpostId, fetchSize, 0);
            // 填充 ZSet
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
        // 回填后返回
        return mapper.listByKnowpost(knowpostId, limit, 0);
    }

    private List<CommentRow> loadCommentRows(List<Long> ids, Long knowpostId) {
        // 批量从 DB 加载按时间排序的评论，保持 ZSet 顺序
        // 简化：直接按 knowpostId 查询全量再过滤（小规模场景足够）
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
        // 从 DB 加载并缓存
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
        // 删除后减少计数
        Comment c = mapper.findById(commentId);
        if (c != null && "APPROVED".equals(c.getStatus())) {
            // 已被软删除，不再减计数
        }
        // 从 ZSet 移除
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
            // SDS idx=3 为 comment 计数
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

    private static final Double maxValue = Double.POSITIVE_INFINITY;
}
```

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/comment/service/impl/CommentServiceImpl.java
git commit -m "feat(comment): add service impl - create, delete, list"
```

---

### Task 7: Service implementation — like, unlike, pin, report, approve, reject

**Files:**
- Modify: `src/main/java/com/tongji/comment/service/impl/CommentServiceImpl.java`

- [ ] **Step 1: Add like/unlike methods**

Append these methods to `CommentServiceImpl.java` before the closing `}`:

```java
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
```

- [ ] **Step 2: Add pin method**

```java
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
```

- [ ] **Step 3: Add report method**

```java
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
```

- [ ] **Step 4: Add approve/reject methods**

```java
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

    // 从 PENDING_REVIEW / HIDDEN_PENDING 转为 APPROVED，计数 +1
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

    // 从 ZSet 中移除
    redis.opsForZSet().remove("cmt:time:" + c.getKnowpostId(), String.valueOf(commentId));
    redis.opsForZSet().remove("cmt:hot:" + c.getKnowpostId(), String.valueOf(commentId));
}
```

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/tongji/comment/service/impl/CommentServiceImpl.java
git commit -m "feat(comment): add like, unlike, pin, report, approve, reject"
```

---

### Task 8: ModerationService

**Files:**
- Create: `src/main/java/com/tongji/comment/moderation/ModerationService.java`

- [ ] **Step 1: Write ModerationService.java**

```java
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
        // 先从 Redis 缓存读取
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
```

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/comment/moderation/ModerationService.java
git commit -m "feat(comment): add moderation service"
```

---

### Task 9: Controller + DTOs

**Files:**
- Create: `src/main/java/com/tongji/comment/api/CommentController.java`
- Create: `src/main/java/com/tongji/comment/api/dto/CommentCreateRequest.java`
- Create: `src/main/java/com/tongji/comment/api/dto/CommentListResponse.java`
- Create: `src/main/java/com/tongji/comment/api/dto/CommentReportRequest.java`

- [ ] **Step 1: Write DTOs**

`CommentCreateRequest.java`:

```java
package com.tongji.comment.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CommentCreateRequest(
        @NotBlank String content
) {}
```

`CommentReportRequest.java`:

```java
package com.tongji.comment.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CommentReportRequest(
        @NotBlank String reason
) {}
```

`CommentListResponse.java`:

```java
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
```

- [ ] **Step 2: Write CommentController.java**

```java
package com.tongji.comment.api;

import com.tongji.auth.token.JwtService;
import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.api.dto.CommentListResponse;
import com.tongji.comment.api.dto.CommentReportRequest;
import com.tongji.comment.service.CommentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Validated
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;
    private final JwtService jwtService;

    @PostMapping("/knowposts/{postId}/comments")
    public ResponseEntity<Long> create(@PathVariable("postId") long postId,
                                        @Valid @RequestBody CommentCreateRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        long id = commentService.create(userId, postId, request);
        return ResponseEntity.ok(id);
    }

    @GetMapping("/knowposts/{postId}/comments")
    public CommentListResponse list(@PathVariable("postId") long postId,
                                     @RequestParam(value = "sort", defaultValue = "hot") String sort,
                                     @RequestParam(value = "limit", defaultValue = "20") int limit,
                                     @RequestParam(value = "cursor", required = false) Long cursor,
                                     @AuthenticationPrincipal Jwt jwt) {
        Long currentUserId = null;
        if (jwt != null) {
            currentUserId = jwtService.extractUserId(jwt);
        }
        int l = Math.min(Math.max(limit, 1), 50);
        return commentService.list(postId, currentUserId, sort, l, cursor);
    }

    @DeleteMapping("/comments/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.delete(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/comments/{id}/like")
    public ResponseEntity<Void> like(@PathVariable("id") long id,
                                      @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.like(userId, id);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/comments/{id}/like")
    public ResponseEntity<Void> unlike(@PathVariable("id") long id,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.unlike(userId, id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/comments/{id}/report")
    public ResponseEntity<Void> report(@PathVariable("id") long id,
                                        @Valid @RequestBody CommentReportRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.report(userId, id, request.reason());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/comments/{id}/pin")
    public ResponseEntity<Void> pin(@PathVariable("id") long id,
                                     @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.pin(userId, id, true);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/comments/{id}/pin")
    public ResponseEntity<Void> unpin(@PathVariable("id") long id,
                                       @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.pin(userId, id, false);
        return ResponseEntity.ok().build();
    }
}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/tongji/comment/api/
git commit -m "feat(comment): add controller and DTOs"
```

---

### Task 10: SecurityConfig update

**Files:**
- Modify: `src/main/java/com/tongji/auth/config/SecurityConfig.java`

- [ ] **Step 1: Add comment GET endpoint to whitelist**

In `SecurityConfig.java`, after the line:
```java
.requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/knowposts/detail/*")
.permitAll()
```

Add:
```java
// 评论列表公开（已发布知文）
.requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/knowposts/*/comments")
.permitAll()
```

- [ ] **Step 2: Compile and verify**

Run: `mvn clean compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/tongji/auth/config/SecurityConfig.java
git commit -m "feat(comment): allow public access to comment list"
```

---

### Task 11: CounterSchema — 注册 comment 计数指标

**Files:**
- Modify: `src/main/java/com/tongji/counter/schema/CounterSchema.java`

- [ ] **Step 1: Add IDX_COMMENT constant and register in NAME_TO_IDX and SUPPORTED_METRICS**

In `CounterSchema.java`, add after `IDX_FAV = 2`:

```java
public static final int IDX_COMMENT = 3;
```

In `NAME_TO_IDX` map, add the mapping:

```java
public static final Map<String, Integer> NAME_TO_IDX = Map.of(
        "like", IDX_LIKE,
        "fav", IDX_FAV,
        "comment", IDX_COMMENT
);
```

Note: `SUPPORTED_METRICS` is derived from `NAME_TO_IDX.keySet()`, so it auto-includes "comment" after the map update.

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/counter/schema/CounterSchema.java
git commit -m "feat(counter): register comment metric in CounterSchema"
```

---

### Task 12: UserMapper extension for comment_tier

**Files:**
- Modify: `src/main/java/com/tongji/user/mapper/UserMapper.java`
- Modify: `src/main/resources/mapper/UserMapper.xml`

- [ ] **Step 1: Check existing UserMapper**

The UserMapper is in `com.tongji.user.mapper`. The UserMapper.xml is in `src/main/resources/mapper/UserMapper.xml`. Add the two new methods.

In `UserMapper.java`, add:

```java
String getCommentTier(@Param("userId") Long userId);

int updateCommentTier(@Param("userId") Long userId, @Param("tier") String tier);
```

In `UserMapper.xml`, add:

```xml
<select id="getCommentTier" resultType="string">
    SELECT comment_tier FROM users WHERE id = #{userId}
</select>

<update id="updateCommentTier">
    UPDATE users SET comment_tier = #{tier} WHERE id = #{userId}
</update>
```

- [ ] **Step 2: Commit**

```bash
git add src/main/java/com/tongji/user/mapper/UserMapper.java src/main/resources/mapper/UserMapper.xml
git commit -m "feat(comment): add comment_tier queries to UserMapper"
```

---

### Task 13: Like count sync scheduled task

**Files:**
- Create: `src/main/java/com/tongji/comment/job/LikeCountSyncJob.java`

- [ ] **Step 1: Write LikeCountSyncJob.java**

```java
package com.tongji.comment.job;

import com.tongji.comment.mapper.CommentMapper;
import com.tongji.comment.model.Comment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 每 5 分钟将 Redis 中的评论点赞计数异步刷新到 DB。
 */
@Component
public class LikeCountSyncJob {

    private final CommentMapper commentMapper;
    private final StringRedisTemplate redis;

    public LikeCountSyncJob(CommentMapper commentMapper,
                            StringRedisTemplate redis) {
        this.commentMapper = commentMapper;
        this.redis = redis;
    }

    @Scheduled(fixedRate = 300_000) // 每 5 分钟
    public void syncLikeCounts() {
        // 扫描 Redis 中所有评论点赞计数 key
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
                // 单个 key 解析失败不影响整体
            }
        }

        if (!updates.isEmpty()) {
            commentMapper.batchUpdateLikeCount(updates);
        }
    }
}
```

- [ ] **Step 2: Enable scheduling if not already enabled**

Check if `@EnableScheduling` exists in any config class. If not, add a config class:

```bash
# Check
grep -r "EnableScheduling" src/main/java/
```

If not found, create `src/main/java/com/tongji/config/SchedulingConfig.java`:

```java
package com.tongji.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class SchedulingConfig {}
```

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/tongji/comment/job/LikeCountSyncJob.java
git commit -m "feat(comment): add like count sync scheduled job"
```

---

### Task 14: Unit & integration tests

**Files:**
- Create: `src/test/java/com/tongji/comment/service/CommentServiceTest.java`
- Create: `src/test/java/com/tongji/comment/mapper/CommentMapperTest.java`

- [ ] **Step 1: Write CommentMapperTest.java**

```java
package com.tongji.comment.mapper;

import com.tongji.comment.model.Comment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CommentMapperTest {

    @Autowired
    private CommentMapper mapper;

    @Test
    void shouldInsertAndFindComment() {
        Comment c = Comment.builder()
                .id(1L)
                .knowpostId(100L)
                .userId(200L)
                .content("{\"blocks\":[{\"type\":\"text\",\"content\":\"hello\"}]}")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        mapper.insert(c);
        Comment found = mapper.findById(1L);
        assertNotNull(found);
        assertEquals(100L, found.getKnowpostId());
        assertEquals("APPROVED", found.getStatus());
    }

    @Test
    void shouldSoftDelete() {
        Comment c = Comment.builder()
                .id(2L)
                .knowpostId(101L)
                .userId(201L)
                .content("test")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        mapper.insert(c);
        int affected = mapper.softDelete(2L, 201L);
        assertEquals(1, affected);
    }

    @Test
    void shouldInsertAndCheckLike() {
        mapper.insertLike(3L, 1L, 200L);
        int exists = mapper.existsLike(1L, 200L);
        assertEquals(1, exists);

        int notExists = mapper.existsLike(1L, 999L);
        assertEquals(0, notExists);

        mapper.deleteLike(1L, 200L);
        exists = mapper.existsLike(1L, 200L);
        assertEquals(0, exists);
    }
}
```

- [ ] **Step 2: Write CommentServiceTest.java**

This focuses on unit tests with mocked dependencies for the service layer.

```java
package com.tongji.comment.service;

import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.mapper.CommentMapper;
import com.tongji.comment.model.Comment;
import com.tongji.comment.moderation.ModerationService;
import com.tongji.counter.event.CounterEventProducer;
import com.tongji.comment.service.impl.CommentServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.SetOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommentServiceTest {

    @Mock
    private CommentMapper mapper;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private CounterEventProducer counterEventProducer;
    @Mock
    private ModerationService moderationService;

    private CommentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CommentServiceImpl(mapper, redis, new ObjectMapper(),
                counterEventProducer, moderationService);
    }

    @Test
    void shouldCreateCommentAsPendingReviewForNormalUser() {
        when(moderationService.determineInitialStatus(anyLong())).thenReturn("PENDING_REVIEW");

        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zSetOps);
        when(zSetOps.add(anyString(), anyString(), anyDouble())).thenReturn(true);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);

        CommentCreateRequest req = new CommentCreateRequest("{\"blocks\":[{\"type\":\"text\",\"content\":\"hi\"}]}");
        long id = service.create(1L, 100L, req);

        verify(mapper).insert(any(Comment.class));
        // PENDING_REVIEW 不触发 counter delta
        verify(counterEventProducer, never()).publish(any());
    }

    @Test
    void shouldLikeComment() {
        Comment c = Comment.builder()
                .id(10L)
                .knowpostId(100L)
                .userId(200L)
                .content("test")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .build();

        when(mapper.findById(10L)).thenReturn(c);
        when(mapper.existsLike(10L, 1L)).thenReturn(0);

        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valOps);

        @SuppressWarnings("unchecked")
        SetOperations<String, String> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);

        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zSetOps);

        service.like(1L, 10L);

        verify(mapper).insertLike(anyLong(), eq(10L), eq(1L));
        verify(valOps).increment("cmt:like:cnt:10");
    }
}
```

- [ ] **Step 3: Run tests**

Run: `mvn test -Dtest=CommentMapperTest,CommentServiceTest`
Expected: PASS

- [ ] **Step 4: Commit**

```bash
git add src/test/java/com/tongji/comment/
git commit -m "test(comment): add mapper and service tests"
```

---

### Task 15: Full compile and verify

**Files:**
- None (verification only)

- [ ] **Step 1: Full compile**

Run: `mvn clean compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 2: Run all comment-related tests**

Run: `mvn test -Dtest=CommentMapperTest,CommentServiceTest`
Expected: All tests pass.

- [ ] **Step 3: Verify no unrelated changes**

Run: `git status`
Expected: Only files in the comment module, mapper XML, ErrorCode, SecurityConfig, UserMapper are modified.

- [ ] **Step 4: Commit (if any remaining changes)**

```bash
git add -A
git commit -m "chore(comment): final adjustments after full compile verification"
```

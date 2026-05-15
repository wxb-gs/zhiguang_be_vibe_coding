# 评论模块设计文档

## 概述

为知光社区新增评论模块，用户可在知文下发表评论，支持富文本内容、点赞、举报、置顶、审核等功能。

## 功能范围

- 知文下发表扁平结构评论（不支持嵌套）
- 富文本内容（文本 + 图片 + 表情，图片走 OSS）
- 评论点赞/取消（计数走 DB + Redis 缓存，异步最终一致）
- 评论置顶（知文作者）
- 评论举报
- 三级用户审核体系（可信/普通/受限）
- 评论列表按时间/热度排序，游标分页

## 数据模型

### comment 表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | Snowflake 主键 |
| knowpost_id | BIGINT | 所属知文 |
| user_id | BIGINT | 评论作者 |
| content | TEXT | 富文本内容（JSON：text + image URLs + emoji） |
| like_count | INT | 点赞数（异步刷新，展示用兜底） |
| status | VARCHAR(16) | APPROVED / PENDING_REVIEW / HIDDEN_PENDING / REJECTED / DELETED |
| is_pinned | TINYINT | 是否置顶 |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

索引：`idx_knowpost_status (knowpost_id, status, created_at)`

### comment_like 表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | Snowflake |
| comment_id | BIGINT | 评论 ID |
| user_id | BIGINT | 点赞用户 |
| created_at | DATETIME | 点赞时间 |

约束：UNIQUE(comment_id, user_id)

### comment_report 表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | Snowflake |
| comment_id | BIGINT | 被举报评论 |
| reporter_id | BIGINT | 举报人 |
| reason | VARCHAR(255) | 举报原因 |
| status | VARCHAR(16) | PENDING / HANDLED |
| created_at | DATETIME | 举报时间 |

### 用户级别

在 user 表扩展 `comment_tier` 字段，默认 `NORMAL`：
- `TRUSTED`：历史通过率高，无违规记录，免审直发 APPROVED
- `NORMAL`：默认级别，先发后审 PENDING_REVIEW
- `RESTRICTED`：被举报累积达到阈值，先审后发 HIDDEN_PENDING

## 缓存策略

遵循项目 knowpost feed 的 Caffeine → Redis → DB 三层链路。

### Redis ZSet（每个知文两个）

- `cmt:time:{postId}` — score = created_at 时间戳，最新排序
- `cmt:hot:{postId}` — score = 点赞数 + 时间衰减因子，最热排序

TTL 2h，过期后从 DB 回填。

### Caffeine 本地缓存

仅缓存热点知文的前 50 条评论，复用现有 HotKeyDetector 判定热 key。

### 读路径

```
Caffeine（命中直接返回）
  → Redis ZSet（命中返回，回填 Caffeine）
    → DB（查询并回填 Redis + 设 TTL）
```

### 用户点赞状态缓存

Redis Set：`cmt:liked:{postId}:{userId}` 存储该用户在该知文下点赞的评论 ID 集合。
首次访问时从 DB 批量加载，后续点赞/取消直接追加/移除，TTL 30min。

## 计数与点赞

### 评论计数（知文维度）

走 counter 模块 SDS idx=3（预留的 comment 位）。发评论成功 delta +1，删已审核评论 delta -1。审核中/被拒不计入。

### 评论点赞计数（评论维度）

不走 bitmap 分片，改为轻量级方案：

**写路径：**
1. `comment_like` 表 INSERT/DELETE（权威数据源）
2. Redis `cmt:like:cnt:{commentId}` INCR/DECR（展示用，允许短暂不准）

**读路径：**
1. 查 Redis 计数缓存
2. 未命中 → `comment_like` COUNT 回填
3. `comment.like_count` 字段作为冷数据兜底

**最终一致性：**
- 异步定时任务（每 5min）将 Redis 计数刷回 `comment.like_count`
- Redis 丢失 → 回退查 `like_count` 字段（最多落后 5min）
- Redis 全挂 → 直接 COUNT 查 comment_like 表降级

## 审核流程

状态机：
```
PENDING_REVIEW / HIDDEN_PENDING → APPROVED（审核通过）
                                 → REJECTED（审核不通过）
APPROVED → DELETED（作者或知文作者删除）
PENDING_REVIEW / HIDDEN_PENDING → DELETED（作者自删）
```

级别升降（参数可配置）：
- 最近 20 条评论全部一次通过审核 → 升级 TRUSTED
- 被举报且确认违规累计 3 次 → 降级 RESTRICTED
- 级别变更异步事件驱动，不阻塞发评主流程

v1 审核方式：后台管理接口人工审核。

## API 设计

### 评论 CRUD

| 方法 | 路径 | 说明 | 鉴权 |
|------|------|------|------|
| POST | `/v1/knowposts/{postId}/comments` | 发表评论 | 需登录 |
| GET | `/v1/knowposts/{postId}/comments` | 评论列表（分页+排序） | 公开（已发布知文） |
| DELETE | `/v1/comments/{id}` | 删除评论 | 作者或知文作者 |

### 评论互动

| 方法 | 路径 | 说明 | 鉴权 |
|------|------|------|------|
| POST | `/v1/comments/{id}/like` | 点赞 | 需登录 |
| DELETE | `/v1/comments/{id}/like` | 取消点赞 | 需登录 |
| POST | `/v1/comments/{id}/report` | 举报 | 需登录 |
| POST | `/v1/comments/{id}/pin` | 置顶 | 知文作者 |
| DELETE | `/v1/comments/{id}/pin` | 取消置顶 | 知文作者 |

### 列表查询参数

- `sort`：`time`（最新）/ `hot`（最热，默认）
- `cursor`：上一页末条 score（游标分页）
- `limit`：默认 20，最大 50

### 列表项响应结构

```json
{
  "id": 123,
  "userId": 456,
  "userNickname": "张三",
  "userAvatar": "https://...",
  "content": { "blocks": [...] },
  "likeCount": 42,
  "liked": true,
  "isPinned": false,
  "status": "APPROVED",
  "createdAt": "2026-05-15T10:00:00Z"
}
```

## SecurityConfig 变更

新增放行 GET 端点：

```
.requestMatchers(HttpMethod.GET, "/api/v1/knowposts/*/comments").permitAll()
```

## 模块结构

```
com.tongji.comment/
  api/
    CommentController.java
    dto/
      CommentCreateRequest.java
      CommentListResponse.java
      CommentReportRequest.java
  model/
    Comment.java
    CommentLike.java
    CommentReport.java
  mapper/
    CommentMapper.java
  service/
    CommentService.java
    impl/
      CommentServiceImpl.java
  moderation/
    ModerationService.java
```

## 错误码

- COMMENT_NOT_FOUND — 评论不存在
- COMMENT_ACCESS_DENIED — 无权操作该评论
- COMMENT_ALREADY_REPORTED — 已举报过该评论

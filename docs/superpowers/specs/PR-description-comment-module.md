## Summary

为知光社区新增 **comment（评论）模块**，用户可在知文下发表扁平评论，支持富文本内容、点赞、举报、置顶与三级审核体系。

## Architecture

- **存储**：MySQL 3 张新表（`comment`, `comment_like`, `comment_report`）+ `users.comment_tier` 扩展字段
- **缓存**：Redis ZSet 双层排序（`cmt:time:{postId}` 最新 / `cmt:hot:{postId}` 最热），读路径 Redis → DB 回填，TTL 2h
- **计数**：知文维度评论数走 counter 模块 SDS idx=3（Kafka 聚合）；评论点赞数走 Redis INCR + 每 5min 异步刷 DB，无 bitmap 内存开销
- **点赞状态**：DB 权威 + Redis Set 缓存（`cmt:liked:{postId}:{userId}`），TTL 30min
- **审核**：三级用户体系 — TRUSTED 免审 / NORMAL 先发后审 / RESTRICTED 先审后发，级别自动升降

## Changes

| # | Module | Files | Description |
|---|--------|-------|-------------|
| 1 | SQL | `sql/comment_schema.sql` | 3 tables + `users.comment_tier` |
| 2 | model | `comment/model/*.java` (4) | Comment, CommentLike, CommentReport, CommentRow |
| 3 | mapper | `comment/mapper/CommentMapper.java` + `CommentMapper.xml` | 23 MyBatis methods |
| 4 | service | `comment/service/CommentService.java` + `impl/*.java` | 10 business methods |
| 5 | moderation | `comment/moderation/ModerationService.java` | User tier determination + level adjustment |
| 6 | api | `comment/api/CommentController.java` + 3 DTOs | 8 REST endpoints |
| 7 | job | `comment/job/LikeCountSyncJob.java` | `@Scheduled` every 5min flush Redis → DB |
| 8 | counter | `counter/schema/CounterSchema.java` | Register comment metric (IDX_COMMENT=3) |
| 9 | user | `user/mapper/UserMapper.{java,xml}` | `getCommentTier()` / `updateCommentTier()` |
| 10 | auth | `auth/config/SecurityConfig.java` | `GET /api/v1/knowposts/*/comments` → public |
| 11 | common | `common/exception/ErrorCode.java` | 5 new error codes |
| 12 | test | `test/.../CommentMapperTest.java` + `CommentServiceTest.java` | 5 tests |

**Total: 22 files, +1251 / -2 lines**

## API Endpoints

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | `/v1/knowposts/{postId}/comments` | Required | Create comment |
| GET | `/v1/knowposts/{postId}/comments?sort=hot&cursor=&limit=` | Public | List comments (cursor pagination) |
| DELETE | `/v1/comments/{id}` | Required | Delete own comment |
| POST | `/v1/comments/{id}/like` | Required | Like |
| DELETE | `/v1/comments/{id}/like` | Required | Unlike |
| POST | `/v1/comments/{id}/report` | Required | Report |
| POST | `/v1/comments/{id}/pin` | Required (post author) | Pin |
| DELETE | `/v1/comments/{id}/pin` | Required (post author) | Unpin |

## Test Plan

- [x] `mvn clean compile -DskipTests` passes
- [x] `mvn test -Dtest=CommentServiceTest` — 2/2 passes (unit, mocked Redis/DB)
- [x] `mvn test -Dtest=CommentMapperTest` — 3/3 passes (integration, real MySQL)
- [ ] Manual: Create comments on test knowposts, verify listing with sort=time/hot
- [ ] Manual: Verify like/unlike counter sync after 5min scheduled flush
- [ ] Manual: Verify moderation workflow (TRUSTED direct approve / NORMAL pending / RESTRICTED hidden)
- [ ] Deployment: Run `src/main/resources/sql/comment_schema.sql` against target DB before deploy

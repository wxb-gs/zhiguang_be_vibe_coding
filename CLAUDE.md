# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project
- This project is: 知光 (ZhiGuang) — 知识分享社区后端服务，C 端用户
- Current priority: 上线 points 积分模块

## Commands
- Compile: `mvn clean compile -DskipTests`
- Run single test: `mvn test -Dtest=<TestClassName>`
- Full test: `mvn test`
- Dev server: `mvn spring-boot:run`
- Package: `mvn clean package -DskipTests`

App runs on port 8080, context-path `/api`. Full local functionality requires MySQL, Redis, Elasticsearch, Kafka, RocketMQ.

## Architecture
- Backend entry: `com.tongji.ZhiGuangApplication`
- Feature modules under `com.tongji`: `auth`, `user`, `profile`, `knowpost`, `counter`, `relation`, `search`, `llm`, `storage`, `points`, `cache`
- Infrastructure modules: `common`, `config`
- Mapper XML: `src/main/resources/mapper/`
- Tests: `src/test/java/com/tongji/`
- Do not bypass:
  - All DB access through MyBatis Mapper interfaces; Service 层禁止拼 SQL.
  - Counter writes only through `counter` module (bitmap + SDS + Kafka delta); 禁止直接 UPDATE 计数字段.
  - Cross-store writes use Outbox pattern (参考 `relation` module); 禁止同步双写 MySQL + Redis/ES.
  - User identity only via `JwtService.extractUserId()`; 禁止从请求参数读取 userId.
  - Exceptions only via `BusinessException` + `ErrorCode`; 由 `GlobalExceptionHandler` 统一处理.

## Coding Rules
- API paths: `/api/v1/` prefix, write as `/v1/...` in code.
- Method-level auth uses `@PreAuthorize`; 禁止 Service 内手写身份判断.
- Use Lombok for boilerplate; 禁止手写 getter/setter/全参构造.
- `map-underscore-to-camel-case` is on globally; 禁止在 Mapper XML 中用 `as` 别名做字段转换.
- `common` 包仅承载跨模块基础设施, 不接纳业务代码.
- Kafka 用于计数聚合/Canal 转发/ES 同步; RocketMQ 用于带本地事务的场景 (当前仅积分充值). 两者不得互换.
- Controller 仅做参数校验与 Service 调用; 业务逻辑在 Service 层.
- Same logic appearing 3+ times before extracting shared methods; no premature abstraction.
- Bug fixes must identify root cause; 禁止用 try-catch 吞异常或加默认值掩盖错误.

## Protected Files
- `application.yml`: `spring.profiles.active`, `server.port`, `server.servlet.context-path`
- `SecurityConfig.securityFilterChain()`: 公共端点白名单; 新增放行项须在 PR 中申报
- `SnowflakeIdGenerator`: ID generation algorithm (历史数据兼容)
- `@ConfigurationProperties` class field names

## Done Means
- `mvn clean compile -DskipTests` passes.
- Changed module's tests pass (or failure explained with root cause).
- Mapper/SQL changes tested against local MySQL.
- No unrelated files modified.
- New public endpoints listed in SecurityConfig if applicable.

## Project Gotchas
- 生成的方法接口要和依赖的版本保持一致 (e.g., Elasticsearch client 9.2.1, MyBatis 3.0.3, Spring AI 1.0.3). 使用 API 前先对照 pom.xml 中的实际版本.
- SDS counter reads that are empty or malformed trigger a rebuild path; rebuild must go through `CounterRebuildConsumer` (Redisson lock + rate limiter + backoff), 禁止绕过.
- `CanalKafkaBridge` is a `SmartLifecycle` bean; debugging `relation`/`search` sync requires Canal and Kafka running.
- Access token 15min, refresh token 7d; both stored in Redis whitelist; logout must clear both.
- Feed read path: Caffeine → Redis page cache → Redis fragment cache → DB; new read endpoints must evaluate reuse of `KnowPostFeedService` before adding new cache layers.

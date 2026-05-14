# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Test Commands

```bash
# Build
mvn clean compile -DskipTests

# Run tests
mvn test

# Run a single test class
mvn test -Dtest=JwtServiceTest

# Run the app (local profile by default)
mvn spring-boot:run

# Package as JAR
mvn clean package -DskipTests
```

The application runs on port 8080 with context path `/api`. Requires MySQL, Redis, Elasticsearch, Kafka, and RocketMQ to be available locally for full functionality.

## Architecture Overview

**Stack:** Java 21 + Spring Boot 3.2.4 + MyBatis + MySQL + Redis + Elasticsearch + Kafka + RocketMQ + Canal + Caffeine

The codebase is organized as a **package-by-feature** monolith under `com.tongji`:

### Core Modules

- **`auth`** — JWT dual-token authentication (RS256 signed). Access tokens (15min) + refresh tokens (7d) stored in Redis whitelist. Supports email verification code flow. `AuthService` handles register/login/refresh/logout. `JwtService` issues/validates tokens and extracts user ID from JWT claims.
- **`user`** — User domain entity and `UserMapper`. Thin; most user-facing logic lives in `auth`, `profile`, or `relation`.
- **`profile`** — User profile read/update. Also contains `CorsConfig` for global CORS settings.
- **`knowpost`** — Knowledge posts (知文). `KnowPostService` handles CRUD with a progressive publish flow (draft → content confirm → publish). `KnowPostFeedService` provides Feed with a **3-level cache**: Caffeine (L1) → Redis page cache (L2) → Redis fragment cache (L3: IDs list + per-item JSON + hasMore flag). Uses **single-flight locking** (in-memory `synchronized` on a `ConcurrentHashMap` key) to prevent cache stampede on DB fallback. `SnowflakeIdGenerator` generates distributed unique IDs.

### Counters (Like/Favorite)

- **`counter`** — Redis-based counting using **sharded bitmaps** (per-user bit in fixed-size chunks) for idempotent toggle + **SDS (Self-Describing Structure)** — a fixed-length binary blob (fields × 4 bytes, big-endian int32) stored as a Redis string — for read-optimized counts. Writes produce delta events to Kafka (`CounterEventProducer`); `CounterAggregationConsumer` applies deltas to the SDS via Redis HINCRBY in aggregation buckets. `CounterRebuildConsumer` provides disaster replay from Kafka. Missing or corrupted SDS triggers a **rebuild from bitmaps** (with Redisson distributed lock + rate limiter + exponential backoff to prevent storms).

### Follow/Unfollow (Relation)

- **`relation`** — Uses the **Outbox pattern**: `RelationService` inserts the relation row + an outbox row in a single transaction. `CanalKafkaBridge` (a `SmartLifecycle` bean) tails MySQL binlog via Alibaba Canal, extracts the outbox `payload`, and publishes to Kafka topic `canal-outbox`. `CanalOutboxConsumer` consumes these events and `RelationEventProcessor` updates Redis follower lists asynchronously.

### Search

- **`search`** — Elasticsearch-based content search with `completion` suggester for prefix autocomplete. `SearchIndexInitializer` creates/updates the index on startup. `CanalOutboxConsumerSearch` listens to the same Canal→Kafka outbox events to keep the ES index in sync. Uses `search_after` for deep pagination and `function_score` to blend BM25 relevance with business weights (likes etc.).

### AI / LLM

- **`llm`** — Two features: (1) `KnowPostDescriptionService` calls DeepSeek to generate post summaries; (2) RAG Q&A via `RagIndexService` (chunks post content into Elasticsearch vector store) and `RagQueryService` (vector retrieval → prompt construction → SSE streaming response from DeepSeek).

### Points System

- **`points`** — Points account, billing rules, recharge plans, and transactions. `@ConsumePoints` annotation triggers AOP-based deduction via `PointsBillingInterceptor`: deduct before method execution, refund on exception. Recharge flow uses **RocketMQ**: `PointsRechargeProducer` sends order to RocketMQ, `PointsRechargeConsumer` processes it with local transaction listener for eventual consistency.

### Infrastructure

- **`cache`** — `HotKeyDetector` tracks access frequency in sliding windows and assigns hotness levels (low/medium/high). The Feed service uses this to dynamically extend Redis TTL for hot pages, reducing DB fallback on popular content.
- **`common`** — `BusinessException` + `ErrorCode` enum + `GlobalExceptionHandler` (@RestControllerAdvice, returns `{code, message}`). `OutboxMessageUtil` for JSON payload serialization.

## Key Conventions

- **API paths** are under `/api/v1/` prefix (mapped by `server.servlet.context-path=/api`).
- **Security**: public endpoints are enumerated in `SecurityConfig.securityFilterChain()`. The JWT user ID is extracted via `JwtService.extractUserId()`. Use `@PreAuthorize` for method-level authorization.
- **MyBatis**: Mapper interfaces under `*.mapper` packages, XML under `src/main/resources/mapper/`. `map-underscore-to-camel-case` is enabled globally.
- **Config files**: main config in `application.yml` with `spring.profiles.active: local`. Auth, cache, canal, ES all have dedicated `@ConfigurationProperties` classes.
- **Tests**: located in `src/test/java/com/tongji/`. Use JUnit 5 + Mockito with `mockito-junit-jupiter`. Spring Security test support is available.
- **Lombok** is used project-wide (provided scope).

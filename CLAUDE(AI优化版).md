# CLAUDE.md

本文件定义 Claude Code 在本仓库工作时的强约束规则。
项目背景与架构介绍见 `README.md`，本文件不重复。

---

## 1. 决策规则

### 1.1 修改优先级
- 优先修改现有模块，禁止新建包或类绕过既有代码路径。
- 新功能按 feature 包归位：`auth` / `knowpost` / `counter` / `relation` / `search` / `llm` / `points`。`common` 包仅承载跨模块通用基础设施，不接纳业务代码。
- 同一段逻辑出现三次以上才允许抽公共方法，一次性代码不提前抽象。
- 修复 bug 必须先定位根因，禁止通过 try-catch 吞异常、加默认值或新增兜底分支掩盖错误。

### 1.2 缓存与一致性
- Feed 类读路径走 `Caffeine → Redis 页缓存 → Redis 片段缓存 → DB`，新增读接口前必须评估能否复用 `KnowPostFeedService`，禁止私自引入新缓存层。
- 计数读写仅通过 `counter` 模块的 bitmap + SDS + Kafka delta 链路，禁止对计数字段执行直接 `UPDATE`。
- 跨表或跨存储的写入使用 Outbox 模式，参考 `relation` 模块，禁止同步双写 MySQL 与 Redis/ES。

### 1.3 异步与消息
- Kafka 用于计数聚合、Canal binlog 转发、ES 索引同步。
- RocketMQ 用于带本地事务的业务场景，当前仅积分充值在用。
- 两者用途不得互换。

---

## 2. 操作禁令

### 2.1 分层
- Controller 仅做参数校验与 Service 调用，业务逻辑必须落在 Service 层。
- Service 不直接拼 SQL，所有 DB 访问通过 MyBatis Mapper。
- Mapper XML 统一放在 `src/main/resources/mapper/`。

### 2.2 受保护文件
- `application.yml` 中的 `spring.profiles.active`、`server.port`、`server.servlet.context-path`。
- `SecurityConfig.securityFilterChain()` 的公共端点白名单，新增放行项必须在 PR 中显式申报。
- `SnowflakeIdGenerator` 的 ID 生成算法，涉及历史数据兼容。
- 所有 `@ConfigurationProperties` 类的字段名。

### 2.3 编码约束
- API 路径统一 `/api/v1/` 前缀，代码中写作 `/v1/...`。
- 用户身份仅通过 `JwtService.extractUserId()` 获取，禁止从请求参数读取 userId。
- 方法级鉴权使用 `@PreAuthorize`，禁止在 Service 内手写身份判断。
- 异常仅抛出 `BusinessException` 并携带 `ErrorCode`，由 `GlobalExceptionHandler` 统一处理。
- 使用 Lombok 生成样板代码，禁止手写 getter/setter/全参构造。

---

## 3. 完成标准

改动合并前必须满足对应项：

| 改动类型 | 验证动作 |
|---------|---------|
| 任意 Java 代码 | `mvn clean compile -DskipTests` 通过 |
| 修改既有模块 | 运行该模块对应测试类，失败时先给出原因再修改 |
| 新增 Service 公开方法 | 配套单元测试，使用 JUnit 5 + Mockito |
| 涉及 Mapper 或 SQL | 本地连接 MySQL 执行相关测试，不得仅依赖编译通过 |
| 涉及缓存、MQ、ES | 在 PR 描述中说明失败回滚路径与幂等性保证 |
| 修改 `SecurityConfig` | 列出新增或变更的放行端点清单 |

---

## 4. 已知坑

- SDS 计数读到空或长度异常时会触发 rebuild，rebuild 必须经由 `CounterRebuildConsumer` 的 Redisson 锁、限流与退避流程，禁止绕过。
- `CanalKafkaBridge` 是 `SmartLifecycle` bean，调试 `relation` 与 `search` 同步链路前需先确认 Canal 与 Kafka 在运行。
- 全局开启了 `map-underscore-to-camel-case`，DB 字段下划线、Java 字段驼峰，禁止在 XML 中使用 `as` 别名做转换。
- Access token 15 分钟、refresh token 7 天，双 token 均存于 Redis 白名单。登出必须同时清理白名单。

---

## 5. 常用命令

```bash
mvn clean compile -DskipTests
mvn test
mvn test -Dtest=JwtServiceTest
mvn spring-boot:run
mvn clean package -DskipTests
```

服务监听 `8080`，context-path `/api`，本地完整功能依赖 MySQL / Redis / Elasticsearch / Kafka / RocketMQ。

---

## 6. 分层与引用

本文件为项目层规则。其他层级遵循以下职责划分：

- 全局层位于 `~/.claude/CLAUDE.md`，承载个人偏好、回复风格、commit 规范。
- 目录层位于子模块根目录，承载模块内部细节。建议优先建立：
  - `src/main/java/com/tongji/counter/CLAUDE.md`：bitmap 与 SDS 字段布局。
  - `src/main/java/com/tongji/llm/CLAUDE.md`：RAG chunk 策略与 prompt 模板。
- 手动引用原则：高频、稳定、关键内容直接写入本文件；模块详细设计、第三方 API 文档、复杂工作流按需以 `@` 引入或封装为 skill，禁止默认引入全部文档。
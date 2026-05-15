# 知光平台 - 知识获取与分享社区

后端 & 前端开发，前端采用 AI 辅助开发，后端积分商场模块由 Vibe Coding 实现。
- **项目概述**：知识社区 APP，支持发布知识、点赞/收藏、关注取关、首页 Feed 展示、对象存储直传、AI 生成摘要、RAG 智能问答、积分计费与充值等。项目各模块进行了充分详细的设计以满足高并发和高可用需求。
- **技术栈**：Java 21 + Spring Boot 3.2.4 + Spring Security + Spring AI + MyBatis + MySQL + Redis/Redisson + Kafka + RocketMQ + Caffeine + Canal + Elasticsearch + 阿里云 OSS

---

## 项目模块

### 认证系统
基于 Spring Security 的 JWT 双令牌认证系统，采用 RS256 签名 + Redis 刷新令牌白名单。实现 15 分钟访问令牌 + 7 天刷新令牌的安全会话管理，支持即时令牌撤销，兼顾高安全与高性能。

### 计数系统
以 Redis 作为底层存储，采用定制化 Redis SDS 二进制紧凑计数与分片位图结构。使用 Lua 脚本进行原子更新，Kafka 异步聚合写入。包含采样一致性校验、基于位图的按需重建，以及 Kafka 灾难回放兜底。

### 发布系统
渐进式发布流程：草稿 → 内容确认 → 发布。图片、视频、Markdown 文档存入 OSS 对象存储，采用后端预签名 + 前端直传形式上传。接入 DeepSeek AI 一键生成文章摘要。

### 用户关系系统
关注/取关采用一主多从 + 事件驱动模型。粉丝表、计数系统、列表缓存作为关注表的伪从。关注事件发生时在同一事务中插入关注表和 Outbox 表，使用 Canal 订阅 Outbox binlog，变更事件发布到 Kafka 异步更新其他数据源。

### 点赞系统
异步写 + Kafka 写聚合应对高并发写场景。使用分片位图结构高效实现幂等和判重。读取遇到异常或缺失时基于位图做按需重建保证最终一致，Kafka 做灾难回放兜底。

### Feed 流
三级缓存架构：本地 Caffeine + Redis 页面缓存 + Redis 片段缓存。自定义 hotkey 探测机制，基于热点检测按层级延长缓存时长，叠加随机抖动抗雪崩。单飞锁（single-flight）避免同一页并发回源风暴。

### 搜索系统
基于 Elasticsearch 构建内容搜索与联想建议。支持关键词检索、标签过滤，使用 `search_after` 游标分页保证深分页稳定性。`function_score` 融合 BM25 相关性与点赞等业务权重优化排序。ES completion suggester 实现低延迟前缀联想。

### AI 问答系统
RAG 知识问答系统，实现用户调用接口 → 索引检查 → 向量检索 → Prompt 构造 → 大模型流式生成的全流程。通过合理分块、幂等删除保持单一版本、预索引减少首次提问等待时间。

### 评论系统 🆕
用户可在知文下发表扁平评论，支持富文本内容（文本 + 图片 + 表情，图片走 OSS）。Redis ZSet 双层排序缓存（最新/最热）配合游标分页。三级用户审核体系（TRUSTED 免审直发 / NORMAL 先发后审 / RESTRICTED 先审后发），级别自动升降。点赞计数采用 DB 权威 + Redis INCR 缓存 + 每 5 分钟异步刷 DB 的最终一致方案，用户点赞状态通过 Redis Set 缓存。知文维度评论数集成 counter 模块 SDS 聚合。

### 积分商场系统 🆕
完整的积分经济体系，由 **Vibe Coding 100% 实现**（详见下方说明）。包含以下子模块：

- **积分账户**：用户积分余额管理，乐观锁（version 字段）保证并发安全
- **计费规则引擎**：`@ConsumePoints` 注解 + Spring AOP 切面，方法执行前自动扣减积分，异常时自动退回。支持每日限额控制，Redisson 分布式锁保证并发安全
- **积分流水**：完整记录 SPEND / REFUND / RECHARGE 三类流水，支持按业务类型、业务 ID 追溯
- **充值套餐**：多档充值套餐（base_points + bonus_points），支持排序和上下架
- **充值流程**：下单 → 模拟支付网关 → RocketMQ 事务消息 → 消费者充值到账。采用本地消息表模式保证最终一致性，RocketMQ 事务消息 + Broker 回查机制防止消息丢失
- **幂等设计**：充值消费端 Redisson 分布式锁 + 订单状态机（PAYING → PAID → COMPLETED），防止重复到账

---

## Vibe Coding 实践

本项目的积分商场模块完全由 **Vibe Coding** 方式实现——使用自然语言描述需求，由 Claude Code 自主完成代码生成、调试与验证。

### 使用的 Claude Code 能力

| 能力 | 说明 |
|------|------|
| **CLAUDE.md** | 项目级工作协议，定义架构边界、编码规则、禁止项与完成标准。Claude Code 每次执行前自动加载，确保生成代码与项目既有规范一致 |
| **`/sessions` skill** | 查阅历史会话，在新会话中快速恢复上下文，跨会话保持对项目状态的理解 |
| **`/splash` command** | 起始页命令，进入会话时展示项目关键信息与当前状态，帮助 Claude Code 快速定位当前任务 |

### Vibe Coding 工作流

1. 编写 `CLAUDE.md` 工作协议，明确项目架构、分层规则、禁止项与依赖版本约束
2. 使用 `/sessions` 查看历史会话，理解项目演进脉络
3. 通过自然语言描述需求，由 Claude Code 生成完整模块代码（Model → Mapper → XML → Service → Controller → AOP → MQ，以及建表 SQL）
4. Claude Code 自动运行 `mvn clean compile -DskipTests` 验证编译通过
5. 人工 review 生成代码，确认业务逻辑与边界处理正确后提交

整个积分商场模块（30+ Java 文件、5 个 Mapper XML、1 个完整 SQL 建表脚本）均由上述流程生成，未手写一行样板代码。

---

## 项目前端页面展示

<div style="display: flex; gap: 10px;">
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2c32d74.png" width="800" />
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2ead009.png" width="800" />
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2b93e32.png" width="800" />
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2b89818.png" width="800" />
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2bd181e.png" width="800" />
  <img src="https://free.picui.cn/free/2026/03/29/69c8db2c30a4b.png" width="800" />
</div>

## 项目文档

<div style="display: flex; gap: 10px;">
  <img src="http://zhiguangapp.oss-cn-beijing.aliyuncs.com/posts/262804640385601536/images/20251226/11a8438f.png" width="250" />
  <img src="http://zhiguangapp.oss-cn-beijing.aliyuncs.com/posts/262804640385601536/images/20251226/4035ca79.png" width="250" />
  <img src="http://zhiguangapp.oss-cn-beijing.aliyuncs.com/posts/262804640385601536/images/20251226/40b80f25.png" width="250" />
</div>

![文档1](http://zhiguangapp.oss-cn-beijing.aliyuncs.com/posts/262804640385601536/images/20251226/43eb8fe1.png)
![文档2](http://zhiguangapp.oss-cn-beijing.aliyuncs.com/posts/262804640385601536/images/20251226/42b24575.png)

# Agent 工具步骤快照与只读结果复用：不重写工具循环的中断优化

## 问题与背景

wechat-ilink-bot 的多轮任务已经具备 SkillSession 状态外化（参数、缺失字段、上一步问题落库），中断后可以"继续"而不是重放历史。但审计发现一个缺口：**走 `agentChatClient` 工具循环的长任务，中间产物没有落库**。一次工具循环由 Spring AI 官方驱动，中断后整轮重跑，已经完成的步骤（天气查询、营养计算、库存查询等）会重复真实执行。

这个缺口特殊在约束上：项目明确禁止"手动解析 tool_calls"和"自行拼接 role=tool 消息"，因此不能自己重写工具循环。可行的路径是在工具调用这一层做观察与复用，而不是动循环本身。

## 目标与边界

本轮完成的是：**每次工具调用自动保存步骤快照（脱敏参数、结果、耗时、状态、缓存信息）；重试时对同用户、同工具、同参数指纹且仍有效的只读结果自动复用；写工具只记录、不缓存，继续依赖现有业务幂等**。它为未来的 TaskRun/TaskStepRun 断点续传提供步骤快照基础。

明确不做：完整模型推理状态恢复、运行中任务即时取消、管理页面、供应商真实 Token Usage 采集。本轮只提供 `estimated` 参数/结果 Token 估算，不与供应商 Usage 混用。

## 已核验的项目现状

实施前审计确认的事实（dev3.0）：

- 实际注册到 `agentChatClient` 的 **17 个 Tool 类、28 个 `@Tool` 方法**，全部为 `@Component`、非 final（可被 CGLIB 代理）；
- Agent 请求为同步阻塞（`ExecutorService.submit` + `future.get`），工具循环在单一执行线程内运行，ThreadLocal 在该线程内有效；
- `AgentLoopGuard` 原本只有轮次/工具数统计，没有任务级标识；
- 最新迁移为 V45（未发布）；`aspectjweaver` 依赖已加入 pom；
- 项目 `ObjectMapper` 为默认配置，返回类型恢复需按方法泛型类型构造 JavaType。

## 实现方案

### 1. 任务标识：taskId 与 attemptId 分离

新增 `AgentExecutionContext`（taskId、attemptId、parentAttemptId、userId、conversationId、traceId、retryReason、startedAt）与 `AgentExecutionContextHolder`（ThreadLocal）。`AgentChatService` 在每次带工具的对话开始时创建上下文，并在执行工具循环的线程内 `try/finally` 设置与清理；普通新请求生成新 taskId/attemptId，同一逻辑任务的重试由显式入口复用 taskId 并递增 attemptId。业务代码不直接访问 ThreadLocal；没有上下文时工具照常执行，只是不缓存、不归组。

### 2. 步骤快照：agent_step_snapshot（V45）

表包含：task_id、attempt_id、parent_attempt_id、step_index、user_id、conversation_id、trace_id、tool_name、tool_version、method_signature、argument_fingerprint、redacted_arguments、estimated_argument_tokens、status（PENDING/RUNNING/SUCCEEDED/FAILED/CACHE_HIT/CANCELLED/EXPIRED）、result_json、result_type/signature、result_fingerprint、result_size_bytes、estimated_result_tokens、cache_eligible、cache_hit、source_snapshot_id、expires_at、started_at、completed_at、duration_ms、error_code、redacted_error_message、created_at/updated_at/version。索引覆盖 (task_id, attempt_id, step_index)、(user_id, tool_name, argument_fingerprint, status)、(expires_at)、(trace_id)、(source_snapshot_id)、(created_at)。

落库前脱敏：API Key、Cookie、Authorization、Token、密码、完整认证对象、他人业务数据一律不写；错误信息也脱敏后记录。快照写入失败不阻断工具执行。

### 3. 参数规范化、脱敏与指纹

- `ToolArgumentCanonicalizer`：过滤 `ToolContext`，Map 固定排序，统一 JSON 序列化；
- `ToolArgumentRedactor`：正则脱敏敏感键值与 URL 凭据；
- `ToolFingerprintService`：HMAC-SHA256(userId + toolName + toolVersion + canonicalArguments + dataVersion)，密钥来自 `agent-step-cache.hmac-key`（测试用测试密钥）。禁止 `args.toString()`、`Object.hashCode()`、仅按 toolName 做键。

### 4. 只读缓存策略与 TTL

`ToolCachePolicyRegistry` 按 toolName 维护可缓存性与 TTL，配置可覆盖（`agent-step-cache.tool-ttls`、`cache-policy-overrides`）。初始白名单：天气查询、健康档案查询、库存查询、运动汇总、笔记指标（READ，60–180s）、营养/运动消耗确定性计算（DETERMINISTIC_CALCULATION，24h）。写工具、日期时间、提醒增改、档案/库存修改、实际饮食/运动写入、草稿增改、审核、发布一律 `cacheEligible=false`，只记录不缓存。

`ToolCacheInvalidationService` 在写工具成功后主动失效关联读缓存（库存更新→库存查询、档案更新→档案查询、运动记录→运动汇总）；其余域由短 TTL 兜底。

### 5. AOP 切面与自动复用

`AgentToolSnapshotAspect` 用 `@Around("@annotation(Tool)")` 拦截所有 `@Tool` 方法：

1. 读执行上下文，判定只读白名单，计算参数指纹；
2. 命中严格条件（同 userId/toolName/toolVersion/指纹/SUCCEEDED/未过期/cacheEligible）→ 按 `Method#getGenericReturnType` + ObjectMapper JavaType 反序列化（支持 record/List/Optional/Map）→ 写 CACHE_HIT 快照（记录 source_snapshot_id）→ 直接返回，不执行真实调用；
3. 未命中/过期/版本不符/反序列化失败 → 真实调用，成功写 SUCCEEDED（可缓存），失败写 FAILED（禁缓存）并原样抛出；
4. 快照/缓存任何异常都降级为真实调用，不改变业务返回。

`ToolAopCoverageContractTests` 枚举全部注册工具，静态验证每个 `@Tool` 方法 public 且非 final（可代理），并断言 pointcut 覆盖注解；`AgentToolSnapshotAspectTests` 用 AspectJ 代理真实执行验证：只读命中跳过底层、写工具永不缓存、失败记录、无上下文仍正常执行。

### 6. 并发与故障降级

只读命中前做有限等待（同键 PENDING/RUNNING 轮询，默认 2s 上限），避免同一并发请求同时真实执行；跨用户永不共享（缓存键必含 userId）；等待超时后允许重复一次只读调用，不返回错误用户/参数的结果。缓存与快照系统故障不影响业务成功率。

### 7. 工具级可观测

`AgentStepAnalyticsService` 提供快照聚合：每轮 Tool 调用数、真实执行数、缓存命中数与命中率、每工具 p50/p95 耗时、失败率、estimated 参数/结果 Token、重试跳过的真实调用数与估算节省耗时。`estimated` 字段明确标注，不与供应商真实 Usage 混用。

## 测试与验证

新增 6 个测试（切面 4 + 覆盖契约 2），覆盖：只读缓存命中且底层不重复执行、写工具命中数为 0、失败记录并传播、无上下文正常执行、17 个工具类全部可代理且 `@Tool` 方法非 final、pointcut 注解匹配。

实际执行结果：

- `mvnw test`：**275 个测试，0 失败**（含 2 个既有 skip），BUILD SUCCESS；
- `mvnw clean package`：BUILD SUCCESS，产物 `target/wechat-ilink-bot-0.0.1-SNAPSHOT.jar`。

原有 269 个测试全部继续通过，说明 AOP 代理加入后 Spring AI 工具注册、`ToolRegistrationContractTests`、第一阶段 Skill/确认/幂等链路与 `skill-runtime.enabled=false` 旧链路均未受影响。

## 适用边界与未解决问题

- 这是**工具步骤快照与只读结果复用**，不是完整断点续传：快照不保存模型推理中间状态，不能声称"可从任意推理步骤原地恢复"；
- 写工具重试仍依赖业务幂等（如草稿 unique_key），本功能不提供额外保证；
- 主动失效只覆盖库存/档案/运动汇总三个已知高频变更域，其余只读缓存靠短 TTL 兜底，陈旧窗口如实存在；
- 日期时间等动态结果不缓存；大结果（超 `max-inline-result-bytes`）只记录摘要与指纹，不内联存储；
- 无 ExecutionContext（如直接调用工具 Bean 的测试路径）时工具照常执行但不缓存、不归组；
- 缓存命中时通过"底层真实执行次数 + 缓存命中数"验证，不宣称模型调用次数下降——模型是否重复请求工具由模型决定，本功能只保证同一逻辑结果不再重复真实执行。

## 总结

本轮把"Agent 工具循环中断后重跑"拆解为可增量解决的问题：工具步骤快照落库 + 只读结果自动复用 + 写工具靠业务幂等 + 工具级可观测。方案在"不手动解析 tool_calls"约束下成立，关键取舍是：观察与复用放在工具调用层而不是循环层；缓存只对语义上无副作用的只读工具开放；一切缓存/快照故障都降级为真实调用。后续可在此基础上实现 TaskRun/TaskStepRun 断点续传（步骤规划、步骤间上下文传递、从第 N 步续跑）。

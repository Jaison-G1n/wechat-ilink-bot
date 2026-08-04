# A 同学：Agent 核心循环与稳定性完善任务

## 一、任务目标

在现有 Spring AI 工具 Agent 基础上，完善 Agent 请求的循环控制、超时处理、异常降级和运行日志，使单 Agent + 工具调用模式达到可测试、可观测、可上线验收的状态。

本任务不负责重新设计多 Agent 架构，也不修改业务工具的具体功能。重点是保证 Agent 在调用多个工具时不会无限循环、长时间阻塞、重复执行或破坏会话历史。

## 二、当前已有能力

当前项目已经具备以下基础：

- `agentChatClient`：带有全部 Spring AI 工具。
- `plainChatClient`：无工具的普通聊天客户端。
- `ToolCallingAdvisor`：由 Spring AI 自动执行工具调用循环。
- `AgentLoopGuard`：限制工具循环轮数，并记录工具调用信息。
- `AgentChatService`：区分普通聊天和工具 Agent，并提供超时控制。
- `FastTextRouteClassifier`：将普通聊天、工具请求和语义兜底分流。
- 配置项：Agent 模型、普通聊天模型、最大工具轮次和 Agent 超时时间。

重点代码位置：

```text
src/main/java/com/example/ilinkbot/config/SpringAiChatConfig.java
src/main/java/com/example/ilinkbot/service/chat/AgentChatService.java
src/main/java/com/example/ilinkbot/service/chat/AgentLoopGuard.java
src/main/java/com/example/ilinkbot/config/LargeLanguageModelProperties.java
src/main/resources/application.yml
```

## 三、负责范围

### 1. 工具循环上限

检查并完善 `AgentLoopGuard`：

- 每次 Agent 请求开始时创建独立循环状态。
- 记录当前循环轮次、工具调用总数和工具名称。
- 达到 `llm.max-tool-iterations` 后禁止继续执行工具。
- 不同用户请求之间不能共享循环计数。
- 请求正常完成、异常退出和超时后都必须清理 `ThreadLocal` 状态。
- 循环达到上限时返回明确的降级结果，不能把内部异常直接暴露给用户。

默认配置：

```text
LLM_MAX_TOOL_ITERATIONS=8
```

### 2. Agent 超时控制

检查并完善 `AgentChatService.callAgentWithBoundaries()`：

- 单次 Agent 请求最多运行 `llm.agent-timeout` 配置的时长。
- 超时后取消后台任务，并释放线程资源。
- 超时不能继续修改用户会话历史。
- 超时回复应明确说明任务未完成，建议用户缩小范围或重新尝试。
- 处理线程被中断时恢复中断标志。
- 避免线程池无限提交任务，必要时增加队列长度和拒绝策略配置。

默认配置：

```text
LLM_AGENT_TIMEOUT=45s
```

### 3. 工具异常降级

完善 Agent 异常处理：

- 单个工具失败时，Agent 请求不能导致应用进程退出。
- 模型调用超时、网络异常、工具参数错误和空响应分别记录不同的错误类型。
- 对用户返回安全、简洁的中文提示。
- 日志中不能输出 API Key、Token、Cookie、完整用户 ID 或工具敏感参数。
- 保留异常类型和请求阶段信息，方便定位问题。

建议区分以下错误：

```text
AGENT_TIMEOUT
AGENT_TOOL_LIMIT_REACHED
AGENT_MODEL_ERROR
AGENT_TOOL_ERROR
AGENT_EMPTY_RESPONSE
AGENT_EXECUTOR_REJECTED
```

### 4. 普通聊天与 Agent 隔离

确认以下边界始终成立：

- `chatPlain()` 只能使用 `plainChatClient`。
- 普通聊天不能注册或调用任何工具。
- `chat()` 才能进入 `agentChatClient` 和工具循环。
- 普通聊天不应创建 Agent 循环状态。
- 两个客户端的模型配置互不覆盖。

### 5. 用户上下文隔离

检查工具上下文传递：

- Agent 工具调用必须使用当前请求的 `userId`。
- 不允许从上一个请求复用用户上下文。
- 用户上下文缺失时，涉及健康档案、库存、提醒和运动记录的工具应安全失败。
- 日志使用脱敏后的用户标识。
- 并发用户请求之间不能共享 `ThreadLocal`、工具参数或历史消息。

### 6. 会话历史一致性

检查 Agent 成功、失败和超时后的历史写入策略：

- 用户消息只写入一次。
- Agent 最终有效回复才写入助手消息。
- 工具中间过程不直接污染用户可见历史，除非当前设计明确要求保留。
- Agent 超时或失败不能写入伪造的成功回复。
- 历史读取失败时，应降级为无历史请求，而不是阻塞整个聊天。

### 7. 运行日志与指标

每次 Agent 请求至少记录：

```text
routePath
model
userHash
inputLength
historyMessageCount
toolLoopIterations
toolCallCount
toolNames
totalElapsedMs
failureCode
limitReached
```

要求：

- 正常请求、超时请求、工具失败请求都能区分。
- 不记录完整聊天内容和敏感凭证。
- 日志字段名称保持稳定，便于后续接入监控系统。
- 如项目已有 Micrometer，可增加 Agent 请求数、失败数、超时数和耗时指标。

## 四、测试要求

### 1. `AgentLoopGuard` 单元测试

至少覆盖：

- 工具调用轮次从 1 开始计数。
- 达到最大轮次后返回禁止继续执行。
- 未达到上限时允许继续执行。
- 一轮中包含多个工具时，工具调用总数正确累加。
- 没有工具调用的响应不会增加轮次。
- `end()` 后清理当前请求状态。
- 不同线程之间状态互不影响。

### 2. `AgentChatService` 单元测试

至少覆盖：

- 普通聊天调用 `plainChatClient`，不调用 Agent 客户端。
- 工具请求调用 `agentChatClient`。
- 空消息返回结构化降级文本。
- API Key 缺失时不发起模型请求。
- Agent 超时后返回超时提示。
- Agent 工具循环达到上限后返回未完成提示。
- 模型异常后返回安全错误提示。
- 工具上下文包含当前用户 ID。
- Agent 失败后不会写入错误的助手历史。

### 3. Spring 上下文测试

验证：

- `plainChatClient` 和 `agentChatClient` 同时注册。
- `plainChatClient` 为 `@Primary`。
- Agent 客户端注册了预期工具。
- 普通客户端没有工具。
- `AgentLoopGuard` 和 Agent 线程池正确注册。
- 配置项能够从环境变量覆盖默认值。

### 4. 多工具模拟测试

使用 Mock ChatModel 或可控测试模型模拟以下流程：

```text
用户请求
→ 第一次模型响应：调用工具 A
→ 工具 A 返回
→ 第二次模型响应：调用工具 B
→ 工具 B 返回
→ 第三次模型响应：返回最终答案
```

至少验证：

- 多轮工具调用能够正常结束。
- 工具调用顺序正确。
- 工具失败后不会无限重试。
- 达到轮次上限时停止继续调用。
- 超时后不会继续产生后台工具调用。

## 五、与 B 同学的代码边界

A 同学负责：

```text
src/main/java/com/example/ilinkbot/service/chat/**
src/main/java/com/example/ilinkbot/config/SpringAiChatConfig.java
src/main/java/com/example/ilinkbot/config/LargeLanguageModelProperties.java
src/main/resources/application.yml 中的 Agent 配置
src/test/java/com/example/ilinkbot/service/chat/**
```

B 同学负责：

```text
src/main/java/com/example/ilinkbot/router/**
src/main/java/com/example/ilinkbot/tools/**
src/test/java/com/example/ilinkbot/router/**
src/test/java/com/example/ilinkbot/tools/**
Agent 多工具业务验收测试和测试文档
```

A 同学不要修改：

- 具体健康工具的业务逻辑。
- 提醒、库存、菜谱和运动服务的数据库实现。
- `TextMessageRouter` 的路由规则。
- 浏览器插件和发布流程。

如必须修改公共配置，应先在协作群说明，避免与 B 同学产生冲突。

## 六、提交要求

建议拆成两个提交：

```text
feat(agent): harden tool loop and timeout handling
test(agent): cover loop limits, timeout and failure fallback
```

提交前执行：

```powershell
.\mvnw.cmd -Dtest=AgentLoopGuardTests test
.\mvnw.cmd -Dtest=*Chat*Tests test
.\mvnw.cmd test
git diff --check
```

提交说明中必须写明：

- 修改了哪些 Agent 核心文件。
- 最大工具轮次和超时配置是什么。
- 是否改变了普通聊天路由。
- 是否新增或修改了日志字段。
- 测试执行结果。

## 七、最终验收标准

以下条件全部满足，A 同学任务才算完成：

- 普通聊天只调用普通模型，不进入工具循环。
- 工具请求可以完成至少两轮连续工具调用。
- Agent 最大循环轮次生效，默认不超过 8 轮。
- Agent 超时控制生效，默认不超过 45 秒。
- 工具异常、模型异常和空响应都有明确降级结果。
- 超时和异常后线程、`ThreadLocal` 和会话状态均能释放。
- 用户上下文不会跨请求串联。
- 日志能够区分普通聊天、工具 Agent、超时和循环上限。
- 全量测试通过，且没有引入业务工具行为变化。
- B 同学可以直接基于该提交进行路由和真实业务验收。

## 八、任务边界说明

本任务完成后，项目具备的是“受控单 Agent + 工具调用循环”，不代表已经完成规划 Agent、执行 Agent、审核 Agent 等真正的多 Agent 编排。

如果产品最终要求多 Agent，需要另立任务设计 Agent 角色、状态传递、任务编排、失败补偿和跨 Agent 权限边界，不在本任务内扩展。

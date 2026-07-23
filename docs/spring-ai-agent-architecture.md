# Spring AI Agent 架构

## 目标

普通文本聊天统一使用 Spring AI 2.0.0。Spring AI 负责工具 Schema 生成、工具选择、参数反序列化、方法执行和结果回传；项目代码只负责微信路由、可信上下文、领域规则和外部系统访问。

语音回复、图片理解、音频理解、文生图和媒体持久化保持现有实现，不在本次普通 Agent 重构范围内。

## 项目结构

```text
com.example.ilinkbot
|-- router
|   `-- TextMessageRouter.java          # 文本能力路由
|-- service
|   |-- chat
|   |   |-- AgentChatService.java       # 会话历史 + ToolContext + ChatClient
|   |   |-- ChatService.java            # 语音文本模型使用的窄接口
|   |   `-- LargeLanguageModelService.java # 语音文本等现有 HTTP 调用
|   |-- weather
|   |   `-- WeatherService.java         # 天气领域规则
|   `-- pantry
|       `-- PantryService.java          # 库存领域规则与并发控制
|-- tool
|   |-- WeatherTool.java                # Spring AI @Tool 适配器
|   `-- PantryTool.java                 # Spring AI @Tool 适配器
|-- client
|   `-- weather/QWeatherClient.java     # 和风天气 HTTP 访问
|-- model
|   |-- weather/{WeatherRequest,WeatherResult}.java
|   `-- pantry/{PantryRequest,PantryResult}.java
`-- config
    |-- SpringAiChatConfig.java         # ChatClient 和默认工具注册
    `-- LargeLanguageModelProperties.java
```

## 模块关系

```mermaid
flowchart LR
    WX[微信用户] --> SDK[iLink SDK]
    SDK --> BOT[WechatBotService]
    BOT --> ROUTER[TextMessageRouter]
    ROUTER --> AGENT[AgentChatService]
    AGENT --> HISTORY[(chat_message)]
    AGENT --> CLIENT[Spring AI ChatClient]
    CLIENT --> MODEL[百炼 OpenAI 兼容模型]
    CLIENT --> WEATHER[@Tool WeatherTool]
    CLIENT --> PANTRY[@Tool PantryTool]
    WEATHER --> WS[WeatherService]
    WS --> QW[QWeatherClient]
    QW --> API[和风天气 API]
    PANTRY --> PS[PantryService]
    PS --> MEMORY[(按 userId 隔离的内存库存)]
```

## 普通消息与工具调用时序

```mermaid
sequenceDiagram
    participant U as 微信用户
    participant R as TextMessageRouter
    participant A as AgentChatService
    participant C as Spring AI ChatClient
    participant M as 大模型
    participant T as @Tool

    U->>R: 自然语言消息
    R->>A: chat(userId, text, messageId)
    A->>A: 加载最近20条文本历史
    A->>C: messages + ToolContext(userId)
    C->>M: 消息 + Spring AI生成的Tool Schema
    alt 不需要工具
        M-->>C: 最终文本
    else 需要工具
        M-->>C: tool call
        C->>T: 反序列化参数并调用@Tool方法
        T-->>C: WeatherResult / PantryResult
        C->>M: 工具结果
        M-->>C: 最终文本
    end
    C-->>A: content
    A-->>R: 回复文本
    R-->>U: 微信回复
```

## 实现规则

1. Tool 类只公开 Spring AI `@Tool` 方法，直接返回领域结果对象。
2. 不手写 `definitions()`、`supports()`、`execute(String json)` 或工具名 `switch`。
3. `userId`、租户标识等可信信息通过 `ToolContext` 传递，不允许模型填写。
4. Tool 不直接发送微信消息，不直接调用聊天模型，也不互相注入。
5. Service 保留参数校验、并发控制和业务错误码，不能只依赖模型生成的参数。
6. 查询工具可以自动调用；创建提醒、下单、删除重要数据等写操作必须先获得用户确认。
7. 普通 Agent 使用 Spring AI；语音文本模型暂时保留独立调用，两个入口不可互相替代。

## 新工具接入

队友新增工具时只需要提交 Tool、Service、DTO 和测试。例如：

```java
@Component
@RequiredArgsConstructor
public class RecipeTool {

    private final RecipeService recipeService;

    @Tool(name = "recommend_recipes", description = "根据人数、忌口和现有食材推荐菜谱")
    public RecipeResult recommendRecipes(RecipeRequest request, ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        return recipeService.recommend(userId, request);
    }
}
```

合并时只在 `SpringAiChatConfig` 的 `defaultTools(...)` 中注册真实 Tool Bean。不要创建第二个聊天编排类，不要预注册尚未合并的工具名。

测试通过 `MethodToolCallbackProvider` 获取真实 `ToolCallback`，验证 Spring AI 自动生成的名称、描述和输入 Schema，并使用带 `userId` 的 `ToolContext` 调用回调。全量验证命令：

```powershell
.\mvnw.cmd clean test
```

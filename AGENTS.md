# AGENTS.md — wechat-ilink-bot

## Stack

- Java 21, Spring Boot 4.1.0, Maven (w/ `mvnw.cmd`)
- Spring AI 2.0.0 (OpenAI-compatible DashScope/百炼)
- SQLite + Flyway, iLink WeChat SDK, Lombok, AssertJ
- Tools: Apache POI, PDFBox, OpenPDF, FastJSON

## Key commands

```powershell
.\mvnw.cmd clean test          # full verification (no external calls in tests)
.\mvnw.cmd clean test -Dtest=HealthPlanningServiceTests#completesCombinedPlanWithoutWritingActualRecordsOrPantry
```

No separate lint/typecheck step — `test` is the sole gating command.

## Project structure

```
com.example.ilinkbot
├── IlinkBotApplication.java     # @SpringBootApplication entry point
├── bot/WechatBotService.java    # iLink SDK bridge
├── config/                      # 24 config classes (SpringAiChatConfig, *Properties, ...)
├── router/TextMessageRouter.java# Primary text routing (intent → handler)
├── tools/                       # 13 @Tool beans
│   ├── WeatherTool.java, DateTool.java
│   └── health/                  # 11 tools (ReminderTool, PantryTool, RecipeTool, ...)
├── intent/                      # Intent detectors (semantic text, voice, audio, image)
├── handler/                     # Message handlers (voice reply, image gen, file gen, ...)
├── service/                     # 20 sub-packages (chat, recipe, health, weather, ...)
├── model/                       # 16 sub-packages (DTOs/records)
├── client/                      # External API clients (QWeather, Tianapi)
├── db/                          # Persistence services
├── scheduler/                   # Reminder push scheduler
├── storage/                     # Media storage
└── exception/, interaction/
```

## Architecture

### Message routing priority (`TextMessageRouter.route`)
1. Voice switch command
2. Follow-up context reply
3. Pending voice question
4. Voice reply intent
5. Audio pending analysis
6. File generation command
7. Image generation command
8. Health planning context
9. Dinner/recipe context
10. Single-tool request (pantry update, daily intake, nutrition calc, etc.)
11. Query/view profile
12. Explicit dinner planning
13. Combined health planning (diet + workout + planning keywords)
14. `FastTextRouteClassifier` → PLAIN_CHAT / TOOL_AGENT / SEMANTIC_FALLBACK
15. Semantic fallback → handler or plain chat

### Agent chat flow
`TextMessageRouter` → `AgentChatService` → Spring AI `ChatClient` (agentChatClient) → model + @Tool methods

### Two `ChatClient` beans
- `plainChatClient` (@Primary) — no tools, uses `plain-system-prompt`, model from `llm.plain-model`
- `agentChatClient` — 13 tools registered, uses `system-prompt`, model from `llm.model`

## Tool conventions (enforced by `ToolRegistrationContractTests`)

- **Only `@Tool` annotation** — no hand-written `definitions()`, `supports()`, or `execute(String)`
- **No `userId` in tool input schemas** — passed via `ToolContext`
- **Tools don't** call chat models, send WeChat messages, or inject other tools
- **Central registration only** in `SpringAiChatConfig.agentChatClient(...)` parameter list
- **Query tools auto-run; write tools** (create_reminder, update_pantry, record_activity) need user confirmation first
- All results use `success`/`errorCode`/`errorMessage` structure
- Voice/text model uses separate HTTP-based `LargeLanguageModelService` — not interchangeable with agent

## Testing patterns

- **Temporary SQLite DB** — `@DynamicPropertySource` overrides `spring.datasource.url` to a temp file
- **No real external calls** — mock services, fixed results (no model, weather, nutrition, WeChat)
- **Context smoke test** — `ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans` verifies boot
- **Tool contract tests** — `ToolRegistrationContractTests` validates names, descriptions, no userId fields, full central registration
- **DB migration tests** — `HealthDatabaseMigrationTests` runs Flyway from empty DB and from V8 copy
- **Tool delegation tests** — `HealthToolDelegationTests` uses `MethodToolCallbackProvider` for real `ToolCallback` invocation with `ToolContext`
- **Key test groups**: `HealthPlanningServiceTests`, `EnergyInServiceTests`, `NutritionServiceTests`, `EnergyOutServiceTests`, `WorkoutPlanServiceTests`, `PantryServiceTests`, `HealthIntentRoutingTests`

## DB & Flyway

- 15 migrations (V1–V15) in `src/main/resources/db/migration/`
- SQLite with Hikari `connection-init-sql: PRAGMA foreign_keys=ON`
- Unique constraints, foreign keys with CASCADE on user delete

## Config loading

- `application.yml` imports `optional:file:.env[.properties]`
- 100+ env vars (see `.env.example`) — API keys for DashScope, QWeather, Tianapi, local paths for ffmpeg/ffprobe/fonts

## Important gotchas

- When adding a new tool: create @Tool class + Service + DTOs + tests, then add parameter to `SpringAiChatConfig.agentChatClient(...)`. Do not create a second chat orchestration class or pre-register tools.
- Tool classes live in `com.example.ilinkbot.tools` (top-level tools) and `com.example.ilinkbot.tools.health` (health tools). The import in `SpringAiChatConfig` uses `com.example.ilinkbot.tool.*` (without 's') which is a known mismatch — add the file in `tools/` and update the import accordingly.
- Run `.\mvnw.cmd clean test` before opening a PR. Tests use temp databases and no network.
- Health formula details, unit rules, and migration history are documented in `docs/health-tools-integration.md`.
- Spring AI agent architecture is documented in `docs/spring-ai-agent-architecture.md`.





1. 严格遵循项目现有Spring分层架构：Controller→Service→Repository→Model，禁止跨层调用
2. 不修改项目公共文件：application.yml、pom、SpringAiChatConfig、Router、现有健康相关Service
3. 所有新增配置使用@ConfigurationProperties，不直接修改全局yml
4. 代码必须幂等：新增生成逻辑携带唯一业务标识，重复调用不重复入库
5. 营养、热量、训练强度必须增加代码校验逻辑，不能依赖大模型输出
6. 数据库使用Flyway迁移脚本，不手动建表；Repository使用Spring Data JPA
7. 所有对外接口返回统一ResultDTO，状态码复用项目现有枚举
8. 必须生成配套单元测试，覆盖正常流程、参数异常、重复生成、校验失败场景
9. 禁止模型直接控制发布流程，仅输出结构化JSON内容，Java做模板组装
10. 不调用成员C、D模块代码，仅提供标准接口供外部调用

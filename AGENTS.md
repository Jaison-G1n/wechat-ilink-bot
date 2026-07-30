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
├── IlinkBotApplication.java     # @SpringBootApplication + @ConfigurationPropertiesScan
├── bot/WechatBotService.java    # iLink SDK bridge
├── config/                      # 24 config classes
├── router/TextMessageRouter.java# Primary text routing (intent → handler)
├── tools/                       # 13 tool classes, 19 @Tool methods
│   ├── WeatherTool.java, DateTool.java
│   └── health/                  # 11 tool classes
├── intent/                      # Intent detectors (semantic text, voice, audio, image)
├── handler/                     # Message handlers (voice, image, file)
├── service/                     # chat, recipe, health, weather, content, publish,
│                                # workflow, analytics, exercise, pantry, nutrition,
│                                # grocery, grocery, reminder, voice, user, login
├── controller/                  # REST: ContentController, BloggerWorkflowController,
│                                # PublishSessionController, AnalyticsController
├── model/                       # DTOs/records
├── client/                      # External API clients (QWeather, Tianapi, vision, audio, TTS, image gen)
├── db/                          # Persistence services, JPA repositories (incl. db/analytics/)
├── scheduler/                   # ReminderPushScheduler
├── storage/                     # LocalMediaStorageService
└── exception/, interaction/
```

## Architecture

### Message routing priority (`TextMessageRouter.route`)
1. Voice switch command
2. Follow-up context reply
3. Pending voice question (2 min TTL, cancellable)
4. Voice reply intent (read last reply, read text, answer current)
5. Audio pending analysis
6. File generation command
7. Image generation command
8. Health planning context (multi-turn field collection)
9. Dinner/recipe context
10. Single-tool request (pantry update, daily intake, nutrition calc, etc.)
11. Query/view profile
12. Explicit dinner planning
13. Combined health planning (diet + workout + planning keywords)
14. `FastTextRouteClassifier` → PLAIN_CHAT / TOOL_AGENT / SEMANTIC_FALLBACK
15. Semantic fallback → SemanticTextIntentDetector or plain chat

### Agent chat flow
`TextMessageRouter` → `AgentChatService` → Spring AI `ChatClient` (agentChatClient) → model + @Tool methods

### Two `ChatClient` beans
- `plainChatClient` (@Primary) — no tools, `plain-system-prompt` ("Answer ordinary chat, explanations, and writing requests in concise Chinese. Do not claim to have called tools, fetched live data, generated files, or completed external actions."), model from `llm.plain-model`
- `agentChatClient` — 13 tool classes registered, `system-prompt` ("你是一位温柔、成熟、耐心的知心大姐姐。"), model from `llm.model`
- `AgentLoopGuard` (`ToolExecutionEligibilityChecker`) limits tool iterations to `llm.max-tool-iterations` (default 8)

## Tool conventions (enforced by `ToolRegistrationContractTests`)

- **Only `@Tool` annotation** — no hand-written `definitions()`, `supports()`, or `execute(String)`
- **No `userId` in tool input schemas** — passed via `ToolContext`; resolved from trusted iLink identity by `BotUserResolver`
- **Tools don't** call chat models, send WeChat messages, or inject other tools
- **Central registration only** in `SpringAiChatConfig.agentChatClient(...)` parameter list
- **Query tools auto-run; write tools** (create_reminder, update_pantry, record_activity) need user confirmation first (checked by `AgentLoopGuard`)
- All results use `success`/`errorCode`/`errorMessage` structure; Nutrition additionally returns `calculationComplete`/`knownCaloriesSubtotal`/`NUTRITION_UNAVAILABLE`
- Voice/text model uses separate HTTP-based `LargeLanguageModelService` — not interchangeable with agent
- 13 tool classes, 19 @Tool methods total (ReminderTool: 3, PantryTool: 2, HealthProfileTool: 2, EnergyOutTool: 2, GroceryTool: 2; others: 1 each)

## Testing patterns

- **Temporary SQLite DB** — `@DynamicPropertySource` overrides `spring.datasource.url` to a temp file
- **No real external calls** — mock services, fixed results (no model, weather, nutrition, WeChat)
- **Context smoke test** — `ApplicationContextSmokeTests` verifies all key beans
- **Tool contract tests** — `ToolRegistrationContractTests` validates names (≥15 unique), descriptions, no userId fields, full central registration
- **DB migration tests** — `HealthDatabaseMigrationTests` runs Flyway from empty DB and from V8 copy; also `AnalyticsMigrationTests`
- **Tool delegation tests** — `HealthToolDelegationTests` uses `MethodToolCallbackProvider` for real `ToolCallback` invocation with `ToolContext`
- **Key test groups**: `HealthPlanningServiceTests`, `EnergyInServiceTests`, `NutritionServiceTests`, `EnergyOutServiceTests`, `WorkoutPlanServiceTests`, `PantryServiceTests`, `GroceryServiceLocalFirstTests`, `RecipeServiceLocalCatalogTests`, `HealthIntentRoutingTests`, `AnalyticsServiceTests`, `BloggerPublishingWorkflowServiceTests`, `WeeklyPlanningServiceTests`, `DailyContentServiceTests`, `PublishDraftServiceTests`, `ContentValidationServiceTests`

## DB & Flyway

- 25 migrations (V1–V25) in `src/main/resources/db/migration/`
  - V1–V15: core schema (users, health profile, pantry, recipes, exercises, reminders)
  - V16–V18: content/blogger module (weekly_plan, daily_content_plan, publish_draft, publish_media, publish_session)
  - V19–V25: analytics/social/content strategy (social_metrics, content_strategy, comment_analysis, publish_session enforcement, analytics review)
- SQLite with Hikari `connection-init-sql: PRAGMA foreign_keys=ON`
- Unique constraints + FK with CASCADE on user delete; tested via `PRAGMA foreign_key_check`

## Config loading

- `application.yml` imports `optional:file:.env[.properties]`
- ~80 env vars (see `.env.example`) — API keys for DashScope, QWeather, Tianapi, local paths for ffmpeg/ffprobe/fonts, TTS model/voice, video settings

## Important gotchas

- When adding a new tool: create `@Tool` class + Service + DTOs + tests, then add parameter to `SpringAiChatConfig.agentChatClient(...)`. Do not create a second chat orchestration class or pre-register tools.
- Tool classes live in `com.example.ilinkbot.tools` or `com.example.ilinkbot.tools.health`. The import in `SpringAiChatConfig` uses individual imports (not wildcard) — add explicit imports for new tools.
- Run `.\mvnw.cmd clean test` before opening a PR. Tests use temp databases and no network.
- Default model in `.env.example` is `qwen3.6-plus`; `plainChatClient` defaults to `qwen3.5-flash-2026-02-23`; `agentChatClient` defaults to `qwen3.7-plus` in code.
- Health formula details, unit rules, and migration history are documented in `docs/health-tools-integration.md`.
- Spring AI agent architecture is documented in `docs/spring-ai-agent-architecture.md`.
- Content/blogger module design contract is in `content_contract.md` (services: `WeeklyPlanningService`, `DailyContentService`, `PublishDraftService`, `ContentValidationService`; controllers: `ContentController`, `BloggerWorkflowController`, `PublishSessionController`).

## Required coding conventions (new features)

1. **Strict layering**: Controller → Service → Repository → Model; no cross-layer calls.
2. **Don't modify shared files**: `application.yml`, `pom.xml`, `SpringAiChatConfig`, `TextMessageRouter`, existing health services.
3. **New config**: Use `@ConfigurationProperties` classes; do not modify global yml.
4. **Idempotency**: All generation logic carries a unique business key (`unique_key` in schema); duplicate calls don't duplicate rows.
5. **Code-level validation**: Nutrition, calories, workout intensity must be validated in Java code — do not rely on model output.
6. **DB changes**: Flyway migration scripts only; no manual DDL. Repositories use Spring Data JPA.
7. **API responses**: Unified `ResultDTO` with existing error code enums.
8. **Tests required**: Unit tests covering normal flow, invalid params, duplicate generation, validation failures.
9. **Model → structured JSON only**: Model outputs structured JSON; Java handles template assembly. Model never controls publishing directly.
10. **Module isolation**: Only expose standard interfaces for external consumers; don't call other module code.

# 健康 Tool 联合集成

## 1. 审计结论

集成前存在以下问题：中央 `ChatClient` 漏注册 EnergyIn、Recipe、Grocery、Nutrition；Pantry 使用进程内 Map；RecipeChatService 直接调用 RecipeTool；运动候选生成即落库；活动记录默认体重或默认时长；健康 DTO 暴露内部 ID；营养未知项直接中止且无法返回已知小计；菜谱和运动模型客户端没有清晰的隔离边界；RequirementTool 与 ToolExecutionRecorder 无有效消费者。

修复后，Tool 只接收参数、解析可信用户上下文、调用领域 Service 并返回结构化结果。`HealthPlanningService` 只调用 Service，不调用 Tool。`RequirementTool`、`RecipeRequirementSaveService`、`ToolExecutionRecorder` 已在全局引用审计后删除。

## 2. Tool 清单

| Tool 类 | 方法名 | 领域 Service | 说明 |
|---|---|---|---|
| WeatherTool | `get_weather` | QWeatherService | 真实天气 |
| DateTool | `resolve_date` | DateService | 日期计算 |
| ReminderTool | `create_reminder` / `cancel_reminder` / `list_reminders` | ReminderService | 提醒 |
| HealthProfileTool | `get_user_health_profile` / `update_user_health_profile` | UserHealthProfileService | 部分健康档案 |
| EnergyInTool | `calculate_daily_energy_intake` | EnergyInService | 成人摄入参考 |
| PantryTool | `get_pantry_items` / `update_pantry_item` | PantryService | SQLite 库存 |
| RecipeTool | `generate_recipe_plan` | RecipeService | 计划菜单，不扣库存 |
| GroceryTool | `generate_shopping_list` / `estimate_grocery_cost` | GroceryService | 采购清单与估价 |
| NutritionTool | `calculate_meal_nutrition` | NutritionService | 营养估算 |
| EnergyOutTool | `calculate_daily_energy_out` / `estimate_exercise_energy` | EnergyOutService | 固定 MET 估算 |
| WorkoutPlanTool | `generate_workout_plan` | WorkoutPlanService | 计划运动，默认不保存 |
| ActivityRecordTool | `record_activity` | ActivityRecordService | 明确完成后才记录 |
| ExerciseSummaryTool | `get_exercise_summary` | ExerciseSummaryService | 计划/实际汇总 |

唯一中央注册位置是 `SpringAiChatConfig.agentChatClient`。RecipeService、RecipeRequirementService、ExerciseAiService 使用由 `ChatModel` 单独构建的无 Tool `ChatClient`。

## 3. 统一合同

食材使用 `name + quantity + unit`。固体内部单位为 `g`，液体为 `ml`；只支持 `kg <-> g`、`L <-> ml`。计数单位原样保留，计数与重量/体积不得互换。Pantry 单位冲突返回 `UNIT_MISMATCH`，未知单位返回 `INSUFFICIENT_DATA`。

健康目标为 `FAT_LOSS`、`MUSCLE_GAIN`、`MAINTENANCE`。旧 `WEIGHT_GAIN` 只在读取时映射并返回 warning；主动更新后写入 `MUSCLE_GAIN`。运动强度为 `LOW`、`MODERATE`、`HIGH`。

所有 Tool 结果使用 `success/errorCode/errorMessage`。Nutrition 额外返回：

- 完整：`calculationComplete=true`，`totalCalories` 有值。
- 部分未知：`knownCaloriesSubtotal` 有值，`totalCalories=null`，整餐宏量营养为 null。
- 全部未知：`NUTRITION_UNAVAILABLE`。

内部 `bot_user.id` 由 `BotUserResolver` 从可信 iLink 用户标识解析，不进入 Tool Schema、Result、提示词或普通日志。

## 4. 固定公式

EnergyIn 仅对 `age >= 18` 使用 Mifflin-St Jeor：男 `10W + 6.25H - 5A + 5`，女 `10W + 6.25H - 5A - 161`。活动系数固定为 `1.20/1.375/1.55/1.725/1.90`。减脂为 `min(500, maintenance*20%)`，增肌为 `min(300, maintenance*15%)`，结果不得低于 BMR，kcal 按 HALF_UP 取整。未成年人返回 `UNSUPPORTED_AGE_GROUP`。

EnergyOut 使用 `kcal = MET * 3.5 * weightKg / 200 * minutes`，单项和总量保留 1 位小数。MET 表固定在 `EnergyOutService`，计划接受范围为代码估算值的正负 15%。模型输出的热量不作为事实。

参考：[Mifflin-St Jeor](https://pubmed.ncbi.nlm.nih.gov/2305711/)、[2024 Adult Compendium](https://pacompendium.com/adult-compendium/)、[ACE MET 换算](https://www.acefitness.org/resources/pros/expert-articles/6434/5-things-to-know-about-metabolic-equivalents/)。

## 5. 数据库迁移

- V9 换表重建 `user_health_profile`，字段允许部分为空，新增 `dietary_restrictions`，保留主键、用户唯一约束、CHECK 和外键。
- V10 新增 `pantry_inventory`，唯一键为 `(user_id, normalized_name)`，用户删除时级联。
- V11 换表保留运动计划、计划项和实际记录，新增 `PLANNED` 状态、`MODERATE` 强度及 sets/repetitions。
- V12 新增 `recipe_template` 和 `recipe_template_ingredient`，预置 13 道家常菜、49 条每人食材用量，并通过外键维护模板完整性。

测试使用 Xerial SQLite 3.53，从空库迁移到 V12，也从 V8 数据副本升级；核对记录数、索引、唯一键、外键和 `PRAGMA foreign_key_check`。应用连接由 Hikari `connection-init-sql: PRAGMA foreign_keys=ON` 启用外键。

## 6. 组件图

```mermaid
flowchart LR
  Router --> Parser[HealthPlanningRequestParser]
  Router --> Agent[Spring AI Agent]
  Parser --> Planner[HealthPlanningService]
  Agent --> Tools[@Tool]
  Tools --> Services[领域 Service]
  Planner --> Services
  Services --> DB[(SQLite)]
  Services --> Models[隔离无 Tool 模型]
```

## 7. 饮食流程

```mermaid
flowchart TD
  P[读取健康档案] --> E[EnergyInService]
  E --> I[计算晚餐参考区间]
  I --> S[PantryService 快照]
  S --> R[RecipeService 生成候选]
  R --> N[NutritionService 校验]
  N --> C{完整且在目标范围?}
  C -- 是 --> O[返回计划菜单]
  C -- 否且未达2次 --> R
  C -- 重复或达上限 --> B[返回最佳完整候选和原因]
```

## 8. 运动流程

```mermaid
flowchart TD
  P[读取健康档案] --> E[EnergyOutService 参考范围]
  E --> H{第一人称当前风险症状?}
  H -- 是 --> X[停止生成并提示专业帮助]
  H -- 否 --> W[WorkoutPlanService 内存候选]
  W --> R[EnergyOutService 重算]
  R --> C{时长/强度/正负15%合格?}
  C -- 是 --> O[返回计划]
  C -- 否且未达2次 --> W
  C -- 重复或达上限 --> B[返回当前最佳和冲突]
```

## 9. 联合时序

```mermaid
sequenceDiagram
  participant U as 用户
  participant R as TextMessageRouter
  participant P as HealthPlanningService
  participant D as 饮食 Services
  participant W as 运动 Services
  U->>R: 晚餐和运动联合规划
  R->>R: Parser 检查 missingFields/warnings
  R->>P: plan(ilinkUserId, request)
  P->>W: 估算并生成运动候选
  W-->>P: 代码重算后的计划消耗
  P->>D: 库存快照、菜单、营养校验
  D-->>P: 菜单与结构化营养
  P-->>R: HealthPlanningResult
  R-->>U: 参考饮食和运动方案
```

## 10. 路由与执行边界

显式媒体命令处理后，业务优先级为：待确认上下文、明确实际记录、HEALTH_PLANNING、DINNER_PLANNING、普通 Agent、普通聊天。只有同时出现饮食、运动和规划动作才保守进入联合规划。

明确晚餐规划先走本地快速路由，不进入普通 Agent。`RecipeService` 按人数、荤素数量、忌辣和库存对 V12 菜谱评分并缩放食材；数据库未命中或预算/营养校验要求调整时才调用隔离的菜单模型。GroceryService 会过滤家庭常备调味品，常见食材优先使用本地价格表。

`plannedMeal != actualMeal`，`plannedWorkout != actualWorkout`。生成菜单不扣 Pantry、不写实际饮食；生成运动候选不写库。仅用户明确要求保存计划时写一条 `PLANNED` 计划；仅明确要求“记录”已完成运动时写 ActivityRecord。MealRecord 第一阶段未实现。

## 11. 验收矩阵

| ID | 场景 | 前置条件 | 预期 | 对应测试 |
|---|---|---|---|---|
| HP-001 | Tool 名称唯一 | 扫描全部 @Tool | 无重复 | ToolRegistrationContractTests.toolNamesAreUniqueAndDescriptionsArePresent |
| HP-002 | Spring 容器启动 | 临时 SQLite、禁用 iLink 启动 | Context 成功 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-003 | 预期 Tool 扫描 | 13 个 Tool 类 | 均为 Component | ToolRegistrationContractTests.toolNamesAreUniqueAndDescriptionsArePresent |
| HP-004 | 中央注册完整 | SpringAiChatConfig | 13 类均注册一次 | ToolRegistrationContractTests.centralAgentRegistersEveryExpectedToolExactlyOnce |
| HP-005 | Schema 无 userId | Tool 方法参数 | 无内部 ID 字段 | ToolRegistrationContractTests.toolInputContractsDoNotContainInternalUserIdFields |
| HP-006 | description 清晰 | @Tool 元数据 | 非空且名称不冲突 | ToolRegistrationContractTests.toolNamesAreUniqueAndDescriptionsArePresent |
| HP-007 | 查询健康档案 | 可信 ToolContext | 结构化成功 | HealthToolDelegationTests.profileAndPantryToolsUseTrustedResolvedIdentity |
| HP-008 | 摄入计算 | 成人完整资料 | 固定公式结果 | EnergyInServiceTests.calculatesAdultFatLossPlanWithMifflinStJeor |
| HP-009 | Pantry 查询 | 用户已解析 | 用户隔离结果 | HealthToolDelegationTests.profileAndPantryToolsUseTrustedResolvedIdentity |
| HP-010 | 菜谱推荐 | 人数明确 | RecipeService 结果 | HealthToolDelegationTests.recipeAndWorkoutToolsDelegateWithoutCrossCallingTools |
| HP-011 | 营养估算 | g/kg 食材 | 完整总量 | NutritionServiceTests.calculatesCompleteTotalsWithGramAndKilogramUnits |
| HP-012 | 运动消耗 | 70kg 跑步30分钟 | 305.0 kcal | EnergyOutServiceTests.appliesFixedMetFormulaAndHalfUpRounding |
| HP-013 | 运动计划 | 明确约束 | 内存候选 | WorkoutPlanServiceTests.candidateIsInMemoryAndExplicitSaveCreatesOnlyPlannedData |
| HP-014 | 实际运动记录 | 明确实际行为 | Activity Service 被调用 | HealthToolDelegationTests.activityAndSummaryToolsReturnStructuredResults |
| HP-015 | 参数错误 | 缺字段/错单位 | 结构化 errorCode | NutritionServiceTests.neverConvertsVolumeToWeight |
| HP-016 | 获取档案 | 联合规划 | 返回 profile 摘要 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-017 | 计划摄入 | 完整成年档案 | 返回 EnergyIn | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-018 | 查询库存 | 联合规划 | 只读快照 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-019 | 生成菜单 | 联合规划 | 结构化菜单 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-020 | 营养校验 | 菜单克数明确 | NutritionResult | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-021 | 热量合格 | 完整且范围内 | 直接结束 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-022 | 热量/营养不合格 | 部分未知 | 请求调整 | HealthPlanningServiceTests.incompleteNutritionNeverQualifiesAndStopsOnDuplicateMenu |
| HP-023 | 菜单最多调整2次 | 持续不合格 | 最多3个候选 | HealthPlanningServiceTests.incompleteNutritionNeverQualifiesAndStopsOnDuplicateMenu |
| HP-024 | 菜单重复停止 | 相同指纹 | 立即停止 | HealthPlanningServiceTests.incompleteNutritionNeverQualifiesAndStopsOnDuplicateMenu |
| HP-025 | 规划不扣库存 | 联合规划 | Pantry update 零调用 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-026 | 运动读取目标 | 完整档案 | FAT_LOSS | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-027 | 计划消耗 | 40分钟 | 固定范围 | EnergyOutServiceTests.requiresExplicitAvailableMinutes |
| HP-028 | 生成运动计划 | 明确时间 | WorkoutPlan | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-029 | 重算运动消耗 | 模型候选 | 忽略模型热量 | WorkoutPlanServiceTests.candidateIsInMemoryAndExplicitSaveCreatesOnlyPlannedData |
| HP-030 | 时间超限调整 | 候选超时 | 返回反馈并限制循环 | HealthPlanningServiceTests.workoutLoopAdjustsDurationIntensityAndStopsAfterTwoAdjustments |
| HP-031 | 强度超限调整 | 候选超强度 | 返回反馈并限制循环 | HealthPlanningServiceTests.workoutLoopAdjustsDurationIntensityAndStopsAfterTwoAdjustments |
| HP-032 | 运动最多调整2次 | 持续冲突 | 最多3个候选 | HealthPlanningServiceTests.workoutLoopAdjustsDurationIntensityAndStopsAfterTwoAdjustments |
| HP-033 | 不自动写 Activity | 仅生成计划 | record 零调用 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-034 | 完整联合成功 | 固定减脂场景 | success=true | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-035 | 档案摘要 | 固定场景 | 无内部 ID | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-036 | 计划摄入输出 | 固定场景 | EnergyIn 非空 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-037 | 晚餐菜单输出 | 固定场景 | mealPlan 非空 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-038 | 菜单营养输出 | 固定场景 | nutrition 非空 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-039 | 运动计划输出 | 固定场景 | workoutPlan 非空 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-040 | 预计运动消耗 | 固定场景 | 代码估算 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-041 | 调整说明 | 不合格候选 | adjustments/warnings | HealthPlanningServiceTests.incompleteNutritionNeverQualifiesAndStopsOnDuplicateMenu |
| HP-042 | 结果结构完整 | 联合成功 | 各领域结果齐全 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-043 | 不写实际饮食 | 规划阶段 | MealRecord 不存在 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-044 | 不写实际运动 | 规划阶段 | record 零调用 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-045 | 不扣库存 | 规划阶段 | update 零调用 | HealthPlanningServiceTests.completesCombinedPlanWithoutWritingActualRecordsOrPantry |
| HP-046 | 联合规划路由 | 饮食+运动+规划 | HEALTH_PLANNING | HealthIntentRoutingTests.routesOnlyExplicitCombinedPlanToHealthPlanning |
| HP-047 | 库存单问 | 鸡蛋还有几个 | 不进 HEALTH | HealthIntentRoutingTests.doesNotClassifySingleToolQuestionsAsHealthPlanning |
| HP-048 | 消耗单问 | 跑步30分钟 | 不进 HEALTH | HealthIntentRoutingTests.doesNotClassifySingleToolQuestionsAsHealthPlanning |
| HP-049 | 明确记录路由 | 记录跑了25分钟 | ACTIVITY_RECORD | HealthIntentRoutingTests.routesExplicitActualRecordBeforePlanning |
| HP-050 | 普通聊天 | 你好 | CHAT | HealthIntentRoutingTests.doesNotClassifySingleToolQuestionsAsHealthPlanning |
| HP-051 | Weather 装配回归 | Context 启动 | WeatherTool Bean 存在 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-052 | Dinner 装配回归 | Context 启动 | RecipeChatService Bean 存在 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-053 | 图片装配回归 | Context 启动 | ImageMessageHandler Bean 存在 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-054 | 语音装配回归 | Context 启动 | VoiceReplyService Bean 存在 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-055 | 视频装配回归 | Context 启动 | SubtitleVideoService Bean 存在 | ApplicationContextSmokeTests.startsContainerWithAgentAndHealthBeans |
| HP-056 | 原测试回归 | 禁止外网 | Maven 全量通过 | `mvnw.cmd -q test` |

## 12. 测试与人工验证

自动测试：`./mvnw.cmd -q test`。测试使用临时 SQLite、Mock Service 和固定结果，不调用真实模型、微信、天气、营养 API 或提醒。

人工验证建议：使用测试微信账号补齐健康档案，发送“我今晚有40分钟，冰箱里有鸡蛋、鸡胸肉和西兰花，正在减脂，帮我安排吃什么和练什么”；确认候选不会扣库存或新增实际活动。再分别验证“保存运动计划”和“记录我刚刚高强度跑了25分钟”。图片、语音、视频和真实天气只做人工端到端验证。

当前未实现：MealRecordTool 和实际饮食记录；疾病诊断与康复方案；照片推断身体数据。健康、营养和运动输出均为参考估算。

## 一、目标功能模块

### 1. 每周规划模块

每周日自动读取：

- 用户健康档案；
- 冰箱库存及保质期；
- 上周饮食和训练执行情况；
- 上周内容发布表现；
- 评论中的用户需求和反馈。

输出：

- 一周饮食计划；
- 一周训练计划；
- 每日内容主题；
- 每日建议发布时间；
- 每日所需食材和缺失采购项；
- 本周内容策略说明。

建议新增：

```text
WeeklyPlanningService
WeeklyPlanRepository
WeeklyPlanScheduler
```

### 2. 每日内容生成模块

根据当天计划生成：

- 小红书标题；
- 小红书正文；
- 推荐话题标签；
- 封面文案；
- 配图生成提示词或图片地址；
- 菜品步骤；
- 营养数据；
- 训练内容；
- 视频脚本、口播稿和分镜稿；
- 发布前风险提示。

模型只生成结构化内容，Java 负责模板化和字段校验，不让模型直接生成不可控的完整发布流程。

建议新增：

```text
DailyContentService
ContentGenerationService
PlatformContentAdapter
ContentValidationService
```

### 3. 内容审核与草稿管理模块

草稿状态建议采用：

```text
GENERATING
→ VALIDATING
→ WAITING_APPROVAL
→ APPROVED
→ READY_TO_FILL
→ WAITING_USER_PUBLISH
→ PUBLISHED
```

异常状态：

```text
VALIDATION_FAILED
FILL_FAILED
PUBLISH_FAILED
CANCELLED
EXPIRED
```

主要功能：

- 查看当天草稿；
- 修改标题、正文、话题和图片顺序；
- 重新生成单个字段；
- 通过或驳回草稿；
- 记录发布结果和帖子链接；
- 防止同一内容重复发布。

建议新增：

```text
PublishDraftService
PublishWorkflowService
PublishDraftController
```

## 二、 已完成或已接入的 Tool

目前已形成以下 Tool 能力：

- Weather Tool：天气查询。
- Date Tool：日期与时间相关能力。
- Reminder Tool：提醒任务。
- HealthProfile Tool：用户健康档案。
- EnergyIn Tool：实际能量摄入记录。
- Pantry Tool：冰箱和食材库存。
- Recipe Tool：菜谱生成与查询。
- Grocery Tool：采购清单。
- Nutrition Tool：营养分析和校验。
- EnergyOut Tool：运动消耗计算。
- WorkoutPlan Tool：训练计划生成。
- ActivityRecord Tool：实际运动记录。
- ExerciseSummary Tool：运动情况汇总。

## 三、 成员 B：周计划、日内容与草稿域

负责从现有健康能力到“可审核内容草稿”的完整后端链路。

任务：

- 实现 `WeeklyPlanningService`，只调用现有 `HealthPlanningService`、`PantryService`、`RecipeService`、`NutritionService` 和 `WorkoutPlanService`；
- 实现 `DailyContentService`、`ContentGenerationService`、`ContentValidationService`；
- 实现小红书结构化内容适配器，但不操作浏览器页面；
- 实现 `PublishDraftService` 和草稿状态机；
- 复用现有 `ImageGenerationService`、`FileGenerationService`，通过新增适配器调用，不修改通用生成模块；
- 保证周计划、日计划和草稿生成幂等，计划数据不写入实际饮食或运动记录；
- 编写领域单元测试和 Repository 测试。

数据库与文件归属：

```text
V16__create_blogger_planning.sql
V17__create_publish_drafts.sql
service/content/**
model/content/**
db/model/content/**
db/repository/content/**
test/**/content/**
```

交付接口由成员 B 实现，成员 C 只调用：

```text
GET  /api/publish-drafts/{id}
GET  /api/publish-drafts?status=APPROVED
PUT  /api/publish-drafts/{id}
POST /api/publish-drafts/{id}/approve
POST /api/publish-drafts/{id}/regenerate
```

## 四、建议数据库表

第一版建议新增：

```text
weekly_plan
daily_content_plan
publish_draft
publish_media
publish_attempt
publish_session
social_post
post_metrics_snapshot
comment_feedback
content_performance_review
content_strategy
strategy_change_log
```

关键关系：

```text
bot_user
→ weekly_plan
→ daily_content_plan
→ publish_draft
→ social_post
→ post_metrics_snapshot / comment_feedback
→ content_performance_review
→ content_strategy
```

## 五、后端内容接口

```http
POST /api/weekly-plans/generate
GET  /api/weekly-plans/current
POST /api/daily-contents/generate
GET  /api/publish-drafts
GET  /api/publish-drafts/{id}
PUT  /api/publish-drafts/{id}
POST /api/publish-drafts/{id}/approve
POST /api/publish-drafts/{id}/regenerate
```

## 六、统一开发约束

- 不手写模型 `tool_calls` 解析，不自行拼接 `role=tool` 消息。
- 继续使用 Spring AI 官方 Tool Calling。
- Tool 不注入和调用其他 Tool。
- 多步骤流程由普通 Java Service 编排。
- 模型只负责生成和分析，Java 负责权限、状态、校验、重试和持久化。
- 用户 ID 来自可信上下文，不作为模型可填写参数。
- 计划数据和实际数据严格分离。
- 发布插件不读取或上传平台 Cookie、密码和登录凭证。
- 插件不绕过验证码，不调用非公开接口，不做批量自动操作。
- 评论数据遵循最小采集和匿名化原则。
- 所有定时任务、发布任务和数据同步任务必须支持幂等。
- 所有模块必须提供失败状态和人工兜底入口。
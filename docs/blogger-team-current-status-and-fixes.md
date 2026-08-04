# 美食健身博主机器人：三位成员当前开发状况与修改清单

> 评审基线：`origin/dev@650e5e2`  
> 更新时间：2026-07-29  
> 适用成员：B（内容域）、C（发布域与插件）、D（数据分析域）

## 一、当前总体结论

| 成员 | 当前实际状态 | 是否可以验收 | 当前最主要问题 |
|---|---|---|---|
| B | 周计划、日内容、草稿模型、Repository、Service 和 Controller 骨架已经合入 | 否 | 用户身份传递错误、草稿状态机卡住、跨用户读写风险、日内容字段大量为空 |
| C | 发布会话后端和 Manifest V3 插件已经合入，B 到 C 的发布工作流已经由组长串联 | 部分可演示 | 旧接口可绕过工作流、插件未填写话题且没有失败回传、发布模块测试不足 |
| D | 当前 `dev` 中没有指标、评论、复盘和策略模块 | 否 | V19/V20、analytics 代码和测试均未实现 |

当前已经可以从数据库中的合法 `APPROVED` 草稿创建发布会话，并在插件确认或报告失败后同步更新发布会话和草稿状态。该串联由以下组长模块负责，B、C、D 不要直接修改：

```text
service/workflow/BloggerPublishingWorkflowService.java
controller/workflow/BloggerWorkflowController.java
```

当前完整链路仍未跑通，主要断点在：

```text
周计划生成
→ 日内容生成
→ 草稿创建
→ 内容校验
→ WAITING_APPROVAL
→ APPROVED
→ 发布会话
→ 插件填充
→ 发布结果回传
→ 指标与评论同步
→ 复盘和策略调整
```

其中 B 负责修通 `周计划 → APPROVED 草稿`，C 负责完善 `发布会话 → 插件回传`，D 负责实现 `发布后数据 → 策略建议`。

---

## 二、成员 B：周计划、日内容与草稿域

### 2.1 已经完成

- 已有 V16、V17 数据库结构，包括 `weekly_plan`、`daily_content_plan`、`publish_draft` 和 `publish_media`。
- 已有 `WeeklyPlanningService`、`DailyContentService`、`ContentValidationService` 和 `PublishDraftService`。
- 已有周计划、日内容和草稿相关 DTO、Model、Repository 与 Controller。
- 已实现基于 `uniqueKey` 的基础幂等查询。
- 已建立草稿状态枚举和状态转换校验。
- 已提供草稿列表、查看、编辑、审批和重生成接口骨架。

### 2.2 P0：必须优先修改

#### 1. 修复周计划使用错误用户身份

当前 `WeeklyPlanningService.callHealthPlanning()` 将内部数据库 `userId` 转成字符串，再传给要求 iLink 用户 ID 的 `HealthPlanningService`。这会再次创建或查询一个错误用户，导致健康档案、库存和历史记录读取不到。

修改要求：

```java
// 错误
healthPlanningService.plan(userId + "", request);

// 应传可信的 iLink 用户 ID
healthPlanningService.plan(ilinkUserId, request);
```

需要调整方法参数，让 `callHealthPlanning` 能收到原始可信用户 ID。

涉及文件：

```text
service/content/WeeklyPlanningService.java
test/**/content/WeeklyPlanningServiceTests.java
```

#### 2. 修复草稿校验成功后卡在 `VALIDATING`

当前 `PublishDraftService.validateAndSubmit()` 校验通过后仍将状态保存为 `VALIDATING`。状态机只允许：

```text
VALIDATING → WAITING_APPROVAL → APPROVED
```

因此当前审批接口无法正常将草稿变成 `APPROVED`。

修改要求：

- 开始校验时原子更新为 `VALIDATING`。
- 校验失败时更新为 `VALIDATION_FAILED` 并保存详细原因。
- 校验成功时更新为 `WAITING_APPROVAL`。
- 审批只能执行 `WAITING_APPROVAL → APPROVED`。
- 驳回只能执行 `WAITING_APPROVAL → GENERATING`，并保存驳回原因。

#### 3. 所有草稿和日计划操作必须校验当前用户归属

当前以下操作只使用 ID 查询，Controller 虽然接收用户请求头，但没有传入 Service：

```text
getDraft
editDraft
approve
regenerateField
validateAndSubmit
createDraft(dailyContentPlanId)
```

这会导致用户通过猜测 ID 查看或修改其他用户的草稿。修改后，所有按 ID 操作必须使用“当前用户 ID + 业务 ID”联合校验。

修改要求：

- Service 方法必须接收可信的 iLink 用户 ID。
- Repository 增加按 `user_id + draft_id` 查询的方法。
- `dailyContentPlanId` 必须通过 `daily_content_plan → weekly_plan → user_id` 验证归属。
- 日内容生成时，必须验证请求中的 `weeklyPlanId` 等于当前用户实际查询到的 `weekly.id()`。
- 不允许仅在 Controller 校验，Service 层也必须保证用户边界。

#### 4. 串通“日内容生成到可审核草稿”

当前日内容生成后只保存 `daily_content_plan`，不会创建草稿；`createDraft()` 和 `validateAndSubmit()` 也没有完整的外部调用入口。因此正常操作无法产生 `APPROVED` 草稿。

建议新增以下接口，具体路径提交前由组长确认：

```http
POST /api/daily-contents/{dailyContentPlanId}/draft
POST /api/publish-drafts/{draftId}/submit
```

预期流程：

```text
生成 daily_content_plan
→ 幂等创建 GENERATING 草稿
→ 执行代码校验
→ WAITING_APPROVAL
→ 管理员审批
→ APPROVED
```

禁止直接在 Controller 中拼接流程。可在 B 的内容域中新建一个小型编排 Service，或由现有 `PublishDraftService` 提供清晰的业务方法。

#### 5. 补全每日内容结构化字段

当前 AI 只生成标题、正文、话题、封面文案、图片提示词、口播和风险提示。持久化时以下字段被直接写为空值：

```text
dish_steps_json
nutrition_data_json
workout_content
video_script
storyboard_json
suggested_publish_time
```

修改要求：

- 模型输出结构补充菜品步骤、训练内容、视频脚本、分镜和建议发布时间。
- 营养数据不得完全相信模型，应调用现有营养 Service 或由 Java 根据结构化食材计算。
- 训练时长、强度和热量应由现有运动 Service 校验。
- 缺少关键字段时不得直接标记为可审核状态。
- 将模型调用、JSON 解析和业务持久化从 `DailyContentService` 中适当拆开，建议补充 `ContentGenerationService`。

#### 6. `regenerateField` 必须真正重新生成并保存字段

当前方法只把状态改回 `GENERATING` 并返回提示，没有调用模型，也没有更新请求指定的字段。

修改要求：

- 只允许重生成白名单字段。
- 调用内容生成 Service 生成指定字段。
- 更新对应数据库字段，而不是覆盖整份草稿。
- 更新后重新进入校验流程。
- 保存失败原因，并保证异常时事务回滚。

### 2.3 P1：代码质量与测试

- 将 `topicListJson = List.toString()` 改为真正的 JSON 序列化。
- 当前“先查询、后插入”的幂等逻辑在并发下仍可能触发唯一键异常；应使用原子插入或捕获唯一键冲突后回读。
- 内容接口请求头应与当前集成接口统一使用 `X-Bot-User-Id`，或在合同中明确兼容策略。
- 不要修改已合并的 V16、V17；如需新增字段，先由组长分配新的 Flyway 版本。
- 补齐以下测试：

```text
DailyContentServiceTests
ContentValidationServiceTests
PublishDraftServiceTests
ContentControllerTests
WeeklyPlanRepositoryTests
DailyContentPlanRepositoryTests
PublishDraftRepositoryTests
PublishMediaRepositoryTests
```

至少覆盖：正常生成、参数异常、用户隔离、状态转换、校验失败、审批驳回、字段重生成、重复请求和并发幂等。

### 2.4 B 的验收标准

- 使用真实 iLink 用户身份可以正确读取该用户的健康档案和冰箱库存。
- 不能通过其他用户的 `weeklyPlanId`、`dailyContentPlanId` 或 `draftId` 读取和修改数据。
- 日内容的菜品步骤、营养、训练、视频脚本等字段不再为空占位。
- 草稿能够完整执行 `GENERATING → VALIDATING → WAITING_APPROVAL → APPROVED`。
- 重生成会真实修改指定字段。
- 重复请求不会生成重复周计划、日计划或草稿。
- B 的模块测试通过，并通过 `git diff --check`。

---

## 三、成员 C：发布会话与浏览器插件

### 3.1 已经完成

- 已有 V18 `publish_session` 表。
- 已有发布会话 Token 生成、哈希保存、20 分钟过期、用户归属校验和状态更新。
- 已有发布会话 Controller、Service、Repository 和 DTO。
- 已有 Chrome/Edge Manifest V3 插件骨架。
- 插件可以读取草稿、填写标题和正文、展示素材顺序、批量下载素材并复制文案。
- 插件确认和失败回传地址已经切换到新的 Workflow 接口。
- 组长编排层已经保证确认或失败时同时更新 `publish_session` 和 `publish_draft`。

### 3.2 P0：必须优先修改

#### 1. 收敛可绕过 Workflow 的旧发布接口

当前旧接口仍允许客户端直接提交一份任意草稿快照创建会话，并且旧的确认、失败接口只更新会话，不更新草稿：

```http
POST /api/publish-sessions
POST /api/publish-sessions/{token}/confirmed
POST /api/publish-sessions/{token}/failed
```

这会绕过“当前用户 + APPROVED 草稿”的校验。修改方向：

- 插件和新调用方只能使用 `/api/blogger-workflow/**` 创建、确认和报告失败。
- `/api/publish-sessions/{token}/draft` 和 `/started` 继续保留给插件。
- 旧的创建、确认和失败接口进入废弃流程，不再作为演示入口。
- 是否立即删除旧接口由组长确认；C 不要让发布 Service 反向注入内容 Service。

#### 2. 插件必须填写话题

当前预览区展示了话题，但 `content-script/xiaohongshu.js` 只将标题和正文写入页面。

修改要求：

- 优先识别小红书话题输入区域并逐个填写。
- 页面没有独立话题控件时，将规范化后的 `#话题` 追加到正文末尾。
- 避免重复添加已经存在的话题。
- 填充失败时返回明确错误码，而不是只返回 `success=false`。

#### 3. 页面适配失败必须真实回传失败

当前页面找不到标题或正文控件时，侧边栏只显示“页面未适配”，没有调用失败接口。

修改要求：

- 页面适配失败后调用新 Workflow 的 `failed` 接口。
- 增加“报告失败”按钮，允许用户填写失败原因。
- 保留复制文案和下载素材的人工兜底。
- 失败回传后禁止继续点击确认，除非用户重新创建发布会话。

#### 4. 发布会话创建必须幂等

当前同一个用户、草稿和版本可以创建多个活跃会话。修改要求：

- 相同 `user_id + draft_id + draft_version` 已存在有效会话时返回原会话，或明确关闭旧会话后创建新会话。
- 状态更新 SQL 必须带当前状态条件，避免重复确认。
- 不要修改已经合并的 V18；需要数据库约束时申请新的 Flyway 版本，避免与 D 的 V19/V20 冲突。

### 3.3 P1：插件稳定性与测试

- React/Vue 控件不能只通过 `element.value` 赋值，应使用原生 setter 并触发 `input`、`change` 等事件。
- 为标题、正文和话题建立单独的页面适配函数，不要把所有选择器堆在监听器中。
- 使用 `chrome.storage` 保存后端地址和非敏感配置；不要保存 Cookie、密码或小红书登录凭证。
- 当前后端地址输入框允许填写任意地址，但 Manifest 只固定允许 `localhost:8088`；应固定演示地址或动态申请后端 Origin 权限。
- 明确 `X-Bot-User-Id` 只能在可信本地环境中使用。正式环境必须由组长统一身份认证方案，不能把用户手填的请求头当作安全认证。
- 补齐以下测试：

```text
PublishSessionServiceTests
PublishSessionRepositoryTests
PublishSessionControllerTests
插件 PublishSessionApi 测试
标题/正文/话题 DOM fixture 测试
失败回传和复制下载降级测试
```

### 3.4 C 的验收标准

- 插件只能读取当前用户拥有且未过期的发布会话。
- 插件能够填写标题、正文和话题。
- 页面结构变化时可以复制文案、下载素材并回传明确失败。
- 确认和失败都会同时更新发布会话与草稿状态。
- 同一草稿版本不会产生多个可用发布会话。
- 插件不读取或上传 Cookie、密码和登录凭证，不绕过验证码。
- C 的后端和插件测试通过，并通过 `git diff --check`。

---

## 四、成员 D：指标、评论与策略分析

### 4.1 当前实际状态

当前 `dev@650e5e2` 中没有以下交付：

```text
V19__create_social_metrics.sql
V20__create_content_strategy.sql
controller/analytics/**
service/analytics/**
model/analytics/**
db/model/analytics/**
db/repository/analytics/**
test/**/analytics/**
```

现有提交中标记为“同学 D”的内容主要是迁移文件目录相关改动，没有实现原任务中的指标、评论、复盘和策略功能。因此 D 应从最新 `dev` 重新建立干净分支开发，不要继续基于旧提交补丁修改。

### 4.2 P0：第一批必须交付

#### 1. 数据库结构

实现并提交：

```text
V19__create_social_metrics.sql
V20__create_content_strategy.sql
```

第一版至少包含：

```text
social_post
post_metrics_snapshot
comment_feedback
content_performance_review
content_strategy
strategy_change_log
```

要求：

- 所有数据必须包含当前机器人用户归属。
- 指标快照必须有幂等键，重复同步不能重复入库。
- 评论必须保存匿名标识和内容哈希，不保存头像、主页地址、平台用户 ID 等非必要信息。
- 策略变更必须可审计，记录变更前后值、原因、时间和审批状态。

#### 2. 指标与评论接收接口

建议合同：

```http
POST /api/social-posts/{postId}/metrics
POST /api/social-posts/{postId}/comments
POST /api/social-posts/{postId}/review
GET  /api/content-strategies/current
POST /api/content-strategies/{strategyId}/approve
```

要求：

- 只能同步当前用户自己的帖子。
- 指标数值不能为负数，时间不能明显早于发布时间。
- 评论先匿名化再落库，使用带服务端密钥的 HMAC 或等价方案生成稳定匿名标识。
- 使用帖子 ID、评论内容哈希和采集批次进行去重。
- Controller 不直接访问 Repository。

#### 3. 发布帖子登记接口

D 需要提供一个领域 Service，供组长在发布确认后登记 `social_post`：

```java
registerPublishedPost(userId, draftId, postUrl, publishedAt)
```

D 只提供 Service 和测试，不直接修改 `BloggerPublishingWorkflowService`；最终调用由组长集中接入。

### 4.3 P1：分析和策略规则

- 计算点赞率、收藏率、评论率、分享率和涨粉率，并处理浏览量为零的边界。
- 生成单篇复盘、每日复盘和每周总结。
- 评论至少支持问题、内容偏好、难度反馈、食材替代、器械限制、健康顾虑和无关内容分类。
- 同类内容少于三篇时只能输出建议，不能形成长期结论。
- 单次策略权重调整绝对值不得超过 15%。
- 健康安全、过敏、忌口和营养约束不能被流量策略覆盖。
- 重要策略变更必须进入待审批状态，管理员确认后才成为当前策略。
- 为 B 提供只读策略查询 Service，B 不允许直接访问 D 的 Repository。

### 4.4 D 的测试要求

至少覆盖：

```text
非本人帖子拒绝同步
相同指标快照重复提交不重复入库
评论匿名化结果稳定且不泄露原始身份
相同评论重复同步能够去重
浏览量为零时互动率计算正确
少于三篇内容不自动修改策略
单次策略调整不超过 15%
未审批策略不会成为当前策略
健康安全约束不会被策略覆盖
```

### 4.5 D 的验收标准

- 可以登记当前用户已经发布的帖子。
- 可以多次保存该帖子的指标快照且不会重复写入。
- 可以同步匿名化评论并去重。
- 可以生成互动率和每日/每周复盘。
- 可以生成受规则限制的策略建议，并通过只读接口提供给 B。
- D 的迁移、Repository、Service 和 Controller 测试全部通过。

---

## 五、低冲突开发与合并规则

### 5.1 分支要求

三位成员都必须从当前最新 `origin/dev` 新建分支，不要继续使用已经落后或包含旧目录改动的工作区：

```text
B: feature/blogger-content-fixes
C: feature/blogger-publish-fixes
D: feature/blogger-analytics
```

### 5.2 文件归属

| 成员 | 允许修改 |
|---|---|
| B | `controller/content/**`、`service/content/**`、`model/content/**`、`db/**/content/**`、对应测试 |
| C | `controller/publish/**`、`service/publish/**`、`model/publish/**`、`PublishSession*` Repository/Model、`browser-extension/**`、对应测试 |
| D | `controller/analytics/**`、`service/analytics/**`、`model/analytics/**`、`db/**/analytics/**`、对应测试 |

以下共享文件仍由组长统一修改：

```text
config/**
router/**
scheduler/**
service/workflow/**
controller/workflow/**
application.yml
.env.example
pom.xml
```

### 5.3 数据库迁移规则

- 已合并的 V16、V17、V18 禁止修改内容或重命名。
- D 继续使用预留的 V19、V20。
- B、C 若需要新增迁移，先在群里提交字段和约束说明，由组长从 V21 开始分配。
- 禁止再次创建 `src/main/resources/db.migration/`，所有迁移只能位于：

```text
src/main/resources/db/migration/
```

### 5.4 建议合并顺序

```text
1. B：修复身份、用户隔离、草稿状态机和内容字段
2. D：合入 V19/V20 和 analytics 后端合同
3. C：完善插件、失败回传和会话幂等
4. 组长：接入 social_post 登记、Scheduler、路由和端到端测试
```

每个分支合并前必须执行：

```powershell
.\mvnw.cmd clean test
git diff --check
```

C 的插件还必须执行 JavaScript 语法检查和插件核心逻辑测试。PR 描述中要列出：已完成项、未完成项、数据库迁移、接口变化、测试结果和需要组长处理的共享配置。

---

## 六、下一轮统一验收流程

三位成员修改完成后，系统应能够按以下顺序演示：

```text
1. 当前用户维护健康档案和冰箱库存
2. B 读取正确用户数据并生成周计划
3. B 生成字段完整的当日内容
4. B 创建草稿、执行校验并进入 WAITING_APPROVAL
5. 管理员审批后草稿进入 APPROVED
6. Workflow 创建发布会话并将草稿推进到 WAITING_USER_PUBLISH
7. C 的插件填写标题、正文和话题，按顺序下载素材
8. 用户手动发布并回传帖子链接
9. Workflow 同时将会话和草稿更新为成功状态
10. D 登记帖子并接收指标、匿名评论
11. D 生成复盘和受限制的策略建议
12. B 在下一次周计划中通过只读 Service 使用已审批策略
```

只有上述流程能够基于同一用户完整执行，并且重复执行不会产生重复数据，三位成员的模块才算完成。

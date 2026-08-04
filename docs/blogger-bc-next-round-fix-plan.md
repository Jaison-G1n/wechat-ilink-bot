# 成员 B、C 下一轮修改计划

> 基线：`origin/dev@9db0d95`
> 日期：2026-07-29
> 范围：只安排成员 B 的内容域和成员 C 的发布域/浏览器插件，不修改成员 D 的 analytics 模块和组长 Workflow。

## 1. 当前基线

最新 `dev` 已完成以下变化：

1. B 已补交 `ContentGenerationService`，项目恢复编译。
2. B 已修复周计划传错用户身份、部分草稿越权、主题 JSON、草稿创建入口和主要审批状态链。
3. C 已移除旧的创建、确认和失败发布旁路，只保留插件读取草稿和 `started` 接口。
4. C 已增加标题、正文、话题填充，以及自动和手动失败回传。
5. D 已提交 analytics 模块并占用 Flyway V19-V23。
6. 当前 `./mvnw.cmd clean test` 通过，共 151 个测试，V1-V23 可从空库执行。

通过测试只说明当前代码可以编译和已有用例通过，不表示 B 到 C 的完整业务流程已经可用。目前仍有两个端到端阻断：

```text
B 生成的草稿没有 publish_media
→ Workflow 拒绝创建发布会话

日内容完整性校验没有成为草稿创建门禁
→ 不完整内容仍可进入 WAITING_APPROVAL
```

## 2. 成员 B 修改计划

### 2.1 P0：修复日内容幂等查询的用户隔离

当前 `DailyContentService.generateDailyContent()` 在校验 `weeklyPlanId` 是否属于当前用户之前，就按客户端提供的 `weeklyPlanId + uniqueKey` 回读并返回已有内容。并发冲突后的回读也存在相同问题。

修改要求：

1. 首先执行 `weeklyPlanRepository.findByIdAndUserId(weeklyPlanId, userId)`。
2. 只有确认周计划属于当前用户后，才能进行幂等查询。
3. Repository 新增带用户边界的幂等查询，建议通过 `daily_content_plan JOIN weekly_plan` 同时限制 `w.user_id`。
4. 唯一键冲突后的回读必须使用同一个带用户边界的查询。
5. 增加测试：用户 B 即使知道用户 A 的 `weeklyPlanId` 和 `uniqueKey`，也不能获得日内容。

验收结果：任何日内容读取路径都必须先完成用户归属校验。

### 2.2 P0：重新设计结构化食材和营养计算

当前 `ContentGenerationService` 把 `dishSteps` 中的做菜步骤整句作为食材名称，并固定使用 `1 份` 调用 `NutritionService`。例如“鸡胸肉切块后腌制”会被当作一种食材，通常无法匹配营养目录，最终返回 `{}`。

修改要求：

1. 模型结构增加独立的 `ingredients` 数组，不得从 `dishSteps` 推导食材。
2. 每个食材至少包含：

```json
{
  "name": "鸡胸肉",
  "quantity": 200,
  "unit": "g"
}
```

3. `dishSteps` 只保存烹饪步骤，不参与食材名称解析。
4. 将结构化食材转换成 `NutritionIngredient` 后调用现有 `NutritionService`。
5. 营养服务返回不完整时，日内容不得标记为 `GENERATED`。
6. 模型生成的 `nutritionSummary` 只能用于文案展示，不能作为营养计算结果。
7. 增加 `ContentGenerationServiceTests`，覆盖正常计算、未知食材、单位缺失、营养服务异常和计算不完整。

验收结果：营养 JSON 来源于结构化食材计算，不再使用烹饪步骤或模型估算冒充计算结果。

### 2.3 P0：把完整字段校验接入生产门禁

当前 `fieldsComplete` 只检查标题、正文、标签、封面和图片提示词，没有检查菜品步骤、营养、训练、视频、分镜和建议发布时间。`ContentValidationService.validateDailyContent()` 目前也没有生产调用。

修改要求：

1. 完整性检查至少覆盖：

```text
title
body
topicTags
coverCopy
imagePrompts
ingredients
dishSteps
nutritionData
workoutContent
videoScript
voiceScript
storyboard
suggestedPublishTime
```

2. 训练内容不能完全相信模型，应从周训练计划中提取已校验的训练类型、时长和强度；如需热量，调用现有运动领域 Service。
3. `generateDailyContent()` 保存后必须调用代码校验。
4. 校验失败时状态保持 `DRAFT`，并返回结构化缺失项。
5. `createDraftFromDailyContent()` 只允许从状态为 `GENERATED` 或明确约定的 `CONTENT_READY` 日计划创建草稿。
6. `PublishDraftService.validateAndSubmit()` 应合并日内容校验结果，不能只检查草稿标题、正文和标签。
7. 营养、训练或关键步骤缺失时不得进入 `WAITING_APPROVAL`。

验收结果：任何能够进入审批的草稿，其来源日内容必须通过完整的 Java 校验。

### 2.4 P0：补齐草稿媒体生成或绑定链路

当前创建草稿时 `mediaItems` 固定为空，日内容只保存 `imagePrompts`，没有生成或绑定实际图片 URL。Workflow 在创建发布会话前强制要求至少一个媒体，因此当前 B 到 C 的链路仍无法运行。

修改要求：

1. 在内容域新增明确的媒体准备能力，不要修改组长 Workflow。
2. 第一版至少支持以下一种路径：

```text
路径 A：根据 imagePrompts 调用现有 ImageGenerationService 生成图片并绑定
路径 B：管理员提交已经生成/上传的图片 URL，再绑定到草稿
```

3. 推荐新增内容域方法：

```java
replaceDraftMedia(ilinkUserId, draftId, mediaItems)
```

4. 每项媒体保存 URL、图片提示词、类型和 `sortOrder`。
5. 媒体修改必须校验当前用户，并仅允许在发布前状态执行。
6. 审批通过前至少存在一个有效 HTTP/HTTPS 图片地址。
7. 重复绑定相同媒体不得产生重复记录。
8. 增加从日内容创建草稿并绑定媒体的集成测试。

建议接口由组长确认后再提交，例如：

```http
PUT /api/publish-drafts/{draftId}/media
```

验收结果：B 生成的真实 `APPROVED` 草稿可以直接调用 Workflow 创建发布会话，不需要手工改数据库。

### 2.5 P1：修复字段重生成

当前重生成白名单包含 `voiceScript` 和 `riskWarnings`，但模型结果解析和 Repository 更新没有处理这两个字段。校验成功后状态仍停留在 `GENERATING`。

修改要求：

1. 白名单必须与草稿表实际可持久化字段一致。
2. `riskWarnings` 已有草稿字段，应补充真实更新逻辑。
3. 如果草稿表不保存 `voiceScript`，本轮从白名单移除；如确实需要保存，申请新迁移后再实现。
4. 重生成只能更新用户指定字段，其他字段保持不变。
5. 更新完成后执行：

```text
GENERATING
→ VALIDATING
→ WAITING_APPROVAL 或 VALIDATION_FAILED
```

6. 状态更新 SQL 必须带当前状态条件，并检查受影响行数，避免并发状态覆盖。
7. 增加模型返回空值、非法 JSON、非白名单字段和并发状态变化测试。

### 2.6 B 测试清单

B 下一次提交至少新增或补充：

```text
ContentGenerationServiceTests
DailyContentServiceTests
ContentValidationServiceTests
PublishDraftServiceTests
ContentControllerTests
内容 Repository 集成测试
B 内容域端到端测试
```

B 独立端到端测试必须完成：

```text
测试用户健康档案和库存
→ 生成周计划
→ 生成字段完整的日内容
→ 生成或绑定媒体
→ 创建草稿
→ 提交校验
→ 管理员审批
→ 得到含媒体的 APPROVED 草稿
```

## 3. 成员 C 修改计划

### 3.1 P0：增加数据库级活跃会话唯一保障

当前 `PublishSessionService.create()` 采用“先关闭旧会话，再插入新会话”。两个并发请求仍可能同时插入活跃会话。

成员 D 已使用 V19-V23，因此为 C 预留：

```text
V24__enforce_single_active_publish_session.sql
```

修改要求：

1. 为 `user_id + draft_id + draft_version` 增加活跃会话唯一保障。
2. SQLite 可使用带状态条件的唯一索引，状态范围为：

```text
CREATED
FILLING
WAITING_USER_PUBLISH
```

3. 并发创建冲突时返回明确错误 `PUBLISH_SESSION_ALREADY_ACTIVE`，不能产生第二个有效 Token。
4. 不修改已经合并的 V18，也不要占用 V19-V23。
5. 增加真实临时 SQLite Repository 并发测试，不能只使用 Mockito 验证调用顺序。

验收结果：数据库中同一用户、草稿和版本最多只有一个活跃发布会话。

### 3.2 P0：区分“页面填充失败”和“最终发布失败”

当前插件在页面适配失败时立即调用 Workflow 的 `failed` 接口，将会话和草稿标记为失败；但界面同时又提供复制文案和下载素材的人工兜底。会话已失败后用户即使手动发布，也无法再确认成功。

修改要求：

1. 页面找不到控件时不要立即关闭发布会话。
2. 页面适配失败后进入人工兜底模式：允许复制文案、下载素材并继续手动发布。
3. 用户手动发布成功后仍可通过原会话确认。
4. 只有用户明确点击“放弃并报告失败”，或实际发布失败时，才调用 Workflow `failed` 接口。
5. 自动填充失败可以记录本地诊断信息，但不能直接把业务发布标记为失败。
6. 调整按钮文案和状态，明确区分“自动填充失败”和“发布失败”。

验收结果：自动填充失败不会阻止用户使用人工兜底完成发布。

### 3.3 P1：验证话题是否真正写入页面

当前插件向话题输入框写入文本并发送 Enter 后立即返回成功，没有验证页面是否生成话题标签。小红书页面如果需要等待候选列表，可能只保存最后一个话题或完全没有保存。

修改要求：

1. 话题逐个处理，写入后等待页面生成对应标签或 Chip。
2. 确认当前话题已经落地后再处理下一个。
3. 独立话题控件不可用时，将去重后的 `#话题` 追加到正文。
4. 填充完成后读取页面内容进行二次确认。
5. 返回结构化结果：成功数量、失败话题和使用的填充模式。
6. 部分话题失败时进入可继续发布的警告状态，不直接关闭会话。

### 3.4 P1：身份、CORS 和插件配置

当前插件允许用户手填 `X-Bot-User-Id`，后端 CORS 默认允许所有来源。这只能作为本机演示方案，不能当作正式可信身份。

修改要求：

1. 明确本轮是本机演示模式还是正式身份模式。
2. 本机演示模式至少限制后端监听地址和允许的扩展 Origin。
3. CORS Origin 改为配置化白名单，不使用默认全开放。
4. 使用 `chrome.storage` 保存后端地址等非敏感设置。
5. 不保存 Cookie、密码或小红书登录凭证。
6. Manifest 中的后端访问权限必须与可配置 `baseUrl` 一致；否则固定演示地址，避免用户填写后仍因权限被拒绝。
7. 正式环境的身份认证方案由组长统一设计，C 不自行在插件中伪造可信请求头。

### 3.5 P1：补齐发布模块和插件测试

当前 C 只有 Token 和少量 Service 测试，缺少 Repository、Controller 和浏览器插件自动化测试。

下一次提交至少新增：

```text
PublishSessionRepositoryTests
PublishSessionControllerTests
PublishSessionService 并发测试
PublishSessionApi JavaScript 测试
标题/正文/话题 DOM fixture 测试
人工兜底与失败回传测试
```

插件测试至少覆盖：

1. 标题、正文和多个话题填写成功。
2. React/Vue 输入控件能够收到原生 setter 和输入事件。
3. 话题控件不存在时正确追加到正文。
4. 页面适配失败后仍可复制、下载和确认发布。
5. 用户明确放弃后才调用失败接口。
6. 非本人、过期和已关闭 Token 被拒绝。

## 4. B、C 不要修改的范围

以下内容由组长负责，B、C 不要在各自分支直接修改：

```text
service/workflow/**
controller/workflow/**
service/analytics/**
controller/analytics/**
scheduler/**
router/**
SpringAiChatConfig.java
application.yml
pom.xml
```

D 已提供：

```java
AnalyticsService.registerPublishedPost(
    ilinkUserId,
    draftId,
    postUrl,
    publishedAt
)
```

发布确认后登记 `social_post` 的调用由组长接入 Workflow，不属于 B 或 C 的修改任务。

## 5. 迁移版本和合并顺序

当前迁移版本：

```text
V1-V18：现有核心、内容和发布模块
V19-V23：D analytics 模块
V24：预留给 C 的活跃发布会话唯一约束
V25 起：B 如需新增草稿字段或其他迁移，先向组长申请
```

建议合并顺序：

```text
1. B：用户隔离、正确营养校验、完整字段门禁、媒体链路
2. C：V24 会话唯一约束、人工兜底语义、话题验证和测试
3. 组长：接入 AnalyticsService、更新端到端测试和演示流程
```

## 6. 提交前统一门禁

B、C 都必须从最新 `origin/dev` 创建或更新分支，并在提交前执行：

```powershell
git fetch origin
git rebase origin/dev
.\mvnw.cmd clean test
git diff --check origin/dev...HEAD
```

C 还必须执行：

```powershell
node --check browser-extension/api/publish-session-api.js
node --check browser-extension/side-panel/index.js
node --check browser-extension/content-script/xiaohongshu.js
```

PR 描述必须提供：

1. 本人完成的 P0/P1 条目。
2. 修改的接口和数据库迁移。
3. 测试数量及命令输出摘要。
4. 一组可以复现的请求和测试数据。
5. 尚未完成或需要组长接入的事项。

## 7. 最终验收标准

下一轮 B、C 合并完成后，必须不修改数据库手工数据即可执行：

```text
生成周计划
→ 生成完整日内容
→ 生成或绑定图片素材
→ 创建并校验草稿
→ 审批为 APPROVED
→ 创建唯一发布会话
→ 插件填写标题、正文和话题
→ 自动失败时进入人工兜底
→ 用户手动发布
→ 确认后同步更新 session 和 draft
```

只有该流程在同一用户下完整成功，并且重复或并发请求不会产生重复记录，B、C 的下一轮任务才算完成。

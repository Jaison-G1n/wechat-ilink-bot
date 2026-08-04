# 美食健身博主机器人：B、C、D 下一轮修改任务单

> 下发日期：2026-07-30
> 开发基线：`origin/dev@9db0d95`
> 当前结论：可以演示“预先准备好含媒体草稿后的半自动发布”，但内容生成到发布分析的完整链路尚未通过验收。

## 1. 当前实际状况

### 1.1 Git 状态

```text
dev：9db0d95，已包含 B、C、D 当前提交
B 分支：没有领先 dev 的新提交
C 分支：没有领先 dev 的新提交
D 分支：没有领先 dev 的新提交
```

### 1.2 当前能做到什么

在数据库已经存在一个“属于当前用户、状态为 `APPROVED`、至少含一张有效图片”的草稿时，系统可以：

```text
创建发布会话
→ 插件读取草稿
→ 填写标题、正文和话题
→ 下载素材供用户手动上传
→ 用户手动点击小红书发布
→ 回填帖子 URL
→ 后端更新 session 和 draft
```

这属于受限的半自动发布，不是完整自动发布。

### 1.3 当前不能做到什么

```text
B 生成的草稿没有自动准备 publish_media
→ 正常内容流程无法直接创建发布会话

插件页面适配失败会立即关闭会话
→ 用户无法继续通过同一会话人工兜底并确认

发布确认没有调用 AnalyticsService.registerPublishedPost
→ D 无法自动获得已发布帖子并继续指标、评论和复盘
```

当前测试结果为 `151 tests / BUILD SUCCESS`，只说明已有测试通过，不表示上述端到端流程完成。

## 2. 成员 B：内容生成、校验与媒体准备

### 2.1 分支和文件范围

```text
分支：feature/blogger-content-final-fixes
允许修改：
  service/content/**
  controller/content/**
  model/content/**
  db/model/content/**
  db/repository/content/**
  对应测试
  V26__add_content_ingredients_and_media_constraints.sql
```

禁止修改 `workflow`、`publish`、`analytics`、`router`、`scheduler`、`SpringAiChatConfig`、`application.yml` 和 `pom.xml`。

### 2.2 P0 任务

1. 修复日内容跨用户幂等读取。
   - 先用 `weeklyPlanId + 当前用户` 校验周计划归属，再查询幂等记录。
   - 正常回读和 `DuplicateKeyException` 后回读都必须带用户边界。
   - Repository 使用 `daily_content_plan JOIN weekly_plan` 限制 `weekly_plan.user_id`。

2. 增加结构化食材并修复营养计算。
   - AI 输出增加 `ingredients[{name, quantity, unit}]`。
   - 禁止将 `dishSteps` 作为食材。
   - 使用结构化食材调用 `NutritionService`。
   - 营养计算失败或不完整时，内容不能进入 `GENERATED`。
   - 使用 V26 为 `daily_content_plan` 增加 `ingredients_json`；不要修改 V16/V17。

3. 把完整性校验变成生产门禁。
   - 校验标题、正文、话题、封面、图片提示词、食材、做菜步骤、营养、训练、视频、口播、分镜和发布时间。
   - `generateDailyContent()` 保存后调用 Java 校验。
   - `createDraftFromDailyContent()` 只接受 `GENERATED` 或明确约定的 `CONTENT_READY`。
   - 草稿提交审批时必须合并源日内容校验，不能只检查标题和正文。

4. 打通草稿媒体准备。
   - 提供带当前用户校验的媒体生成或媒体 URL 绑定接口。
   - 保存 `mediaUrl`、`imagePrompt`、`mediaType`、`sortOrder`。
   - 仅允许发布前状态修改媒体。
   - 只接受有效 HTTP/HTTPS URL。
   - V26 增加必要的媒体去重约束，避免同一草稿重复绑定相同 URL。

5. 修复字段重生成。
   - 白名单必须与真实可更新字段一致。
   - `voiceScript` 和 `riskWarnings` 要么实现持久化更新，要么从白名单移除。
   - 校验成功后进入 `WAITING_APPROVAL`，失败进入 `VALIDATION_FAILED`。
   - 状态更新 SQL 带当前状态条件并检查影响行数。

### 2.3 B 必须提交的测试

```text
ContentGenerationServiceTests
DailyContentService 用户隔离测试
ContentValidationService 完整字段测试
PublishDraftService 状态和重生成测试
ContentController 媒体接口测试
真实 SQLite Repository 测试
B 内容域端到端测试
```

B 验收终点：不手工修改数据库即可获得“属于当前用户、字段完整、至少含一张媒体、状态为 `APPROVED`”的草稿。

## 3. 成员 C：发布会话与浏览器插件

### 3.1 分支和文件范围

```text
分支：feature/blogger-publish-final-fixes
允许修改：
  controller/publish/**
  service/publish/**
  model/publish/**
  PublishSessionRepository.java
  PublishSessionRecord.java
  browser-extension/**
  对应测试
  V24__enforce_single_active_publish_session.sql
```

禁止修改内容、Workflow、Analytics、路由和全局 Agent 配置。

### 3.2 P0 任务

1. 增加数据库级活跃会话唯一约束。
   - 使用 V24，禁止修改 V18。
   - 同一 `user_id + draft_id + draft_version` 最多存在一个活跃会话。
   - 活跃状态为 `CREATED`、`FILLING`、`WAITING_USER_PUBLISH`。
   - 并发冲突返回 `PUBLISH_SESSION_ALREADY_ACTIVE`，不能生成两个有效 Token。

2. 区分“自动填充失败”和“最终发布失败”。
   - 页面选择器失效或插件通信失败时不调用 Workflow `failed`。
   - 保持原会话可确认，允许复制文案、下载素材并手动发布。
   - 只有用户点击“放弃并报告失败”或实际发布失败时才关闭会话。

3. 验证话题真正写入页面。
   - 逐个填写话题并等待对应标签/Chip 出现。
   - 控件不可用时，将去重后的 `#话题` 追加到正文。
   - 返回成功数量、失败话题和填充模式。
   - 部分话题失败只提示警告，不关闭会话。

4. 收敛演示环境身份和权限。
   - 使用 `chrome.storage` 保存后端地址等非敏感配置。
   - 不保存 Cookie、密码和小红书登录凭证。
   - 明确 `X-Bot-User-Id` 仅用于可信本机演示。
   - CORS 使用配置白名单；Manifest 权限与允许填写的 `baseUrl` 一致。

### 3.3 C 必须提交的测试

```text
PublishSessionRepository 真实 SQLite 并发测试
PublishSessionService 重复创建和状态测试
PublishSessionController 测试
PublishSessionApi JavaScript 测试
标题、正文、话题 DOM fixture 测试
自动失败进入人工兜底测试
用户主动放弃才回传 failed 的测试
```

C 验收终点：页面自动填写失败后，用户仍能通过同一会话手动完成发布并确认；并发创建不会产生两个活跃 Token。

## 4. 成员 D：发布后 Analytics

### 4.1 分支和文件范围

```text
分支：feature/blogger-analytics-final-fixes
允许修改：
  controller/analytics/**
  service/analytics/**
  model/analytics/**
  db/model/analytics/**
  db/repository/analytics/**
  对应测试
  V25__align_analytics_review_and_idempotency.sql
```

禁止直接修改 Workflow。发布成功后的接入由组长完成。

### 4.2 P0 任务

1. 修复复盘表与 Repository 字段不一致。
   - 当前 V19 的 `content_performance_review` 字段与 Repository 写入字段不匹配，复盘运行时会报 SQL 错误。
   - 使用 V25 迁移修复，不修改已经合并的 V19-V23。
   - SQLite 需要重建表时，必须迁移已有数据并恢复索引和外键。

2. 修复评论去重范围。
   - Repository 改为 `findByPostIdAndContentHash(postId, contentHash)`。
   - 相同文字出现在不同帖子时必须分别保存。
   - 返回重复数据前仍要验证帖子和当前用户归属。

3. 修复策略越权。
   - `updateStrategy()` 和 `approveStrategy()` 必须按 `strategyId + 当前用户` 查询。
   - 更新 SQL 同样带 `user_id` 和当前状态条件。
   - 用户不能更新或审批其他用户的策略。

4. 配置化 HMAC 密钥。
   - 删除 Service 中的硬编码密钥。
   - 从环境变量或 Spring 配置读取，日志中不得输出密钥和原始评论者身份。

5. 为帖子登记增加幂等能力。
   - 同一用户、草稿、平台和发布 URL 重试时返回已有记录。
   - V25 增加相应唯一约束或幂等键。
   - `registerPublishedPost()` 继续只提供 Service，由组长接入 Workflow。

### 4.3 D 必须提交的测试

```text
AnalyticsMigrationTests
AnalyticsRepositoryTests
AnalyticsServiceTests
AnalyticsControllerTests
复盘表真实 SQLite 写入测试
跨帖子同文评论测试
跨用户策略更新和审批拒绝测试
帖子重复登记测试
HMAC 配置和匿名化测试
```

D 验收终点：能登记发布帖子，重复同步指标和评论不会产生错误数据，单篇/每日/每周复盘可真实落库，用户不能操作其他用户的数据。

## 5. 迁移和合并顺序

迁移编号固定分配：

```text
V24：C，活跃发布会话唯一约束
V25：D，Analytics 表结构和幂等修复
V26：B，结构化食材和媒体约束
```

建议合并顺序：

```text
1. C
2. D
3. B
4. 组长接入 Workflow 和端到端测试
```

每人合并前都要基于最新 `origin/dev` rebase，并解决自己的分支冲突，禁止让后一个成员修改前一个成员的迁移。

## 6. 统一提交要求

```powershell
git fetch origin
git rebase origin/dev
.\mvnw.cmd clean test
git diff --check origin/dev...HEAD
git diff --stat origin/dev...HEAD
```

C 额外执行：

```powershell
node --check browser-extension/api/publish-session-api.js
node --check browser-extension/side-panel/index.js
node --check browser-extension/content-script/xiaohongshu.js
```

PR 描述必须列出：完成项、未完成项、迁移、接口变化、测试结果、演示步骤和需要组长处理的共享代码。

## 7. 组长最终串联任务

三人提交通过后，组长负责：

1. 在 `BloggerPublishingWorkflowService.confirmPublish()` 中调用 D 的 `registerPublishedPost()`。
2. 保证 session、draft 和 social_post 在失败时不留下相互矛盾的状态。
3. 增加完整端到端测试和一次真实插件演示。
4. 保留健康 Tool、Agent 路由、提醒调度和现有 151 个回归测试。

最终验收流程：

```text
周计划
→ 完整日内容
→ 含媒体草稿
→ 校验和审批
→ 唯一发布会话
→ 插件辅助填写
→ 用户手动上传素材并发布
→ 确认 session/draft
→ 登记 social_post
→ 同步指标和匿名评论
→ 生成复盘
```

只有这条链路无需手工修改数据库即可完成，半自动发布和发布后分析才算正式交付。

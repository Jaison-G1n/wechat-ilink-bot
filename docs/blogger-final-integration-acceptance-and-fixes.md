# B、C、D 最终合入验收与整改清单

> 评审基线：当前 `dev@9db0d95`
> 评审日期：2026-07-30
> 结论：当前代码可以编译，但 B→C→D 的业务链路暂不能验收；不要直接合并 `origin/feature/health-tools-integration@8318e98`。

## 1. 当前结论

当前 `dev` 已包含 B 的内容模块、C 的发布会话与浏览器插件、D 的 Analytics 模块，且 `V1-V23` 迁移可以从空 SQLite 执行。

本次验证结果：

```text
.\mvnw.cmd clean test
151 tests, 0 failures, 0 errors, 0 skipped
BUILD SUCCESS
```

但是测试主要验证单个 Service 和 Spring 启动，不代表完整发布流程已经通过。当前仍有四类必须处理的问题：

1. B 仍可能跨用户返回日内容，且营养计算、完整字段门禁和媒体链路没有闭合。
2. C 仍没有数据库级的活跃会话唯一约束，插件自动失败会阻断人工发布兜底。
3. D 的评论去重跨帖子错误，策略修改和审批没有校验策略归属，发布确认也尚未接入帖子登记。
4. `8318e98 final` 是破坏性删除提交，不能作为普通功能提交合入 `dev`。

## 2. P0：合入前必须修改

### 2.1 禁止直接合并 8318e98

`origin/feature/health-tools-integration@8318e98` 相对 `77de3e2` 删除约 140 个核心文件和 23 个测试文件，并将 `SpringAiChatConfig.agentChatClient` 改成无工具的普通客户端。该分支会删除健康、提醒、路由和工具注册代码，不能 cherry-pick 或直接合并。

正确做法：从当前 `origin/dev` 新建干净分支，只挑选需要的 analytics 文件或重新提交修复后的增量；合并前必须检查 `git diff --stat origin/dev...HEAD`，禁止出现大批无关删除。

### 2.2 B：修复内容到草稿的阻断

责任范围：`service/content/**`、`controller/content/**`、内容 Repository 和对应测试。

必须完成：

1. `DailyContentService.generateDailyContent()` 在任何幂等查询前先校验 `weeklyPlanId` 属于当前用户；重复键冲突后的回读也必须带用户边界。
2. `ContentGenerationService` 增加结构化 `ingredients`，营养计算只能使用食材名称、数量和单位，禁止把 `dishSteps` 当食材；计算失败或不完整时不得伪装为已生成。
3. 完整性门禁必须覆盖标题、正文、话题、图片提示词、食材、步骤、营养、训练、视频、口播、分镜和建议发布时间；`createDraftFromDailyContent()` 只允许从完整的 `GENERATED` 内容创建草稿。
4. 草稿创建必须能读取或绑定 `publish_media`。当前 `mapToDraftResult()` 固定返回空媒体，而 Workflow 会拒绝空媒体草稿；增加用户校验的媒体生成或上传绑定接口。
5. `regenerateField()` 只能更新真实支持的字段，处理 `voiceScript`/`riskWarnings` 的持久化一致性，并使用带当前状态条件的更新。

验收：真实用户可以完成“周计划→日内容→含媒体草稿→校验→审批 APPROVED”，不需要手工改数据库。

### 2.3 C：修复发布会话和插件兜底

责任范围：`PublishSession*`、`browser-extension/**`、C 的测试和新迁移。

必须完成：

1. 新增 `V24__enforce_single_active_publish_session.sql`，对同一用户、草稿和版本的 `CREATED/FILLING/WAITING_USER_PUBLISH` 建立数据库级唯一保障；并发冲突返回明确错误。
2. 页面控件找不到或插件通信失败时，不要自动调用 `failed` 关闭业务会话；应进入人工兜底状态，允许复制文案、下载素材，只有用户明确放弃或实际发布失败才报告失败。
3. 话题填充必须等待页面实际生成标签或在正文追加去重后的 `#话题`，并返回填充模式及失败话题。
4. `X-Bot-User-Id` 明确限定为本机演示身份；CORS 改为配置白名单，插件地址和 Manifest 权限保持一致。
5. 补充 Repository、Controller、并发和插件 DOM 测试。

验收：自动填充失败后仍可手动发布并使用原会话确认；同一草稿版本不会存在两个活跃 Token。

### 2.4 D：修复 Analytics 数据安全和一致性

责任范围：`service/analytics/**`、`db/repository/analytics/**`、Analytics 迁移和测试。

必须完成：

1. 评论去重查询改为 `findByPostIdAndContentHash(postId, contentHash)`；当前实现只按全局 `content_hash` 查询，会把另一篇帖子的相同评论错误丢弃。
2. `updateStrategy()` 和 `approveStrategy()` 查询策略时必须同时校验当前用户归属，不能只按 `strategyId` 修改其他用户的策略。
3. HMAC 密钥移入配置，禁止在 Service 中硬编码；缺少配置时启动失败或明确禁用评论匿名追踪。
4. `registerPublishedPost()` 增加幂等约束，避免同一草稿和 URL 重复登记；由组长在 Workflow 确认成功后调用该 Service。
5. 增加 Analytics Repository、Service、Controller 测试；至少覆盖非本人帖子、跨帖子同文评论、重复指标、匿名化和策略审批。

另一个 P0 是复盘表结构不匹配：`ContentPerformanceReviewRepository` 写入
`review_period_start`、`total_posts`、`avg_views` 等字段，但当前 `V19__create_social_metrics.sql`
中的 `content_performance_review` 只有 `post_id`、`user_id`、`review_type`、`summary` 等字段。
必须统一迁移和 Repository 的字段合同，并用真实 SQLite 测试跑通单篇、每日和每周复盘。

验收：发布确认后能登记 `social_post`，指标和评论可重复同步但不产生错误重复，任何用户不能修改其他用户的策略或帖子。

## 3. 组长集中处理项

B、C、D 不要修改以下共享文件：

```text
service/workflow/**
controller/workflow/**
config/SpringAiChatConfig.java
router/**
scheduler/**
application.yml
pom.xml
```

组长负责：

1. 在 `BloggerPublishingWorkflowService.confirmPublish()` 成功后调用 `AnalyticsService.registerPublishedPost()`，并处理重复确认的幂等性。
2. 统一 `/api/blogger-workflow/**` 为插件创建、确认和失败回传入口，旧旁路接口进入废弃流程。
3. 保留完整 Tool 注册、健康路由、提醒调度和原有测试，不接受删除型分支替换。
4. 增加一条真实端到端验收测试，覆盖内容生成、媒体、审批、发布会话、插件回传和帖子登记。

## 4. 数据库迁移分配

```text
V1-V18：现有核心、内容和发布表，禁止修改
V19-V23：D Analytics，保持已合并版本不变
V24：C 活跃发布会话唯一约束
V25 起：B 或 D 如确需新增字段，先由组长分配
```

所有迁移只能放在 `src/main/resources/db/migration/`。提交前检查空库和已有 V23 数据库都能升级。

## 5. 提交和验收门禁

B、C、D 各自分支从最新 `origin/dev` 更新后执行：

```powershell
git fetch origin
git rebase origin/dev
.\mvnw.cmd clean test
git diff --check origin/dev...HEAD
```

C 额外执行：

```powershell
node --check browser-extension/api/publish-session-api.js
node --check browser-extension/side-panel/index.js
node --check browser-extension/content-script/xiaohongshu.js
```

最终演示必须成功完成：

```text
正确用户数据 → 完整日内容 → 含媒体 APPROVED 草稿 → 唯一发布会话
→ 插件标题/正文/话题填充 → 自动失败人工兜底 → 用户发布确认
→ session/draft 同步成功 → social_post 登记 → 指标/评论去重
```

在上述流程和并发约束全部通过前，结论只能是“代码可编译、模块未完成最终验收”。

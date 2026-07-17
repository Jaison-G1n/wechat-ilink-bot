# wechat-ilink-bot

Spring Boot + wechat-ilink-sdk + DeepSeek + Qwen3.5-Omni + Wanx-v1 的微信 AI 机器人。

## 技术栈

- Java 21
- Spring Boot
- Maven
- wechat-ilink-sdk 2.3.3
- DeepSeek Chat Completions API
- 阿里云百炼 Qwen3.5-Omni 视觉模型
- 阿里云百炼 Wanx-v1 文生图模型

## 消息流程

文本消息：

```text
微信文本
  -> iLink SDK
  -> WechatBotService
  -> MessageHandler
  -> ChatService
  -> DeepSeekService
  -> DeepSeek API
  -> 微信回复
```

图片消息 V2：

```text
微信图片
  -> iLink SDK 下载并解密
  -> ImageMessageService 校验图片
  -> ImageMessageHandler 编排图片理解
  -> VisionService
  -> QwenVisionService
  -> Qwen OpenAI compatible /chat/completions
  -> 解析 SSE 文本
  -> 微信回复
```

文生图消息：

```text
明确生图命令
  -> WechatBotService
  -> ImageGenerationCommandHandler
  -> 立即 sendText() 回复正在生成
  -> wanxImageGenerationExecutor 异步执行
  -> WanxImageClient 提交异步任务
  -> 轮询 task_id
  -> 下载并校验生成图片
  -> WechatImageSendService
  -> iLink SDK sendImage()
```

## 项目结构

```text
src/main/java/com/example/ilinkbot
|-- IlinkBotApplication.java
|-- client
|   |-- QwenVisionClient.java
|   `-- WanxImageClient.java
|-- config
|   |-- DeepSeekProperties.java
|   |-- ILinkClientConfig.java
|   |-- ImageGenerationAsyncConfig.java
|   |-- JacksonConfig.java
|   |-- WanxProperties.java
|   |-- VisionProperties.java
|   `-- WebClientConfig.java
|-- bot
|   `-- WechatBotService.java
|-- handler
|   |-- ImageGenerationCommandHandler.java
|   |-- ImageMessageHandler.java
|   `-- MessageHandler.java
|-- service
|   |-- ChatService.java
|   |-- DeepSeekService.java
|   |-- GeneratedImageDownloadService.java
|   |-- ImageGenerationService.java
|   |-- ImageMessageService.java
|   |-- VisionService.java
|   |-- WechatImageSendService.java
|   `-- impl
|       `-- QwenVisionService.java
|-- model
|   |-- generation
|   |-- ImageDownloadResult.java
|   |-- ImagePayload.java
|   |-- Message.java
|   |-- VisionAnalysisResult.java
|   |-- deepseek
|   `-- qwen
`-- exception
    `-- BotException.java
```

## 配置 API Key

不要把 API Key 写进代码或提交到仓库。项目支持读取根目录下的 `.env` 文件。

本地创建或修改 `.env`：

```properties
DEEPSEEK_API_KEY=你的 DeepSeek API Key
DASHSCOPE_API_KEY=你的百炼 API Key
DASHSCOPE_BASE_URL=百炼控制台显示的 API Host，末尾包含 /compatible-mode/v1
DASHSCOPE_WORKSPACE_HOST=百炼业务空间根域名，不包含 /compatible-mode/v1
```

`.env` 已加入 `.gitignore`，不会提交到 GitHub。仓库里只保留 `.env.example` 作为模板。

也可以使用环境变量：

```powershell
$env:DEEPSEEK_API_KEY="实际 API Key"
$env:DASHSCOPE_API_KEY="实际 API Key"
$env:DASHSCOPE_BASE_URL="百炼控制台显示的 API Host，末尾包含 /compatible-mode/v1"
$env:DASHSCOPE_WORKSPACE_HOST="https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com"
```

`DASHSCOPE_BASE_URL` 给 Qwen 图片理解使用，通常到 `/compatible-mode/v1`。

`DASHSCOPE_WORKSPACE_HOST` 给 Wanx 文生图使用，只能填业务空间根域名，例如：

```text
https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com
```

不要包含：

```text
/compatible-mode/v1
/chat/completions
/api/v1
```

## 图片理解 V2

- 图片由 iLink SDK 下载和解密。
- 图片只在 JVM 内存中短暂存在，不保存到本地磁盘。
- `ImageMessageService` 会校验图片格式、大小、宽度和高度。
- `QwenVisionService` 会把图片 `byte[]` 转成 Base64 Data URL。
- 图片通过 OpenAI 兼容的 `/chat/completions` 传给 Qwen3.5-Omni。
- 请求设置 `stream=true`，输出模态只使用 `modalities: ["text"]`。
- 程序只拼接 SSE 中的 `choices[0].delta.content`。
- 文本消息继续走 DeepSeek，图片消息不会进入 DeepSeek。
- 自动测试不会调用真实百炼接口，不消耗真实模型额度。

## Wanx 文生图

第一版只支持“文字生成单张图片”，不做图生图、参考图、图片编辑、视频生成或 Agent 工具调用。

支持的命令前缀：

```text
生图：一只穿着宇航服的橘猫站在月球上
生图: 一只猫
生成图片：赛博朋克风格的南京城市夜景
生成图片: 水墨山水
/draw a cute robot
```

同时支持少量规则型自然说法，不调用 DeepSeek 做意图判断：

```text
帮我生成绫波丽
帮我生成她在沙滩上的照片
帮我画一只猫
画一张赛博朋克城市夜景
```

如果同一个用户上一句刚生成过明确主体，例如“绫波丽”，下一句里的“她/他/它”会尽量替换成上一轮主体。为了避免误伤普通文本任务，包含“日报、代码、文章、文案、故事、介绍”等文字生成关键词的消息仍会走 DeepSeek。

处理流程：

1. `ImageGenerationCommandHandler` 只识别明确前缀，并提取 Prompt。
2. 机器人立即回复：`收到啦，正在为你生成图片，请稍等一会儿。`
3. 后台线程池 `wanxImageGenerationExecutor` 提交 Wanx-v1 异步任务。
4. `WanxImageClient` 调用 `POST /api/v1/services/aigc/text2image/image-synthesis`，请求头包含 `X-DashScope-Async: enable`。
5. 通过 `GET /api/v1/tasks/{task_id}` 按配置间隔轮询，直到 `SUCCEEDED`、失败或超时。
6. `GeneratedImageDownloadService` 下载临时图片 URL，并验证 PNG/JPEG、大小、宽高。
7. `WechatImageSendService` 调用 iLink SDK 真实方法 `sendImage(userId, bytes, fileName, mimeType)` 发回微信。

生成图片只在 JVM 内存中短暂存在，不保存到本地磁盘，也不会上传 OSS、MinIO 或数据库。Wanx 返回的临时 URL 只在图片发送失败时作为降级文本发给用户，链接通常有有效期限。

并发控制：

- 默认 `max-concurrent-jobs: 1`
- 默认 `queue-capacity: 10`
- 队列满时回复：`现在的生图任务有点多，请稍后再试一次。`

模型职责：

- DeepSeek：普通文字聊天
- Qwen3.5-Omni：微信图片理解
- Wanx-v1：明确命令触发的文字生图

## 启动

```powershell
.\mvnw.cmd spring-boot:run
```

启动后控制台会输出二维码内容，使用微信扫码登录。

联调场景：

- 普通照片：预期描述画面主要内容。
- IDEA 或终端报错截图：预期提取关键错误文字并简短解释。
- 文档截图：预期提取关键文字并概括内容。
- 发送 `生图：一只穿着宇航服的橘猫站在月球上，电影级光照，细节丰富`：预期先收到正在生成，稍后收到生成图片。
- 图片后发送文本：图片走 Qwen，后续文本仍走 DeepSeek。

## 测试

```powershell
.\mvnw.cmd clean test
```

测试环境会通过 `ilink.auto-start=false`、`vision.qwen.enabled=false` 和 `image-generation.wanx.enabled=false` 避免扫码登录和真实模型调用。
Wanx 客户端测试使用本地 `HttpServer` 模拟提交、轮询和图片下载，不会调用真实百炼接口。

## 后续扩展

当前聊天抽象：

```text
ChatService
  `-- DeepSeekService
```

当前视觉抽象：

```text
VisionService
  `-- QwenVisionService
```

后续接 OpenAI、OpenClaw 或其他视觉模型时，新增实现即可，微信接入层 `WechatBotService` 不需要改。

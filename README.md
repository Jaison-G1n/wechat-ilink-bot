# wechat-ilink-bot

Spring Boot + wechat-ilink-sdk + 阿里云百炼大模型的微信 AI 机器人。

## 技术栈

- Java 21
- Spring Boot
- Maven
- SQLite
- wechat-ilink-sdk 2.3.3
- 百炼 OpenAI 兼容 Chat Completions
- 百炼视觉/音频多模态模型
- 百炼 文生图模型
- 百炼 qwen3-tts-instruct-flash 语音合成模型

## 当前能力

文本聊天：

```text
微信文本
  -> iLink SDK
  -> WechatBotService
  -> TextMessageRouter
  -> MessageHandler
  -> ChatService
  -> LargeLanguageModelService
  -> 百炼 qwen3.7-plus
  -> sendText()
```

图片理解：

```text
微信图片
  -> iLink SDK 下载并解密
  -> ImageMessageService 校验图片
  -> ImageMessageHandler
  -> VisionService
  -> VisionModelService
  -> VisionModelClient
  -> sendText()
```

文生图：

```text
明确生图命令
  -> TextMessageRouter
  -> ImageGenerationCommandHandler
  -> 立即 sendText() 回复正在生成
  -> imageGenerationExecutor 异步执行
  -> ImageGenerationModelClient 提交任务并轮询
  -> ImageGenerationService 下载校验图片
  -> WechatImageSendService
  -> iLink SDK sendImage()
```

语音理解：

```text
微信语音
  -> iLink SDK VoiceItem
  -> AudioMessageHandler
  -> 有转写文本时复用 TextMessageRouter
  -> 需要分析声音本身时下载语音 byte[]
  -> AudioModelClient
  -> sendText()
```

按需语音回复：

```text
明确语音回复命令
  -> TextMessageRouter
  -> VoiceReplyIntentDetector
  -> VoiceReplyCommandHandler / LastReplyVoiceHandler
  -> ChatService 生成文字答案，或读取 SQLite 中上一条成功文本回复
  -> voiceReplyExecutor 异步执行
  -> TextToSpeechService
  -> TextToSpeechModelClient 调用百炼 TTS 并下载音频 byte[]
  -> AudioTranscodeService 使用 FFmpeg 转为普通 MP3
  -> WechatVoiceSendService
  -> iLink SDK sendFile()
```

原始微信语音原样回传测试：

```text
发送“测试语音气泡”
  -> NativeVoiceEchoTestService 记录 2 分钟测试状态
  -> 用户发送一条微信原生语音
  -> ILinkClient.downloadVoiceFromMessageItem()
  -> 不转码、不改 bytes、不调用模型
  -> 复制入站 playtime / sample_rate / encode_type / bits_per_sample / context_token
  -> ILinkClient.sendVoice() 回传
```

## 项目结构

```text
src/main/java/com/example/ilinkbot
|-- bot
|   |-- WechatBotService.java
|   `-- message/Message.java
|-- interaction
|   `-- ProcessingKind.java
|-- router
|   |-- TextMessageRouter.java
|   `-- TextRouteResult.java
|-- intent
|   |-- AudioIntentDetector.java
|   |-- ImageGenerationIntent.java
|   |-- ImageGenerationIntentDetector.java
|   |-- VoiceReplyIntent.java
|   |-- VoiceReplyIntentDetector.java
|   `-- VoiceReplyRequestType.java
|-- handler
|   |-- AudioMessageHandler.java
|   |-- ImageGenerationCommandHandler.java
|   |-- ImageMessageHandler.java
|   |-- LastReplyVoiceHandler.java
|   |-- MessageHandler.java
|   `-- VoiceReplyCommandHandler.java
|-- service
|   |-- audio
|   |   `-- AudioMessageService.java
|   |-- chat
|   |   |-- ChatService.java
|   |   `-- LargeLanguageModelService.java
|   |-- image
|   |   |-- ImageGenerationService.java
|   |   |-- ImageMessageService.java
|   |   |-- VisionService.java
|   |   `-- impl/VisionModelService.java
|   |-- voice
|   |   |-- VoiceReplyService.java
|   |   |-- TextToSpeechService.java
|   |   |-- AudioTranscodeService.java
|   |   |-- AudioProcessRunner.java
|   |   |-- NativeVoiceEchoTestService.java
|   |   |-- NativeVoiceTestContextStore.java
|   |   `-- impl/{DashScopeTextToSpeechService,ExternalProcessAudioTranscodeService}.java
|   `-- wechat
|       |-- WechatInteractionService.java
|       |-- WechatImageSendService.java
|       `-- WechatVoiceSendService.java
|-- client
|   |-- AudioModelClient.java
|   |-- TextToSpeechModelClient.java
|   |-- VisionModelClient.java
|   `-- ImageGenerationModelClient.java
|-- config
|   |-- AudioAsyncConfig.java
|   |-- AudioProperties.java
|   |-- ILinkClientConfig.java
|   |-- ImageGenerationAsyncConfig.java
|   |-- JacksonConfig.java
|   |-- LargeLanguageModelProperties.java
|   |-- TextToSpeechProperties.java
|   |-- VisionModelProperties.java
|   |-- VoiceReplyAsyncConfig.java
|   |-- VoiceReplyProperties.java
|   |-- ImageGenerationModelProperties.java
|   `-- WebClientConfig.java
|-- model
|   |-- audio              # 语音下载、识别、转码与 TTS 数据
|   |-- chat               # 聊天模型请求与响应
|   |-- image
|   |   |-- 图片下载、视觉分析数据
|   |   `-- generation     # 文生图任务与结果
|   `-- multimodal         # 视觉/音频模型请求结构
|-- model/voice            # 语音回复、TTS 与微信语音交付数据
|-- db
`-- exception
```

## 配置

### 和风天气工具

项目已通过 Spring AI 工具调用接入和风天气实时天气查询。请在 `.env` 中配置和风天气控制台分配的独立 API Host 和 API Key：

```properties
QWEATHER_ENABLED=true
QWEATHER_API_HOST=https://你的项目.api.qweatherapi.com
QWEATHER_API_KEY=你的和风天气API_KEY
QWEATHER_TIMEOUT_SECONDS=10s
```

天气查询会先通过城市搜索接口获取 LocationID，再查询实时天气；用户可以直接使用“杭州今天需要带伞吗”这类自然语言提问。API Key 不要提交到 Git，`.env` 已被 `.gitignore` 忽略。

不要把 API Key 写进代码或提交到 GitHub。本地可以创建 `.env`，项目会自动读取：

```properties
DASHSCOPE_API_KEY=你的百炼 API Key
DASHSCOPE_BASE_URL=https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com/compatible-mode/v1
DASHSCOPE_WORKSPACE_HOST=https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com

SPRING_DATASOURCE_URL=jdbc:sqlite:./data/wechat-ilink-bot.sqlite
SPRING_DATASOURCE_USERNAME=
SPRING_DATASOURCE_PASSWORD=

TTS_ENABLED=false
TTS_BASE_URL=https://dashscope.aliyuncs.com/api/v1
TTS_MODEL=qwen3-tts-instruct-flash-2026-01-26
TTS_VOICE_ID=Cherry

VOICE_REPLY_LLM_MODEL=qwen3.5-flash-2026-02-23
VOICE_REPLY_LLM_ENABLE_THINKING=false
VOICE_REPLY_LLM_TIMEOUT_SECONDS=45
VOICE_REPLY_LLM_MAX_OUTPUT_TOKENS=384
VOICE_REPLY_LLM_MAX_CHINESE_CHARACTERS=240
VOICE_REPLY_LLM_RETRY_ENABLED=false
```

`DASHSCOPE_BASE_URL` 给普通聊天、视觉理解、语音理解使用，通常以 `/compatible-mode/v1` 结尾。

`DASHSCOPE_WORKSPACE_HOST` 给文生图模型使用，只填业务空间根域名，不要包含 `/compatible-mode/v1`、`/chat/completions` 或 `/api/v1`。

### 对接快速检查

1. 从 `.env.example` 创建本地 `.env`，只填写自己的 API Key；不要提交 `.env`。
2. 要启用语音回复，设置 `TTS_ENABLED=true`、有效的 `TTS_VOICE_ID`，并确保 `ffmpeg -version` 可执行。
3. 首次启动会在 `SPRING_DATASOURCE_URL` 指向的 SQLite 数据库上执行 Flyway `V1` 至 `V4` 迁移。
4. `data/wechat-ilink-bot.sqlite` 和 `data/media/` 是本地运行数据，均已忽略，不应提交或在不同环境之间直接复制覆盖。

## 主要模型配置

普通聊天在 `application.yml` 的 `llm` 下配置：

```yaml
llm:
  api-key: ${DASHSCOPE_API_KEY:}
  base-url: ${DASHSCOPE_BASE_URL:https://dashscope.aliyuncs.com/compatible-mode/v1}
  model: qwen3.7-plus
```

类名保持通用：微信层只依赖 `ChatService`，当前实现是 `LargeLanguageModelService`。以后要换其他模型，只改实现或配置，不需要改 `WechatBotService`。

视觉和语音配置分别在 `vision.model`、`audio.model` 下。类名也保持通用：`VisionModelClient`、`VisionModelService`、`AudioModelClient`。

当前模型职责如下：

| 场景 | 模型或配置 |
| --- | --- |
| 普通文字聊天 | `llm.model`，默认 `qwen3.7-plus` |
| 语义意图识别 | `intent.model.model`，默认 `qwen-turbo` |
| 语音回复文本 | `voice-reply.llm.model`，默认 `qwen3.5-flash-2026-02-23` |
| 语音合成 | `TTS_MODEL`，默认 `qwen3-tts-instruct-flash-2026-01-26` |
| 图片理解、音频理解、文生图 | 分别使用 `vision.model`、`audio.model`、`image-generation.model` |

## 语音回复

默认普通聊天仍然只回复文字。只有用户明确要求语音时，才会进入 TTS 链路，例如：

```text
用语音回答：Spring Boot 是什么？
语音回复：介绍一下 Java
用语音告诉我今天要学什么
把刚才的回答读给我听
读一下上一条回答
```

不会触发 TTS 的普通概念问题：

```text
语音识别是什么
SILK 语音格式是什么
微信语音怎么实现
qwen3-tts 是什么
```

TTS 使用百炼 HTTP 接口，不额外引入 DashScope Java SDK。当前请求地址为：

```text
POST ${TTS_BASE_URL}/services/aigc/multimodal-generation/generation
```

请求体结构：

```json
{
  "model": "qwen3-tts-instruct-flash-2026-01-26",
  "input": {
    "text": "要朗读的文本",
    "voice": "TTS_VOICE_ID",
    "stream": false
  }
}
```

当前按 `output.audio.url` 解析返回音频 URL，然后只允许 HTTPS 下载，按 `TTS_MAX_DOWNLOAD_BYTES` 流式限流，并用文件头校验 WAV/MP3。下载后的音频不会保存到数据库。

当前账号已确认机器人原生语音气泡 `NOT_RENDERED`，所以正式语音回复默认不再调用 `sendVoice`。程序会把 TTS 返回的 WAV 或 MP3 转成普通 MP3 文件：

```text
TTS 音频
  -> ffmpeg -y -i input -vn -ac 1 -b:a 96k -f mp3 <动态短文件名>.mp3
  -> iLink SDK sendFile()
```

成功的语音回复消息顺序固定为：

```text
正在生成语音中，请稍等一下。
  -> MP3 文件卡片（动态短文件名，例如 Java介绍.mp3）
  -> 需要我帮你生成带字幕的视频吗？
```

`sendFile` 的 description 传空字符串，不能填写 `AI语音回答` 或模型回答内容；否则微信可能将它额外展示为文本消息。`AI语音回答` 仅可能作为异常兜底文件名的一部分，不会作为独立文本发送。

MP3 发送失败时才降级发送文字答案，成功时不会额外发送模型答案文本。

最终调用 iLink SDK 2.3.3 的真实方法：

```java
client.sendFile(
    userId,
    bytes,
    fileName,
    description
);
```

如果 `sendFile` 明确失败，程序才会降级发送文字答案。`sendVoice` 仍保留在“测试语音气泡”的原样回传链路中，用于后续复测账号能力。

### 语音回复环境准备

启用语音回复前需要：

```powershell
$env:DASHSCOPE_API_KEY="你的百炼 API Key"
$env:TTS_ENABLED="true"
$env:TTS_MODEL="qwen3-tts-instruct-flash-2026-01-26"
$env:TTS_VOICE_ID="Cherry"
ffmpeg -version
```

`TTS_VOICE_ID` 使用模型支持的内置音色名，例如 `Cherry`、`Chelsie`。不要把真实 API Key 提交到 GitHub。

当前默认的 `AUDIO_FILE_AND_TEXT` 降级只依赖 FFmpeg。`tools/audio-codec` 下的 Node/silk-wasm 工具仅用于以后重新验证原生 SILK 语音方案，当前正式语音回复不会调用。

### 原样回传测试

用来判断当前账号是否能显示原生语音气泡：

```text
测试语音气泡
```

机器人提示后，在 2 分钟内发送一条 3 到 5 秒微信原生语音。程序会直接下载这条语音并原样 `sendVoice` 回传：不调用 ChatService、不调用 TTS、不调用音频模型、不调用 FFmpeg、不调用 silk-wasm。

之后你可以回复：

```text
收到了
没收到
```

程序只记录人工确认结果。`sendVoice` 没抛异常只能说明 API accepted，不能说明客户端已经展示成功。

## 路由规则

`TextMessageRouter` 是统一文本入口：

1. 先做规则预处理，命中明确生图命令或强意图时直接路由到文生图模型。
2. 没命中生图时，普通文本进入 `MessageHandler -> ChatService`。
3. 语音转写文本也复用这个路由，避免语音链路重复写一套判断。
4. 图片消息不进文本路由，直接走图片理解链路。

生图支持明确前缀，例如：

```text
生图：一只穿着宇航服的橘猫站在月球上
生成图片：赛博朋克风格的南京城市夜景
/draw a cute robot
```

## 数据库

默认使用 SQLite：

```properties
jdbc:sqlite:./data/wechat-ilink-bot.sqlite
```

Flyway 负责初始化表结构。当前用于保存用户、消息、模型调用日志、生图任务、生成上下文和语音待处理上下文。图片和音频原始 bytes 不会长期保存到数据库。

媒体原始文件写入 `data/media/`，数据库只保存元数据和相对存储路径；SQLite 不保存图片或音频的 `byte[]`。本地数据库和媒体目录都属于运行数据。

## 启动

```powershell
.\mvnw.cmd spring-boot:run
```

启动后控制台会输出微信扫码登录信息。

常用联调：

- 发送 `你好`：走百炼 `qwen3.7-plus` 普通聊天。
- 发送图片：走视觉模型分析图片内容。
- 发送 `生图：一只橘猫在月球上`：先回复正在生成，稍后发送生成图片。
- 发送普通语音：如果微信提供转写文本，就复用文本路由。
- 发送“评价我下一段唱歌”，再发语音：走音频模型分析。

## 测试

```powershell
.\mvnw.cmd clean test
```

测试环境会关闭微信自动启动和真实模型调用。模型客户端测试使用本地模拟服务，不会消耗真实百炼额度。

当前主分支基线为 `149` 个测试。提交前至少执行一次完整测试；真实微信账号的 MP3 展示与字幕视频确认仍需在目标账号上人工验证。

## 后续扩展

## 语音回复文本模型

普通文字聊天继续使用 `llm.model`（默认 `qwen3.7-plus`）。仅当路由结果为 `VOICE_REPLY` 时，`LargeLanguageModelService.voiceChat` 才读取独立的 `voice-reply.llm` 配置：

```yaml
voice-reply:
  llm:
    model: ${VOICE_REPLY_LLM_MODEL:qwen3.5-flash-2026-02-23}
    enable-thinking: ${VOICE_REPLY_LLM_ENABLE_THINKING:false}
    timeout-seconds: ${VOICE_REPLY_LLM_TIMEOUT_SECONDS:45}
    max-output-tokens: ${VOICE_REPLY_LLM_MAX_OUTPUT_TOKENS:384}
    max-chinese-characters: ${VOICE_REPLY_LLM_MAX_CHINESE_CHARACTERS:240}
    retry-enabled: ${VOICE_REPLY_LLM_RETRY_ENABLED:false}
```

该调用仍使用 OpenAI-compatible `POST /chat/completions`。语音请求会在 JSON 顶层发送 `enable_thinking: false`，并使用 `max_tokens` 传递输出上限；只读取响应的 `choices[0].message.content`，不会朗读 `reasoning_content`。语音文本模型失败时只发送一次文字提示，不会进入文本清洗、TTS、FFmpeg、MP3 或视频确认流程。

普通聊天抽象：

```text
ChatService
  `-- LargeLanguageModelService
```

视觉理解抽象：

```text
VisionService
  `-- VisionModelService
```

后续接 OpenAI、OpenClaw 或多 Agent 调度时，推荐新增实现或调度层，微信接入层 `WechatBotService` 不需要跟着重构。

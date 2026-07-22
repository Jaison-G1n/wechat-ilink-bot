# wechat-ilink-bot

Spring Boot + wechat-ilink-sdk + 阿里云百炼大模型的微信 AI 机器人。

## 技术栈

- Java 21
- Spring Boot
- Maven
- Spring AI 2.0.0
- SQLite
- wechat-ilink-sdk 2.3.3
- 百炼 OpenAI 兼容 Chat Completions
- 百炼视觉/音频多模态模型
- 百炼 文生图模型
- 百炼 qwen3-tts-instruct-flash 语音合成模型

## 当前能力

文本聊天与 Function Calling：

```text
微信文本
  -> iLink SDK
  -> WechatBotService
  -> TextMessageRouter
  -> AgentChatService 加载最近会话并设置 ToolContext
  -> Spring AI ChatClient 自动注册 @Tool、生成 Schema 并执行工具调用循环
  -> get_weather：WeatherTool -> WeatherService -> QWeatherClient -> 和风天气 REST API
  -> get_pantry_items / update_pantry_item：PantryTool -> PantryService 内存库存
  -> Spring AI 将工具结果回传模型并生成最终中文回复
  -> sendText()
```

图片理解：

```text
微信图片
  -> iLink SDK 下载并解密
  -> ImageMessageService 校验图片
  -> ImageMessageHandler
  -> 有明确文字要求：VisionService 直接执行
  -> 没有明确要求：VisionService 理解图片并提出 1~2 个后续建议
  -> FollowUpConversationService 保存 10 分钟待确认动作
  -> 用户回复“是 / 1 / 2”后重新读取本地图片并执行专用分析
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
|   `-- VoiceReplyCommandHandler.java
|-- service
|   |-- audio
|   |   `-- AudioMessageService.java
|   |-- chat
|   |   |-- AgentChatService.java
|   |   |-- ChatService.java
|   |   `-- LargeLanguageModelService.java
|   |-- conversation
|   |   `-- FollowUpConversationService.java
|   |-- image
|   |   |-- ImageGenerationService.java
|   |   |-- ImageMessageService.java
|   |   |-- VisionService.java
|   |   `-- impl/VisionModelService.java
|   |-- pantry
|   |   `-- PantryService.java
|   |-- weather
|   |   `-- WeatherService.java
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
|   |-- ImageGenerationModelClient.java
|   `-- weather/QWeatherClient.java
|-- tool
|   |-- WeatherTool.java
|   `-- PantryTool.java
|-- config
|   |-- AudioAsyncConfig.java
|   |-- AudioProperties.java
|   |-- ILinkClientConfig.java
|   |-- ImageGenerationAsyncConfig.java
|   |-- JacksonConfig.java
|   |-- LargeLanguageModelProperties.java
|   |-- SpringAiChatConfig.java
|   |-- TextToSpeechProperties.java
|   |-- VisionModelProperties.java
|   |-- VoiceReplyAsyncConfig.java
|   |-- VoiceReplyProperties.java
|   |-- ImageGenerationModelProperties.java
|   |-- WeatherProperties.java
|   `-- WebClientConfig.java
|-- model
|   |-- audio              # 语音下载、识别、转码与 TTS 数据
|   |-- chat               # 聊天模型请求与响应
|   |-- image
|   |   |-- 图片下载、视觉分析数据
|   |   `-- generation     # 文生图任务与结果
|   |-- pantry             # 冰箱库存工具请求与统一结果
|   |-- weather            # 天气工具请求与统一结果
|   `-- multimodal         # 视觉/音频模型请求结构
|-- model/voice            # 语音回复、TTS 与微信语音交付数据
|-- db
`-- exception
```

## 配置

不要把 API Key 写进代码或提交到 GitHub。本地可以创建 `.env`，项目会自动读取：

```properties
DASHSCOPE_API_KEY=你的百炼 API Key
DASHSCOPE_BASE_URL=https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com/compatible-mode/v1
DASHSCOPE_WORKSPACE_HOST=https://你的WorkspaceId.cn-beijing.maas.aliyuncs.com

QWEATHER_API_HOST=
QWEATHER_API_KEY=
QWEATHER_TIMEOUT=10s

FOLLOW_UP_CONTEXT_TTL=10m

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

普通聊天的业务配置仍在 `application.yml` 的 `llm` 下维护；Spring AI OpenAI 适配器复用同一组环境变量：

```yaml
llm:
  api-key: ${DASHSCOPE_API_KEY:}
  base-url: ${DASHSCOPE_BASE_URL:https://dashscope.aliyuncs.com/compatible-mode/v1}
  model: ${LLM_MODEL:qwen3.7-plus}

spring.ai.openai.chat:
  base-url: ${DASHSCOPE_BASE_URL:https://dashscope.aliyuncs.com/compatible-mode/v1}
  model: ${LLM_MODEL:qwen3.7-plus}
```

普通文本入口依赖 `AgentChatService`，由 Spring AI `ChatClient` 负责普通聊天和工具调用。语音回复继续通过 `ChatService.voiceChat` 使用独立语音文本配置和现有 HTTP 调用，避免普通 Agent 重构影响 TTS 链路。

视觉和语音配置分别在 `vision.model`、`audio.model` 下。类名也保持通用：`VisionModelClient`、`VisionModelService`、`AudioModelClient`。

当前模型职责如下：

| 场景 | 模型或配置 |
| --- | --- |
| 普通文字聊天 | `llm.model`，默认 `qwen3.7-plus` |
| 天气 Function Calling | `llm.model` 负责工具选择和最终回答，`QWEATHER_*` 提供事实天气数据 |
| 语义意图识别 | `intent.model.model`，默认 `qwen-turbo` |
| 语音回复文本 | `voice-reply.llm.model`，默认 `qwen3.5-flash-2026-02-23` |
| 语音合成 | `TTS_MODEL`，默认 `qwen3-tts-instruct-flash-2026-01-26` |
| 图片理解、音频理解、文生图 | 分别使用 `vision.model`、`audio.model`、`image-generation.model` |

## 天气 Function Calling

天气工具为 `get_weather`。`WeatherTool` 使用 Spring AI `@Tool` 声明能力，参数 Schema 由 Spring AI 根据方法参数自动生成；是否调用工具由模型根据用户自然语言和工具描述决定。

普通文本请求会读取同一用户最近 `20` 条发送成功或接收成功的文本消息（约 `10` 轮），因此可以理解“那边天气怎么样”“明天呢”“换成上海”等连续表达。当前入站消息会从历史中排除后再追加一次，避免重复发送给模型；历史查询异常时降级为无上下文聊天，不影响基本回复能力。

工具参数：

```json
{
  "location": "南京",
  "date": "2026-07-23"
}
```

`location` 必填，可以是城市、区县或地点名称；`date` 可选，格式为 `YYYY-MM-DD`，省略时按查询地点当地日期查询今天。工具只返回天气事实数据，不直接生成“建议带伞”等聊天话术，最终表达仍由普通聊天模型生成。

和风天气配置：

```properties
QWEATHER_API_HOST=和风天气控制台提供的专属 API Host
QWEATHER_API_KEY=你的和风天气 API Key
QWEATHER_TIMEOUT=10s
```

`QWeatherClient` 调用：

```text
GET /geo/v2/city/lookup
GET /v7/weather/now
GET /v7/weather/7d
```

API Key 只放在 `X-QW-Api-Key` 请求头，不会拼进 URL，也不会写入日志。天气查询失败时会返回结构化错误码，例如 `INVALID_LOCATION`、`INVALID_DATE`、`LOCATION_NOT_FOUND`、`DATE_OUT_OF_RANGE`、`WEATHER_API_TIMEOUT`、`WEATHER_API_ERROR`。

## PantryTool 冰箱库存工具

当前分支只实现 PantryTool，完整晚餐规划场景需要等待队友的菜谱、采购和提醒工具真实合并后再接入。本分支没有实现这些工具，也没有预注册它们的工具名。

已实现两个 Function Calling 函数：

```text
get_pantry_items
  查询当前用户冰箱或食材库存中的食材、数量和单位。
  参数为 {}。

update_pantry_item
  新增、设置、消耗或删除某种食材。
```

`update_pantry_item` 示例参数：

```json
{
  "action": "add",
  "name": "鸡蛋",
  "quantity": 6,
  "unit": "个"
}
```

支持的 `action`：

- `add`：增加库存；食材存在且单位一致时累加，单位不一致返回 `UNIT_MISMATCH`。
- `set`：设置库存；不存在则创建，存在则覆盖数量和单位。
- `consume`：消耗库存；库存不足、单位不一致或食材不存在时返回结构化错误。
- `remove`：删除整条食材记录，不要求 `quantity`。

食材名称会 trim、合并连续空白，并统一英文大小写；不会擅自把“番茄”和“西红柿”、“土豆”和“马铃薯”当成同一个食材。单位不会自动换算，`500克` 和 `1斤` 不会自动合并。

库存按当前微信用户标识隔离。`userId` 由 `AgentChatService` 放入 Spring AI `ToolContext`，不会出现在工具 JSON Schema 中，也不会交给模型填写。

当前使用线程安全内存存储：

```text
ConcurrentHashMap<userId, ConcurrentHashMap<normalizedItemName, PantryItem>>
```

同一食材更新使用 `ConcurrentHashMap.compute(...)` 原子完成；查询返回不可变快照。应用重启后库存清空，本次不做数据库持久化、不新增 SQLite 表、不增加 Flyway 迁移。

测试方式：

```powershell
.\mvnw.cmd "-Dtest=PantryServiceTests,PantryToolTests,AgentChatServiceTests" test
.\mvnw.cmd clean test
```

未来四工具合并后的协同方式由 Spring AI `ChatClient` 和模型调度，工具之间不直接互相注入。建议流程：

```text
用户提出晚餐规划需求
  -> get_pantry_items 获取当前库存
  -> 菜谱工具根据人数、忌口、菜品要求和库存推荐菜单
  -> 采购工具计算缺失食材和预计价格
  -> 若超预算，模型再次请求调整菜单并重新估价，最多调整 3 次
  -> 模型展示菜单、采购清单和价格
  -> 用户明确确认
  -> 提醒工具创建买菜和做饭提醒
```

预算循环建议在达到预算后立即停止；连续两次菜单相同也应停止。提醒属于写操作，必须在用户明确确认后调用。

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

字幕视频默认关闭。默认成功消息顺序为：

```text
正在生成语音中，请稍等一下。
  -> MP3 文件卡片（动态短文件名，例如 Java介绍.mp3）
```

设置 `VOICE_REPLY_VIDEO_ENABLED=true` 后，普通语音请求会在 MP3 发送成功后追加“是否生成带字幕视频”的确认。用户精确回复“要”“做”“做吧”“帮我做”后，机器人立即回复“正在生成字幕视频，请稍候。”。复合指令（例如“语音回复我今天杭州天气怎么样，并生成字幕视频”）会直接执行语音和字幕视频两个目标，不再二次确认。两种方式都会复用已经生成的正式 MP3，不会重新调用语音文本模型、TTS 或 MP3 转码。

字幕时间轴根据中文字符、英文单词、连续数字和标点停顿估算；它不是语音识别得到的逐字时间戳。视频固定为竖屏 H.264/AAC MP4（默认 `720x1280`、`25fps`、`yuv420p`）。配置的 classpath 背景不存在时自动使用纯色背景，不会中断生成。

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
ffprobe -version
```

`TTS_VOICE_ID` 使用模型支持的内置音色名，例如 `Cherry`、`Chelsie`。不要把真实 API Key 提交到 GitHub。

当前默认的 `AUDIO_FILE_AND_TEXT` 降级只依赖 FFmpeg。`tools/audio-codec` 下的 Node/silk-wasm 工具仅用于以后重新验证原生 SILK 语音方案，当前正式语音回复不会调用。

### 字幕视频配置

```properties
VOICE_REPLY_VIDEO_ENABLED=false
AUDIO_FFMPEG_COMMAND=ffmpeg
AUDIO_FFPROBE_COMMAND=ffprobe
VOICE_REPLY_VIDEO_CONFIRMATION_TTL=10m
VOICE_REPLY_VIDEO_WIDTH=720
VOICE_REPLY_VIDEO_HEIGHT=1280
VOICE_REPLY_VIDEO_FRAME_RATE=25
VOICE_REPLY_VIDEO_TIMEOUT=60s
VOICE_REPLY_VIDEO_MAX_SIZE=31457280
VOICE_REPLY_VIDEO_BACKGROUND_IMAGE=classpath:/media/voice-video-background.png
VOICE_REPLY_VIDEO_FONT_FAMILY=Microsoft YaHei
VOICE_REPLY_VIDEO_FONT_SIZE=42
VOICE_REPLY_VIDEO_CONCURRENCY=1
VOICE_REPLY_VIDEO_DELIVERY_MODE=AUTO
```

`VOICE_REPLY_VIDEO_DELIVERY_MODE` 支持：

- `NATIVE`：只调用 iLink SDK 2.3.3 的 `sendVideo(String, byte[], String, Integer, String)`，caption 固定为空，使用 SDK 内部保存的最新会话上下文。
- `FILE`：只使用 `sendFile` 发送 MP4 文件卡片，description 固定为空。
- `AUTO`：先尝试原生视频；SDK 抛出发送异常时降级为 MP4 文件卡片。

生成前 FFprobe 会验证正式 MP3，生成后再次验证 MP4 容器、H.264/AAC 流、分辨率、像素格式和音视频时长。临时 MP3、ASS 字幕、背景副本和临时 MP4 会统一清理；校验成功后才写入 `data/media/<日期>/video/<UUID>.mp4`。数据库仅保存 MP3/MP4 相对路径、格式、大小、SHA-256、时长和编码元数据，不保存媒体字节。

Windows 上若命令不可用，应把 FFmpeg 的 `bin` 目录加入 `PATH`，或分别把 `AUDIO_FFMPEG_COMMAND`、`AUDIO_FFPROBE_COMMAND` 设置为可执行文件路径。字幕乱码或缺字时，将 `VOICE_REPLY_VIDEO_FONT_FAMILY` 改为机器上已安装且 FFmpeg/libass 能找到的中文字体。真实微信客户端对原生视频的渲染仍需目标账号人工验证。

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
2. 没命中明确命令时，先检查 `FollowUpConversationService` 中待确认的跨模态建议；“是 / 1 / 2 / 不用”会消费或取消上一条建议。
3. 没有待确认动作时，普通文本进入 `AgentChatService`，由 Spring AI 决定是否调用工具。
4. 语音转写文本也复用这个路由，避免语音链路重复写一套判断。
5. 图片消息本身走图片理解链路；图片附带文字时直接按文字要求执行，纯图片会提出后续建议。
6. 不新增 `WeatherIntentDetector`；天气是否触发 `get_weather` 由模型基于工具定义判断。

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
- 发送纯图片：视觉模型先理解内容并提出后续建议，回复“是”或 `1/2` 后继续分析同一张图片。
- 发送图片并附带“这个报错怎么修”：跳过追问，直接按文字要求分析。
- 发送 `生图：一只橘猫在月球上`：先回复正在生成，稍后发送生成图片。
- 发送普通语音：如果微信提供转写文本，就复用文本路由。
- 发送“评价我下一段唱歌”，再发语音：走音频模型分析。

## 测试

```powershell
.\mvnw.cmd clean test
```

测试环境会关闭微信自动启动和真实模型调用。模型客户端测试使用本地模拟服务，不会消耗真实百炼额度。

当前工作区为 `236` 个测试。提交前至少执行一次完整测试；真实 FFmpeg/FFprobe 转码和微信账号的 MP3、原生视频展示仍需在目标环境人工验证。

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

普通文本 Agent：

```text
AgentChatService
  -> Spring AI ChatClient
  -> @Tool WeatherTool / PantryTool
```

视觉理解抽象：

```text
VisionService
  `-- VisionModelService
```

详细结构图、调用时序、实现边界和队友接入规范见 [`docs/spring-ai-agent-architecture.md`](docs/spring-ai-agent-architecture.md)。后续增加 RecipeTool、GroceryTool、ReminderTool 时使用 Spring AI `@Tool`，不要重新引入手写 Schema、名称分发或模型调用循环。

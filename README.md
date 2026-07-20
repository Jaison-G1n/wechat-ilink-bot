# wechat-ilink-bot

基于微信 iLink SDK 源码和 DeepSeek API 的多轮对话机器人。

## 功能

- 文本消息调用 DeepSeek 并回复模型结果。
- 按微信用户隔离上下文，默认保留最近 10 轮。
- 使用 H2 文件数据库持久化，重启后仍保留历史。
- 图片、语音、视频和文件消息回复固定内容。
- DeepSeek 调用失败时返回稳定提示，不写入残缺历史。
- 图片消息由你在百炼广场启用并配置的视觉模型识别，再交给 DeepSeek 结合上下文回答。
- DeepSeek 自动判断自然语言绘图意图，再调用你配置的百炼图片生成模型。
- 生成结果以微信原生图片消息返回，不是 URL、Base64 或文件附件。

## 环境要求

- Java 21
- Maven 3.9+，也可以使用项目自带的 Maven Wrapper
- DeepSeek API Key

## 配置

最简单的方式是编辑项目根目录的 `.env` 文件：

```properties
DEEPSEEK_API_KEY=你的真实API_KEY
```

`.env` 已加入 `.gitignore`，不会提交到 Git。也可以通过系统环境变量提供 Key，系统环境变量的优先级高于 `.env`。

```powershell
$env:DEEPSEEK_API_KEY='你的 API Key'
```

可选环境变量：

| 名称 | 默认值 | 说明 |
| --- | --- | --- |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` | DeepSeek API 地址 |
| `DEEPSEEK_MODEL` | `deepseek-chat` | 模型名称 |
| `DEEPSEEK_MAX_HISTORY_ROUNDS` | `10` | 每个用户携带的最近对话轮数 |
| `DEEPSEEK_TIMEOUT_SECONDS` | `60` | 单次模型调用超时秒数 |
| `DEEPSEEK_SYSTEM_PROMPT` | 内置中文助手提示词 | 系统提示词 |
| `CONVERSATION_DB_URL` | `jdbc:h2:file:./data/wechat-bot;AUTO_SERVER=TRUE` | H2 JDBC 地址 |
| `BAILIAN_API_KEY` | 无 | 百炼业务空间 API Key |
| `BAILIAN_COMPATIBLE_BASE_URL` | 无 | 业务空间 OpenAI 兼容地址 |
| `BAILIAN_DASHSCOPE_BASE_URL` | 无 | 业务空间 DashScope 地址 |
| `BAILIAN_VISION_MODEL` | 无，必填 | 在百炼广场启用的图片理解模型 ID |
| `BAILIAN_IMAGE_MODEL` | 无，必填 | 在百炼广场启用的图片生成模型 ID |
| `BAILIAN_SPEECH_MODEL` | 无，必填 | 在百炼广场启用的语音识别模型 ID |
| `BAILIAN_TIMEOUT_SECONDS` | `120` | 百炼请求超时秒数 |
| `BAILIAN_MAX_INPUT_VOICE_BYTES` | `10485760` | 输入语音最大字节数 |

## 构建和运行

```powershell
.\mvnw.cmd clean package
java -jar .\target\wechat-ilink-bot-0.0.1-SNAPSHOT.jar
```

启动后终端会输出登录二维码内容。扫码登录后，文本消息进入 DeepSeek，多轮历史默认保存到 `data/wechat-bot.mv.db`。

## 图片工作流

百炼 API 每次请求都要求显式携带 `model`。在模型广场启用模型后，请把页面显示的模型 ID 填入 `.env`：

```properties
BAILIAN_VISION_MODEL=你启用的视觉模型ID
BAILIAN_IMAGE_MODEL=你启用的图片生成模型ID
```

程序不会固定、猜测或自动替换模型，只会透传这两个配置值。

- 用户发送 PNG/JPEG 图片后，机器人下载并在内存中识别；入站原图默认不落盘。
- 用户使用自然语言提出绘图要求，例如“帮我画一张雨夜上海街道”，DeepSeek 会判断为图片生成意图。
- 生成图片保存到 `data/media/generated/yyyy/MM/dd/<uuid>.png` 或 `.jpg`。
- H2 的 `media_asset` 表保存用户、路径、SHA-256、尺寸、提示词和模型，不保存 Base64 或图片 BLOB。
- 图片最终通过 iLink 上传微信 CDN，用户收到微信原生图片气泡。
- 当前限制输入图片不超过 10 MiB，生成图片下载不超过 20 MiB，只接受 PNG/JPEG。

### 意图与系统提示词

DeepSeek 会将请求路由为四类意图，并加载对应系统提示词：

- `GENERAL_CHAT`：普通聊天与知识问答。
- `IMAGE_UNDERSTANDING`：根据视觉模型描述回答图片问题，禁止编造图中细节。
- `IMAGE_GENERATION`：保留绘图主体、风格、构图、比例和限制条件。

### 图片比例

图片生成支持从自然语言识别以下比例：

| 用户表达 | 比例 | 发送给百炼的尺寸 |
| --- | --- | --- |
| 方图、正方形、`1:1` | `1:1` | `1328*1328` |
| 横版、宽屏、`16:9` | `16:9` | `1664*928` |
| 竖版、手机壁纸、`9:16` | `9:16` | `928*1664` |
| `4:3` | `4:3` | `1472*1104` |
| `3:4` | `3:4` | `1104*1472` |

用户没有指定比例时才使用 `1:1`。比例会写入百炼请求的 `parameters.size`。如果你配置的图片模型不支持对应尺寸，百炼会返回错误，此时需要按该模型文档调整 `ImageAspectRatio` 的尺寸映射。

程序会识别任意显式数字比例并自动约分，例如 `1920:1080` 会按 `16:9` 处理。显式比例不在支持列表时不会生成图片，例如用户要求 `2:1`，机器人会回复：

```text
抱歉，当前不支持生成2:1比例的图片。支持的比例有：1:1、16:9、9:16、4:3、3:4，请选择一个比例后再试。
```

本次请求会在提示后结束，不调用图片模型。用户选择受支持的比例后才会生成。

### 图片生成上下文

每次生成成功后，`media_asset` 会保存该用户最近图片的提示词、比例、模型和文件路径。后续可以直接说：

```text
改成16:9横版
换成竖版手机壁纸
把颜色改成蓝色
按上一张再生成一张
```

机器人会复用上一张的绘图提示词，合并本次修改要求并重新生成。这里是基于原提示词重新生成相近图片，不是对上一张图片像素做扩图或局部编辑；像素级编辑需要单独接入图片编辑模型。

## 测试

```powershell
.\mvnw.cmd test
```

测试使用本地模拟 HTTP 服务和临时 H2 数据库，不会调用真实 DeepSeek API，也不需要真实 API Key。

package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Reads the local xiaohongshu-mcp connection settings from the .env file. */
@Data
@ConfigurationProperties(prefix = "xiaohongshu.mcp")
public class XiaohongshuMcpProperties {

    private boolean enabled;
    private String url = "http://localhost:18060/mcp";
    private String mediaDirectory = "./data/xiaohongshu-media";
    private Duration requestTimeout = Duration.ofSeconds(300);
    private String publishToolName = "publish_content";
    private long maxImageBytes = 20 * 1024 * 1024;

    /** 是否由应用自动拉起 xiaohongshu-mcp 进程。 */
    private boolean processEnabled;

    /** xiaohongshu-mcp 可执行文件路径，或 Go 项目目录（目录则用 go run . 启动）。 */
    private String processPath;

    /** 自启动进程需要监听的端口，默认 18060。 */
    private int processPort = 18060;

    /** 自启动后等待端口就绪的超时。 */
    private Duration processStartupTimeout = Duration.ofSeconds(60);

    /** MCP 浏览器是否无头运行；false 时显示浏览器窗口（可见小红书输入/发布过程）。 */
    private boolean processHeadless;

    /** 应用启动时检查小红书登录态，未登录则把二维码推送到微信。 */
    private boolean loginMonitorEnabled;
}

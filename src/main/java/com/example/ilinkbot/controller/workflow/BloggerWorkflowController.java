package com.example.ilinkbot.controller.workflow;

import com.example.ilinkbot.model.publish.ConfirmPublishRequest;
import com.example.ilinkbot.model.publish.PublishFailureRequest;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishOptions;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpPublishService;
import com.example.ilinkbot.service.workflow.BloggerPublishingWorkflowService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.concurrent.Callable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/blogger-workflow")
@CrossOrigin(
        allowedHeaders = {"Content-Type", "X-Bot-User-Id"},
        methods = {RequestMethod.POST, RequestMethod.OPTIONS}
)
public class BloggerWorkflowController {

    private static final String USER_HEADER = "X-Bot-User-Id";

    private final BloggerPublishingWorkflowService workflowService;
    private final XiaohongshuMcpPublishService mcpPublishService;

    @Autowired
    public BloggerWorkflowController(BloggerPublishingWorkflowService workflowService,
            XiaohongshuMcpPublishService mcpPublishService) {
        this.workflowService = workflowService;
        this.mcpPublishService = mcpPublishService;
    }

    /** 保留旧单元测试和旧调用方的构造方式。 */
    public BloggerWorkflowController(BloggerPublishingWorkflowService workflowService) {
        this(workflowService, null);
    }

    @PostMapping("/drafts/{draftId}/publish-session")
    public PublishSessionCreatedResponse createPublishSession(
            @RequestHeader(USER_HEADER) String userId,
            @PathVariable long draftId) {
        return call(() -> workflowService.createPublishSession(userId, draftId));
    }

    @PostMapping("/publish-sessions/{token}/confirmed")
    public PublishSessionStatusResponse confirmPublish(
            @RequestHeader(USER_HEADER) String userId,
            @PathVariable String token,
            @Valid @RequestBody ConfirmPublishRequest request) {
        return call(() -> workflowService.confirmPublish(userId, token, request.postUrl()));
    }

    @PostMapping("/publish-sessions/{token}/failed")
    public PublishSessionStatusResponse reportPublishFailure(
            @RequestHeader(USER_HEADER) String userId,
            @PathVariable String token,
            @Valid @RequestBody PublishFailureRequest request) {
        return call(() -> workflowService.reportPublishFailure(
                userId, token, request.code(), request.message()));
    }

    /** 显式调用小红书 MCP 发布已审核草稿，旧的浏览器插件会话接口保持不变。 */
    @PostMapping("/drafts/{draftId}/publish")
    public XiaohongshuPublishResult publishWithMcp(
            @RequestHeader(USER_HEADER) String userId,
            @PathVariable long draftId,
            @RequestBody(required = false) XiaohongshuPublishOptions options) {
        if (mcpPublishService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "XHS_MCP_DISABLED");
        }
        return call(() -> mcpPublishService.publish(userId, draftId, options));
    }

    private <T> T call(Callable<T> action) {
        try {
            return action.call();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "BLOGGER_WORKFLOW_ERROR");
        }
    }
}

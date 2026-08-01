package com.example.ilinkbot.controller.workflow;

import com.example.ilinkbot.model.blogger.XiaohongshuPublishOptions;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpPublishService;
import java.util.concurrent.Callable;
import lombok.RequiredArgsConstructor;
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

/** MCP 小红书发布接口。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/blogger-workflow")
@CrossOrigin(
        allowedHeaders = {"Content-Type", "X-Bot-User-Id"},
        methods = {RequestMethod.POST, RequestMethod.OPTIONS}
)
public class BloggerWorkflowController {

    private static final String USER_HEADER = "X-Bot-User-Id";

    private final XiaohongshuMcpPublishService mcpPublishService;

    @PostMapping("/drafts/{draftId}/publish")
    public XiaohongshuPublishResult publishWithMcp(
            @RequestHeader(USER_HEADER) String userId,
            @PathVariable long draftId,
            @RequestBody(required = false) XiaohongshuPublishOptions options) {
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

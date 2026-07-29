package com.example.ilinkbot.controller.publish;

import com.example.ilinkbot.model.publish.PublishSessionDraftResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.example.ilinkbot.service.publish.PublishSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/publish-sessions")
@CrossOrigin(
        allowedHeaders = {"Content-Type", "X-Bot-User-Id"},
        methods = {RequestMethod.GET, RequestMethod.POST, RequestMethod.OPTIONS}
)
@RequiredArgsConstructor
public class PublishSessionController {
    private static final String USER_HEADER = "X-Bot-User-Id";
    private final PublishSessionService service;
    @GetMapping("/{token}/draft") public PublishSessionDraftResponse draft(@RequestHeader(USER_HEADER) String userId, @PathVariable String token) { return call(() -> service.getDraft(userId, token)); }
    @PostMapping("/{token}/started") public PublishSessionStatusResponse started(@RequestHeader(USER_HEADER) String userId, @PathVariable String token) { return call(() -> service.markStarted(userId, token)); }
    private <T> T call(java.util.concurrent.Callable<T> action) {
        try { return action.call(); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
        catch (IllegalStateException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage()); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "PUBLISH_SESSION_ERROR"); }
    }
}

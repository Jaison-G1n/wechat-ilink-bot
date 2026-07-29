package com.example.ilinkbot.controller.workflow;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.example.ilinkbot.service.workflow.BloggerPublishingWorkflowService;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BloggerWorkflowControllerTests {

    private final BloggerPublishingWorkflowService workflowService = mock();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new BloggerWorkflowController(workflowService)).build();
    }

    @Test
    void createsLinkedPublishSessionFromDraftId() throws Exception {
        when(workflowService.createPublishSession("ilink-user", 42L))
                .thenReturn(new PublishSessionCreatedResponse(
                        "opaque-token", OffsetDateTime.parse("2026-07-29T15:20:00+08:00")));

        mockMvc.perform(post("/api/blogger-workflow/drafts/42/publish-session")
                        .header("X-Bot-User-Id", "ilink-user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("opaque-token"));

        verify(workflowService).createPublishSession("ilink-user", 42L);
    }

    @Test
    void confirmsPublishThroughWorkflow() throws Exception {
        when(workflowService.confirmPublish(
                "ilink-user", "opaque-token", "https://xiaohongshu.com/post/1"))
                .thenReturn(new PublishSessionStatusResponse(PublishSessionStatus.CONFIRMED));

        mockMvc.perform(post("/api/blogger-workflow/publish-sessions/opaque-token/confirmed")
                        .header("X-Bot-User-Id", "ilink-user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postUrl\":\"https://xiaohongshu.com/post/1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        verify(workflowService).confirmPublish(
                "ilink-user", "opaque-token", "https://xiaohongshu.com/post/1");
    }

    @Test
    void reportsPublishFailureThroughWorkflow() throws Exception {
        when(workflowService.reportPublishFailure(
                "ilink-user", "opaque-token", "PAGE_CHANGED", "selector missing"))
                .thenReturn(new PublishSessionStatusResponse(PublishSessionStatus.FAILED));

        mockMvc.perform(post("/api/blogger-workflow/publish-sessions/opaque-token/failed")
                        .header("X-Bot-User-Id", "ilink-user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PAGE_CHANGED\",\"message\":\"selector missing\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        verify(workflowService).reportPublishFailure(
                "ilink-user", "opaque-token", "PAGE_CHANGED", "selector missing");
    }
}

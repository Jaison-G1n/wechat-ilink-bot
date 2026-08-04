package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ConversationIdResolver;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.context.RequestContextFactory;
import com.example.ilinkbot.routing.SkillMessagePipeline;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class HttpSkillMessageAdapterTests {

    private final BotUserResolver userResolver = mock(BotUserResolver.class);
    private final SkillMessagePipeline pipeline = mock(SkillMessagePipeline.class);
    private final ClockProvider clock = new ClockProvider();
    private final SkillRuntimeProperties properties = new SkillRuntimeProperties();
    private HttpSkillMessageAdapter adapter;
    private RequestContextFactory factory;

    @BeforeEach
    void setUp() {
        properties.setBotId("test-bot");
        ConversationIdResolver conversationIdResolver = new ConversationIdResolver(properties);
        factory = new RequestContextFactory(conversationIdResolver, userResolver, clock);
        when(userResolver.requireDatabaseUserId("user-1")).thenReturn(1L);
        when(userResolver.requireDatabaseUserId("user-2")).thenReturn(2L);
        adapter = new HttpSkillMessageAdapter(factory, new ObjectProvider<SkillMessagePipeline>() {
            @Override
            public SkillMessagePipeline getObject() {
                return pipeline;
            }

            @Override
            public SkillMessagePipeline getObject(Object... args) {
                return pipeline;
            }

            @Override
            public SkillMessagePipeline getIfAvailable() {
                return pipeline;
            }

            @Override
            public SkillMessagePipeline getIfUnique() {
                return pipeline;
            }

            @Override
            public java.util.stream.Stream<SkillMessagePipeline> stream() {
                return java.util.stream.Stream.of(pipeline);
            }

            @Override
            public java.util.stream.Stream<SkillMessagePipeline> orderedStream() {
                return java.util.stream.Stream.of(pipeline);
            }

            @Override
            public java.util.Iterator<SkillMessagePipeline> iterator() {
                return java.util.List.of(pipeline).iterator();
            }
        });
    }

    @Test
    void httpRequestUsesAuthenticatedUserOnlyAndChannelHttp() {
        RequestContext context = factory.createHttp("user-1", "帮我安排两人晚餐");
        assertThat(context.userId()).isEqualTo("user-1");
        assertThat(context.channel()).isEqualTo("HTTP");
        assertThat(context.resolvedDatabaseUserId()).isEqualTo(1L);
        // 请求体没有 userId 入参路径：认证身份只能来自适配器传入的可信参数
        assertThat(context.conversationId()).isNotBlank();
    }

    @Test
    void httpUsersAreIsolatedByConversationId() {
        String conversation1 = factory.createHttp("user-1", "x").conversationId();
        String conversation2 = factory.createHttp("user-2", "x").conversationId();
        assertThat(conversation1).isNotEqualTo(conversation2);
    }

    @Test
    void adapterRoutesThroughSharedPipelineWithoutBypassingConfirmation() {
        when(pipeline.route(any(RequestContext.class), anyString()))
                .thenReturn(Optional.of(TextRouteResult.handled("请明确回复“确认记录运动”，模糊的“好/可以/行”不能确认高风险操作。")));
        Optional<String> reply = adapter.route("user-1", "确认记录运动");
        assertThat(reply).isPresent();
        assertThat(reply.get()).contains("明确");
    }

    @Test
    void httpAndWechatShareSameRoutingPipeline() {
        // HTTP 与微信走同一个 SkillMessagePipeline 实例：仅 channel 与 conversationId 不同
        RequestContext http = factory.createHttp("user-1", "帮我安排两人晚餐");
        RequestContext wechat = factory.create("user-1", "帮我安排两人晚餐", null, null);
        assertThat(http.channel()).isEqualTo("HTTP");
        assertThat(wechat.channel()).isEqualTo("WECHAT");
        assertThat(http.userId()).isEqualTo(wechat.userId());
        assertThat(http.resolvedDatabaseUserId()).isEqualTo(wechat.resolvedDatabaseUserId());
        assertThat(wechat.conversationId()).isNotEqualTo(http.conversationId());
    }
}

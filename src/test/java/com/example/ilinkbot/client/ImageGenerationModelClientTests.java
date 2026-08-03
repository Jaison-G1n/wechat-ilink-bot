package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ImageGenerationModelClientTests {

    private final ImageGenerationModelClient client =
            new ImageGenerationModelClient(new ObjectMapper());

    @Test
    void retriesOnlyTransientFailures() {
        assertThat(client.isRetryable(ImageGenerationModelClient.ERROR_RATE_LIMITED)).isTrue();
        assertThat(client.isRetryable(ImageGenerationModelClient.ERROR_SERVER)).isTrue();
        assertThat(client.isRetryable(ImageGenerationModelClient.ERROR_TIMEOUT)).isFalse();
        assertThat(client.isRetryable(ImageGenerationModelClient.ERROR_BAD_REQUEST)).isFalse();
        assertThat(client.isRetryable(ImageGenerationModelClient.ERROR_AUTH)).isFalse();
        assertThat(client.isRetryable("")).isFalse();
    }

    @Test
    void backoffEscalatesThenStaysBounded() {
        assertThat(client.backoffMillis(1)).isEqualTo(2_000L);
        assertThat(client.backoffMillis(2)).isEqualTo(4_000L);
        assertThat(client.backoffMillis(3)).isEqualTo(4_000L);
    }
}

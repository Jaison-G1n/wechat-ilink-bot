package com.example.ilinkbot.service.publish;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PublishSessionTokenServiceTests {
    private final PublishSessionTokenService service = new PublishSessionTokenService();

    @Test
    void createsOpaqueTokensAndStableHashes() {
        String first = service.createToken();
        String second = service.createToken();
        assertThat(first).isNotBlank().doesNotContain("/").doesNotContain("+");
        assertThat(second).isNotEqualTo(first);
        assertThat(service.hash(first)).hasSize(64).isNotEqualTo(first);
        assertThat(service.hash(first)).isEqualTo(service.hash(first));
    }
}

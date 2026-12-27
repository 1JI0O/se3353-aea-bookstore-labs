package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeepSeekClientTest {

    @Test
    void rejectsProModel() {
        assertThatThrownBy(() -> new DeepSeekClient(
                new ObjectMapper(),
                "https://api.deepseek.com",
                "test-key",
                "",
                "deepseek-v4-pro",
                10,
                45
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("只允许使用 flash 模型");
    }

    @Test
    void rejectsNonFlashModel() {
        assertThatThrownBy(() -> new DeepSeekClient(
                new ObjectMapper(),
                "https://api.deepseek.com",
                "test-key",
                "",
                "deepseek-chat",
                10,
                45
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("只允许使用 flash 模型");
    }
}

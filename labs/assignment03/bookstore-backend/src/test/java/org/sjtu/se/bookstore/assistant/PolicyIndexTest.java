package org.sjtu.se.bookstore.assistant;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ByteArrayResource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PolicyIndexTest {

    @Test
    void loadsChunksEmbedsAndRetrievesSealedBookPolicy() {
        PolicyIndex index = new PolicyIndex(new ClassPathResource("policy/store-policy.txt"));
        assertThat(index.chunkCount()).isGreaterThanOrEqualTo(5);
        assertThat(index.dimensions()).isEqualTo(2048);
        assertThat(index.chunks()).extracting("id").doesNotHaveDuplicates();
        assertThat(index.search("不喜欢这本书，拆了塑封还能无理由退货吗？", 2))
                .isNotEmpty().first().satisfies(match -> {
                    assertThat(match.section()).contains("拆封");
                    assertThat(match.text()).contains("不支持无理由退货");
                    assertThat(match.score()).isPositive();
                    assertThat(match.source()).isEqualTo("store-policy.txt");
                });
        assertThat(index.search("会员积分怎么获得？", 1)).first()
                .satisfies(match -> assertThat(match.text()).contains("积分"));
    }

    @Test
    void emptyPolicyFailsFastInsteadOfServingNoEvidence() {
        assertThatThrownBy(() -> new PolicyIndex(new ByteArrayResource("# 标题".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(IllegalStateException.class);
    }
}

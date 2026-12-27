package org.sjtu.se.bookstore.vector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sjtu.se.bookstore.config.MilvusProperties;
import org.sjtu.se.bookstore.dto.SemanticSearchResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.service.impl.SemanticSearchServiceImpl;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SemanticSearchServiceTest {

    @Mock
    private BookRepository bookRepository;

    @Mock
    private EmbeddingClient embeddingClient;

    @Mock
    private MilvusVectorStore milvusVectorStore;

    private SemanticSearchServiceImpl service;

    @BeforeEach
    void setUp() {
        MilvusProperties props = new MilvusProperties();
        props.setCollection("book_vectors");
        props.setMetricType("COSINE");
        service = new SemanticSearchServiceImpl(bookRepository, embeddingClient, milvusVectorStore, props);
    }

    @Test
    void buildSemanticTextConcatenatesTitleAuthorCategoryAndDescription() {
        Book book = sampleBook(4L, "三体", "刘慈欣", "科幻小说", "49.00", "讲述人类文明与外星文明的接触与冲突");
        String text = service.buildSemanticText(book);
        assertThat(text)
                .contains("书名：三体")
                .contains("作者：刘慈欣")
                .contains("分类：科幻小说")
                .contains("简介：讲述人类文明与外星文明的接触与冲突");
    }

    @Test
    void buildFilterExpressionCombinesCategoryAndPriceBoundsSafely() {
        assertThat(service.buildFilterExpression(null, null, null)).isEmpty();
        assertThat(service.buildFilterExpression("计算机科学", null, new BigDecimal("100.00")))
                .isEqualTo("category == \"计算机科学\" and price <= 100");
        assertThat(service.buildFilterExpression("科幻\"经典", new BigDecimal("20"), new BigDecimal("80.50")))
                .isEqualTo("category == \"科幻\\\"经典\" and price >= 20 and price <= 80.5");
    }

    @Test
    void searchEmbedsQueryCallsMilvusWithFilterAndEnrichesFromMySqlInRankOrder() {
        float[] vec = new float[]{0.1f, 0.2f, 0.3f};
        when(embeddingClient.embed("分布式系统底层原理")).thenReturn(vec);
        when(embeddingClient.getProvider()).thenReturn("ollama");
        when(embeddingClient.getModelName()).thenReturn("bge-m3");

        when(milvusVectorStore.search(vec, 3, "category == \"计算机科学\" and price <= 130")).thenReturn(List.of(
                new VectorSearchHit(7L, "数据密集型应用系统设计", "Martin Kleppmann", "计算机科学", 128.0, 0.81234),
                new VectorSearchHit(6L, "架构整洁之道", "Robert C. Martin", "计算机科学", 79.0, 0.65432)
        ));

        Book b6 = sampleBook(6L, "架构整洁之道", "Robert C. Martin", "计算机科学", "79.00", "软件架构原则");
        Book b7 = sampleBook(7L, "数据密集型应用系统设计", "Martin Kleppmann", "计算机科学", "128.00", "存储引擎、复制与分片机制");
        when(bookRepository.findAllById(List.of(7L, 6L))).thenReturn(List.of(b6, b7));

        SemanticSearchResponse resp = service.search("分布式系统底层原理", 3, "计算机科学", null, new BigDecimal("130"));

        verify(embeddingClient).embed("分布式系统底层原理");
        verify(milvusVectorStore).search(vec, 3, "category == \"计算机科学\" and price <= 130");
        assertThat(resp.totalHits()).isEqualTo(2);
        assertThat(resp.embeddingDimension()).isEqualTo(3);
        assertThat(resp.metricType()).isEqualTo("COSINE");
        assertThat(resp.items()).extracting("id").containsExactly(7L, 6L);
        assertThat(resp.items().get(0).score()).isEqualTo(0.8123);
        assertThat(resp.items().get(0).matchPercent()).isEqualTo(81.2);
        assertThat(resp.items().get(0).literalMatch()).isFalse();
    }

    @Test
    void searchRejectsInvalidParameters() {
        assertThatThrownBy(() -> service.search("   ", 5, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("科幻", 0, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("科幻", 5, null, new BigDecimal("100"), new BigDecimal("50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("科幻", 5, null, new BigDecimal("-1"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Book sampleBook(Long id, String title, String author, String category, String price, String desc) {
        Book book = new Book();
        book.setId(id);
        book.setTitle(title);
        book.setAuthor(author);
        book.setCategory(category);
        book.setPrice(new BigDecimal(price));
        book.setStock(50);
        book.setDescription(desc);
        return book;
    }
}

package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GuideToolServiceTest {

    private final ObjectMapper json = new ObjectMapper();
    private final BookRepository books = mock(BookRepository.class);
    private final GuideToolService tools = new GuideToolService(
            books, new PolicyIndex(new ClassPathResource("policy/store-policy.txt")), json);

    @Test
    void searchesActualCatalogAndDoesNotInventUnmatchedBooks() {
        Book book = new Book();
        book.setId(7L);
        book.setTitle("微服务设计（演示书目）");
        book.setIsbn("9780000000019");
        book.setPrice(new BigDecimal("69.00"));
        book.setStock(16);
        book.setDescription("微服务架构与分布式系统实践");
        when(books.findAllBooks()).thenReturn(List.of(book));

        JsonNode hit = tools.execute("search_book_catalog", json.createObjectNode().put("query", "微服务"));
        assertThat(hit.path("books").size()).isEqualTo(1);
        assertThat(hit.path("books").get(0).path("stock").asInt()).isEqualTo(16);
        assertThat(tools.execute("search_book_catalog", json.createObjectNode().put("query", "恐龙"))
                .path("books").isEmpty()).isTrue();
    }

    @Test
    void retrievesPolicyEvidenceAndRejectsInvalidQuery() {
        JsonNode result = tools.execute("query_store_policy",
                json.createObjectNode().put("query", "塑封拆了还能退货吗"));
        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.path("matches").get(0).path("text").asText()).contains("拆开塑封");
        assertThat(tools.execute("query_store_policy", json.createObjectNode()).path("errorCode").asText())
                .isEqualTo("INVALID_QUERY");
    }
}

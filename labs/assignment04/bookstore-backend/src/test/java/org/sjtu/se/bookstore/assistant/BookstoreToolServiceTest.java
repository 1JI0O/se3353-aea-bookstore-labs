package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BookstoreToolServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private BookRepository bookRepository;
    private BookstoreToolService toolService;

    @BeforeEach
    void setUp() {
        bookRepository = mock(BookRepository.class);
        toolService = new BookstoreToolService(bookRepository, objectMapper);
    }

    @Test
    void checkInventoryUsesNormalizedIsbnAndDatabaseStock() {
        Book book = new Book();
        book.setTitle("三体");
        book.setIsbn("9787536692930");
        book.setStock(88);
        book.setPrice(new BigDecimal("49.00"));
        when(bookRepository.findByIsbn("9787536692930")).thenReturn(Optional.of(book));

        JsonNode result = toolService.execute(
                "check_inventory",
                objectMapper.createObjectNode().put("isbn", "978-7-5366-9293-0")
        );

        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.path("title").asText()).isEqualTo("三体");
        assertThat(result.path("stock").asInt()).isEqualTo(88);
        assertThat(result.path("source").asText()).isEqualTo("bookstore_mysql");
    }

    @Test
    void invalidIsbnReturnsCorrectableError() {
        JsonNode result = toolService.execute(
                "check_inventory",
                objectMapper.createObjectNode().put("isbn", "12345")
        );

        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.path("errorCode").asText()).isEqualTo("INVALID_ISBN");
        assertThat(result.path("suggestedAction").asText()).contains("更正 ISBN");
    }

    @Test
    void reservedIsbnSimulatesCompetitorTimeout() {
        JsonNode result = toolService.execute(
                "get_competitor_price",
                objectMapper.createObjectNode().put("isbn", BookstoreToolService.TIMEOUT_TEST_ISBN)
        );

        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.path("errorCode").asText()).isEqualTo("COMPETITOR_TIMEOUT");
        assertThat(result.path("retryable").asBoolean()).isTrue();
    }

    @Test
    void competitorPriceIsStableAndMarkedAsSimulated() {
        Book book = new Book();
        book.setTitle("算法导论");
        book.setPrice(new BigDecimal("129.00"));
        when(bookRepository.findByIsbn("9787111187776")).thenReturn(Optional.of(book));

        JsonNode first = toolService.execute(
                "get_competitor_price",
                objectMapper.createObjectNode().put("isbn", "9787111187776")
        );
        JsonNode second = toolService.execute(
                "get_competitor_price",
                objectMapper.createObjectNode().put("isbn", "9787111187776")
        );

        assertThat(first.path("success").asBoolean()).isTrue();
        assertThat(first.path("simulated").asBoolean()).isTrue();
        assertThat(first.path("price").decimalValue()).isEqualByComparingTo(second.path("price").decimalValue());
    }
}

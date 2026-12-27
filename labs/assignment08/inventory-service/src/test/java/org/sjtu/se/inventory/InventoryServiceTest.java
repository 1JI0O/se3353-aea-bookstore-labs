package org.sjtu.se.inventory;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final InventoryService service = new InventoryService(jdbc);

    @Test
    @SuppressWarnings("unchecked")
    void categoryAndPriceFilterIsWrittenForTheCompositeIndexAndOrdersByIndexColumns() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(2569L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        var page = service.page(new InventoryService.BookQuery(" 计算机科学 ", new BigDecimal("50"), new BigDecimal("100"), null, 3, 20));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), args.capture());
        assertEquals("SELECT id,title,author,isbn,price,cover,category,publisher,stock,description FROM books"
                + " WHERE 1=1 AND category = ? AND price >= ? AND price <= ? ORDER BY price, id LIMIT ? OFFSET ?", sql.getValue());
        assertArrayEquals(new Object[]{"计算机科学", new BigDecimal("50"), new BigDecimal("100"), 20, 40L}, args.getValue());
        assertEquals(2569L, page.total());
    }

    @Test
    void invalidPagingAndRangesAreRejectedBeforeQuerying() {
        assertThrows(IllegalArgumentException.class, () -> new InventoryService.BookQuery(null, null, null, null, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new InventoryService.BookQuery(null, null, null, null, 1, 101));
        assertThrows(IllegalArgumentException.class,
                () -> new InventoryService.BookQuery(null, new BigDecimal("100"), new BigDecimal("50"), null, 1, 20));
    }

    @Test
    @SuppressWarnings("unchecked")
    void keywordWildcardsAreEscaped() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        service.page(new InventoryService.BookQuery(null, null, null, "100%_C++", 1, 10));

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(anyString(), eq(Long.class), args.capture());
        assertArrayEquals(new Object[]{"%100\\%\\_C++%"}, args.getValue());
    }
}

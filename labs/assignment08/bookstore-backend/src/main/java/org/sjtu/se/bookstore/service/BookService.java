package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.BookQuery;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.PageResponse;
import org.sjtu.se.bookstore.entity.Book;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface BookService {

    PageResponse<Book> getBooks(BookQuery query);

    List<String> getCategories();

    List<Map<String, Object>> explainCategoryPriceQuery(String category, BigDecimal minPrice, BigDecimal maxPrice);

    Optional<Book> getBookById(Long id);

    Book createBook(BookRequest request);

    Book updateBook(Long id, BookRequest request);

    void deleteBook(Long id);
}

package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.cache.CacheUnavailableException;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.BookQuery;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.BookResponse;
import org.sjtu.se.bookstore.dto.PageResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.service.BookService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1", "/api"})
public class BookController {

    private final BookService bookService;

    public BookController(BookService bookService) {
        this.bookService = bookService;
    }

    /** Server-side paging: the catalog holds 100k books, so the full list is never returned. */
    @GetMapping("/books")
    public PageResponse<BookResponse> getBooks(@RequestParam(required = false) String category,
                                               @RequestParam(required = false) BigDecimal minPrice,
                                               @RequestParam(required = false) BigDecimal maxPrice,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        PageResponse<Book> books = bookService.getBooks(new BookQuery(category, minPrice, maxPrice, keyword, page, size));
        return new PageResponse<>(books.content().stream().map(BookResponse::from).toList(),
                books.total(), books.page(), books.size());
    }

    // Not under /books/: that prefix is the Sentinel-limited detail resource.
    @GetMapping("/book-categories")
    public List<String> getCategories() {
        return bookService.getCategories();
    }

    @GetMapping("/admin/db/books-explain")
    public List<Map<String, Object>> explainCategoryPriceQuery(
            @RequestParam(defaultValue = "计算机科学") String category,
            @RequestParam(defaultValue = "50") BigDecimal minPrice,
            @RequestParam(defaultValue = "100") BigDecimal maxPrice) {
        return bookService.explainCategoryPriceQuery(category, minPrice, maxPrice);
    }

    @GetMapping({"/books/{id}", "/book/{id}"})
    public ResponseEntity<BookResponse> getBook(@PathVariable Long id) {
        return bookService.getBookById(id)
                .map(BookResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/admin/books")
    public BookResponse createBook(@RequestBody BookRequest request) {
        return BookResponse.from(bookService.createBook(request));
    }

    @PutMapping("/admin/books/{id}")
    public BookResponse updateBook(@PathVariable Long id, @RequestBody BookRequest request) {
        return BookResponse.from(bookService.updateBook(id, request));
    }

    @DeleteMapping("/admin/books/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable Long id) {
        bookService.deleteBook(id);
        return ApiResponse.ok("删除成功", null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler(CacheUnavailableException.class)
    public ResponseEntity<ApiResponse<Void>> handleCacheUnavailable(RuntimeException exception) {
        return ResponseEntity.status(503).header("Retry-After", "1")
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

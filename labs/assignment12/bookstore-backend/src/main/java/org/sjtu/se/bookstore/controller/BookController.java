package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.cache.CacheUnavailableException;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.BookResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.service.BookService;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1", "/api"})
public class BookController {

    private final BookService bookService;
    private final BookDetailCache bookDetailCache;

    @Value("${bookstore.query-delay-ms:0}")
    private long queryDelayMs;

    public BookController(BookService bookService, BookDetailCache bookDetailCache) {
        this.bookService = bookService;
        this.bookDetailCache = bookDetailCache;
    }

    @GetMapping("/books")
    public List<BookResponse> getBooks() {
        return bookService.getAllBooks().stream()
                .map(BookResponse::from)
                .toList();
    }

    @GetMapping({"/books/{id}", "/book/{id}"})
    public ResponseEntity<BookResponse> getBook(@PathVariable Long id) throws InterruptedException {
        if (queryDelayMs > 0) {
            Thread.sleep(queryDelayMs);
        }
        BookDetailCache.LookupResult result = bookDetailCache.get(id, () -> bookService.getBookById(id));
        return result.book()
                .map(BookResponse::from)
                .map(body -> ResponseEntity.ok()
                        .header("X-Cache-Status", result.cacheStatus())
                        .header("X-Cache-Key", BookDetailCache.key(id))
                        .body(body))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .header("X-Cache-Status", result.cacheStatus())
                        .build());
    }

    @GetMapping("/cache/stats")
    public Map<String, Object> cacheStats() {
        return Map.of(
                "enabled", bookDetailCache.isEnabled(),
                "prefix", BookDetailCache.PREFIX,
                "stats", bookDetailCache.stats()
        );
    }

    @PostMapping("/admin/books")
    public BookResponse createBook(@RequestBody BookRequest request) {
        Book created = bookService.createBook(request);
        bookDetailCache.evictAfterWrite(created.getId());
        return BookResponse.from(created);
    }

    @PutMapping("/admin/books/{id}")
    public BookResponse updateBook(@PathVariable Long id, @RequestBody BookRequest request) {
        Book updated = bookService.updateBook(id, request);
        bookDetailCache.evictAfterWrite(id);
        return BookResponse.from(updated);
    }

    @DeleteMapping("/admin/books/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable Long id) {
        bookService.deleteBook(id);
        bookDetailCache.evictAfterWrite(id);
        return ApiResponse.ok("删除成功", null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }

    @ExceptionHandler(CacheUnavailableException.class)
    public ResponseEntity<ApiResponse<Void>> handleCacheUnavailable(CacheUnavailableException exception) {
        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

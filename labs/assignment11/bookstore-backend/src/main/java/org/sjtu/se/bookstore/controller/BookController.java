package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.BookResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.service.BookService;
import org.sjtu.se.bookstore.service.SemanticSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

@RestController
@RequestMapping({"/api/v1", "/api"})
public class BookController {

    private static final Logger log = LoggerFactory.getLogger(BookController.class);

    private final BookService bookService;
    private final SemanticSearchService semanticSearchService;
    @Value("${bookstore.query-delay-ms:200}")
    private long queryDelayMs;

    public BookController(BookService bookService, SemanticSearchService semanticSearchService) {
        this.bookService = bookService;
        this.semanticSearchService = semanticSearchService;
    }

    @GetMapping("/books")
    public List<BookResponse> getBooks() {
        return bookService.getAllBooks().stream()
                .map(BookResponse::from)
                .toList();
    }

    @GetMapping({"/books/{id}", "/book/{id}"})
    public ResponseEntity<BookResponse> getBook(@PathVariable Long id) throws InterruptedException {
        Thread.sleep(Math.max(0, queryDelayMs));
        return bookService.getBookById(id)
                .map(BookResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/admin/books")
    public BookResponse createBook(@RequestBody BookRequest request) {
        Book created = bookService.createBook(request);
        syncVectorBookBestEffort(created);
        return BookResponse.from(created);
    }

    @PutMapping("/admin/books/{id}")
    public BookResponse updateBook(@PathVariable Long id, @RequestBody BookRequest request) {
        Book updated = bookService.updateBook(id, request);
        syncVectorBookBestEffort(updated);
        return BookResponse.from(updated);
    }

    @DeleteMapping("/admin/books/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable Long id) {
        bookService.deleteBook(id);
        deleteVectorBookBestEffort(id);
        return ApiResponse.ok("删除成功", null);
    }

    private void syncVectorBookBestEffort(Book book) {
        try {
            semanticSearchService.syncBook(book);
        } catch (RuntimeException exception) {
            log.warn("Book {} saved in MySQL, but syncing vector into Milvus failed: {}",
                    book.getId(), exception.getMessage());
        }
    }

    private void deleteVectorBookBestEffort(Long bookId) {
        try {
            semanticSearchService.deleteBookVector(bookId);
        } catch (RuntimeException exception) {
            log.warn("Book {} deleted in MySQL, but removing vector from Milvus failed: {}",
                    bookId, exception.getMessage());
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

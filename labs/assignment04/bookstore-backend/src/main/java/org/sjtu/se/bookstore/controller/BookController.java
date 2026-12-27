package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.BookResponse;
import org.sjtu.se.bookstore.service.BookService;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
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

    private final BookService bookService;
    @Value("${bookstore.query-delay-ms:200}")
    private long queryDelayMs;

    public BookController(BookService bookService) {
        this.bookService = bookService;
    }

    @GetMapping("/books")
    public List<BookResponse> getBooks() {
        return bookService.getAllBooks().stream()
                .map(BookResponse::from)
                .toList();
    }

    @GetMapping({"/books/{id}", "/book/{id}"})
    public ResponseEntity<BookResponse> getBook(@PathVariable Long id) throws InterruptedException {
        // Blocking I/O on the actual HTTP request's virtual thread.
        Thread.sleep(Math.max(0, queryDelayMs));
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
}

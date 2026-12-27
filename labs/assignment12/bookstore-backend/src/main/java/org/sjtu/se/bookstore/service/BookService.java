package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.entity.Book;

import java.util.List;
import java.util.Optional;

public interface BookService {

    List<Book> getAllBooks();

    Optional<Book> getBookById(Long id);

    Book createBook(BookRequest request);

    Book updateBook(Long id, BookRequest request);

    void deleteBook(Long id);
}

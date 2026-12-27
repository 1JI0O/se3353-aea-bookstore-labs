package org.sjtu.se.bookstore.repository;

import org.sjtu.se.bookstore.entity.Book;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BookRepository extends JpaRepository<Book, Long> {

    @Query("select b from Book b order by b.id")
    List<Book> findAllBooks();

    List<Book> findByTitleContainingIgnoreCaseOrderById(String title);

    Optional<Book> findByIsbn(String isbn);

    @Modifying
    @Query("update Book b set b.stock = b.stock - :quantity where b.id = :bookId and b.stock >= :quantity")
    int decreaseStock(@Param("bookId") Long bookId, @Param("quantity") Integer quantity);

    @Modifying
    @Query("update Book b set b.stock = b.stock + :quantity where b.id = :bookId")
    int increaseStock(@Param("bookId") Long bookId, @Param("quantity") Integer quantity);
}

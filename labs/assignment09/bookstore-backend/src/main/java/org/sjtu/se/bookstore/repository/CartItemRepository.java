package org.sjtu.se.bookstore.repository;

import org.sjtu.se.bookstore.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    List<CartItem> findByCartIdOrderById(Long cartId);

    Optional<CartItem> findByCartIdAndBookId(Long cartId, Long bookId);

    void deleteByIdAndCartId(Long id, Long cartId);

    boolean existsByBookId(Long bookId);
}

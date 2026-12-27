package org.sjtu.se.bookstore.repository;

import org.sjtu.se.bookstore.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    List<OrderItem> findByOrderIdOrderById(Long orderId);

    boolean existsByBookId(Long bookId);

    @Query("""
            select i.bookId, i.title, i.author, sum(i.quantity), sum(i.subtotal)
            from OrderItem i
            join Order o on o.id = i.orderId
            where o.status <> 'cancelled'
              and (:userId is null or o.userId = :userId)
              and (:startAt is null or o.createdAt >= :startAt)
              and (:endAt is null or o.createdAt <= :endAt)
            group by i.bookId, i.title, i.author
            order by sum(i.quantity) desc, sum(i.subtotal) desc
            """)
    List<Object[]> aggregateBookSales(@Param("userId") Long userId,
                                      @Param("startAt") LocalDateTime startAt,
                                      @Param("endAt") LocalDateTime endAt);

    @Query("""
            select o.userId, u.username, sum(i.quantity), sum(i.subtotal)
            from OrderItem i
            join Order o on o.id = i.orderId
            join User u on u.id = o.userId
            where o.status <> 'cancelled'
              and (:startAt is null or o.createdAt >= :startAt)
              and (:endAt is null or o.createdAt <= :endAt)
            group by o.userId, u.username
            order by sum(i.subtotal) desc, sum(i.quantity) desc
            """)
    List<Object[]> aggregateUserSpending(@Param("startAt") LocalDateTime startAt,
                                         @Param("endAt") LocalDateTime endAt);
}

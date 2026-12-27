package org.sjtu.se.bookstore.repository;

import org.sjtu.se.bookstore.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    java.util.Optional<Order> findByIdForUpdate(@Param("id") Long id);

    List<Order> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    List<Order> findAllByOrderByCreatedAtDescIdDesc();

    @Query("""
            select distinct o from Order o
            join OrderItem i on i.orderId = o.id
            where (:userId is null or o.userId = :userId)
              and (:startAt is null or o.createdAt >= :startAt)
              and (:endAt is null or o.createdAt <= :endAt)
              and (:bookTitle is null or lower(i.title) like lower(concat('%', :bookTitle, '%')))
            order by o.createdAt desc, o.id desc
            """)
    List<Order> searchOrders(@Param("userId") Long userId,
                             @Param("startAt") LocalDateTime startAt,
                             @Param("endAt") LocalDateTime endAt,
                             @Param("bookTitle") String bookTitle);
}

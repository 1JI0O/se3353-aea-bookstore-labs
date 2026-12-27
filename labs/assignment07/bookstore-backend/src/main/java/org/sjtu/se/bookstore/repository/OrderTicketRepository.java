package org.sjtu.se.bookstore.repository;

import jakarta.persistence.LockModeType;
import org.sjtu.se.bookstore.entity.OrderTicket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderTicketRepository extends JpaRepository<OrderTicket, String> {

    /** Row lock so a redelivered Kafka message cannot create the same order twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from OrderTicket t where t.id = :id")
    Optional<OrderTicket> findByIdForUpdate(@Param("id") String id);
}

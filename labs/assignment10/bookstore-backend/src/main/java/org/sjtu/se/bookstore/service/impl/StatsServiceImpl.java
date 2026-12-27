package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.BookSalesStatsResponse;
import org.sjtu.se.bookstore.dto.UserSpendingStatsResponse;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.service.StatsService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class StatsServiceImpl implements StatsService {

    private final OrderItemRepository orderItemRepository;

    public StatsServiceImpl(OrderItemRepository orderItemRepository) {
        this.orderItemRepository = orderItemRepository;
    }

    @Override
    public List<BookSalesStatsResponse> getBookSales(Long userId, LocalDateTime startAt, LocalDateTime endAt) {
        return orderItemRepository.aggregateBookSales(userId, startAt, endAt).stream()
                .map(row -> new BookSalesStatsResponse(
                        (Long) row[0],
                        (String) row[1],
                        (String) row[2],
                        ((Number) row[3]).longValue(),
                        toBigDecimal(row[4])
                ))
                .toList();
    }

    @Override
    public List<UserSpendingStatsResponse> getUserSpending(LocalDateTime startAt, LocalDateTime endAt) {
        return orderItemRepository.aggregateUserSpending(startAt, endAt).stream()
                .map(row -> new UserSpendingStatsResponse(
                        (Long) row[0],
                        (String) row[1],
                        ((Number) row[2]).longValue(),
                        toBigDecimal(row[3])
                ))
                .toList();
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return BigDecimal.ZERO;
    }
}

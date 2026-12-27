package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.BookSalesStatsResponse;
import org.sjtu.se.bookstore.dto.UserSpendingStatsResponse;

import java.time.LocalDateTime;
import java.util.List;

public interface StatsService {

    List<BookSalesStatsResponse> getBookSales(Long userId, LocalDateTime startAt, LocalDateTime endAt);

    List<UserSpendingStatsResponse> getUserSpending(LocalDateTime startAt, LocalDateTime endAt);
}

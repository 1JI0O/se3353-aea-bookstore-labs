package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.BookSalesStatsResponse;
import org.sjtu.se.bookstore.dto.UserSpendingStatsResponse;
import org.sjtu.se.bookstore.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/admin/stats/books")
    public List<BookSalesStatsResponse> getBookSales(@RequestParam(required = false) LocalDateTime startAt,
                                                     @RequestParam(required = false) LocalDateTime endAt) {
        return statsService.getBookSales(null, startAt, endAt);
    }

    @GetMapping("/admin/stats/users")
    public List<UserSpendingStatsResponse> getUserSpending(@RequestParam(required = false) LocalDateTime startAt,
                                                           @RequestParam(required = false) LocalDateTime endAt) {
        return statsService.getUserSpending(startAt, endAt);
    }

    @GetMapping("/users/{userId}/stats/books")
    public List<BookSalesStatsResponse> getCustomerBookSales(@PathVariable Long userId,
                                                             @RequestParam(required = false) LocalDateTime startAt,
                                                             @RequestParam(required = false) LocalDateTime endAt) {
        return statsService.getBookSales(userId, startAt, endAt);
    }
}

package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.RecommendationOverviewResponse;
import org.sjtu.se.bookstore.dto.RecommendedBookResponse;
import org.sjtu.se.bookstore.entity.Book;

import java.util.List;

public interface RecommendationService {

    List<RecommendedBookResponse> getRecommendedBooks(String username, int limit);

    RecommendationOverviewResponse getRecommendationOverview(String username, int limit);

    void syncPurchasedBooks(Long userId, String username, List<Book> books);

    void syncBookMetadata(Book book);
}

package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.RecommendationOverviewResponse;
import org.sjtu.se.bookstore.dto.RecommendationOverviewResponse.PurchasedBookBrief;
import org.sjtu.se.bookstore.dto.RecommendedBookResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.graph.node.BookNode;
import org.sjtu.se.bookstore.graph.repository.BookGraphRepository;
import org.sjtu.se.bookstore.graph.repository.BookRecommendationRow;
import org.sjtu.se.bookstore.graph.repository.UserGraphRepository;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.service.RecommendationService;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RecommendationServiceImpl implements RecommendationService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;

    private final BookGraphRepository bookGraphRepository;
    private final UserGraphRepository userGraphRepository;
    private final BookRepository bookRepository;

    public RecommendationServiceImpl(BookGraphRepository bookGraphRepository,
                                     UserGraphRepository userGraphRepository,
                                     BookRepository bookRepository) {
        this.bookGraphRepository = bookGraphRepository;
        this.userGraphRepository = userGraphRepository;
        this.bookRepository = bookRepository;
    }

    @Override
    public List<RecommendedBookResponse> getRecommendedBooks(String username, int limit) {
        String normalized = normalizeUsername(username);
        int boundedLimit = clampLimit(limit);

        List<BookRecommendationRow> rows = bookGraphRepository.findRecommendedBooksByUsername(normalized, boundedLimit);
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<Long, Book> booksById = bookRepository.findAllBooks().stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));

        return rows.stream()
                .map(row -> toResponse(row, booksById.get(row.bookId())))
                .toList();
    }

    @Override
    public RecommendationOverviewResponse getRecommendationOverview(String username, int limit) {
        String normalized = normalizeUsername(username);
        List<String> directFriends = userGraphRepository.findDirectFriendUsernames(normalized);
        List<String> secondDegreeFriends = userGraphRepository.findSecondDegreeFriendUsernames(normalized);
        List<PurchasedBookBrief> purchasedBooks = bookGraphRepository.findPurchasedBooksByUsername(normalized).stream()
                .sorted(Comparator.comparing(BookNode::getBookId))
                .map(node -> new PurchasedBookBrief(node.getBookId(), node.getTitle()))
                .toList();
        List<RecommendedBookResponse> recommendations = getRecommendedBooks(normalized, limit);

        return new RecommendationOverviewResponse(
                normalized,
                directFriends,
                secondDegreeFriends,
                purchasedBooks,
                recommendations,
                BookGraphRepository.RECOMMEND_BOOKS_CYPHER.trim()
        );
    }

    @Override
    public void syncPurchasedBooks(Long userId, String username, List<Book> books) {
        if (username == null || username.isBlank() || books == null || books.isEmpty()) {
            return;
        }
        for (Book book : books) {
            if (book == null || book.getId() == null) {
                continue;
            }
            userGraphRepository.recordPurchase(
                    username.trim(),
                    userId,
                    book.getId(),
                    book.getTitle(),
                    book.getAuthor(),
                    book.getCategory()
            );
        }
    }

    @Override
    public void syncBookMetadata(Book book) {
        if (book == null || book.getId() == null) {
            return;
        }
        bookGraphRepository.upsertBookMetadata(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getCategory()
        );
    }

    private RecommendedBookResponse toResponse(BookRecommendationRow row, Book book) {
        List<String> allFriends = sortedUnique(row.friendUsernames());
        List<String> directFriends = sortedUnique(row.directFriendUsernames());
        Set<String> directSet = Set.copyOf(directFriends);
        List<String> secondDegreeFriends = allFriends.stream()
                .filter(name -> !directSet.contains(name))
                .toList();

        long purchaseCount = row.purchaseCount() != null ? row.purchaseCount() : allFriends.size();
        long directCount = row.directFriendCount() != null ? row.directFriendCount() : directFriends.size();
        long secondCount = row.secondDegreeFriendCount() != null
                ? row.secondDegreeFriendCount()
                : Math.max(0, purchaseCount - directCount);

        return new RecommendedBookResponse(
                row.bookId(),
                book != null ? book.getTitle() : row.title(),
                book != null ? book.getAuthor() : null,
                book != null ? book.getIsbn() : null,
                book != null ? book.getPrice() : null,
                book != null ? book.getCover() : null,
                book != null ? book.getCategory() : null,
                book != null ? book.getStock() : null,
                purchaseCount,
                directCount,
                secondCount,
                allFriends,
                directFriends,
                secondDegreeFriends
        );
    }

    private static List<String> sortedUnique(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return new LinkedHashSet<>(values).stream()
                .filter(name -> name != null && !name.isBlank())
                .sorted()
                .toList();
    }

    private static String normalizeUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        return username.trim();
    }

    private static int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }
}

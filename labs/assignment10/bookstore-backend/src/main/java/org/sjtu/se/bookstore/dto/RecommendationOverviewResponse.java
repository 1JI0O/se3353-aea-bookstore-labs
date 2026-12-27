package org.sjtu.se.bookstore.dto;

import java.util.List;

/**
 * 推荐总览：包含当前用户的 1 度/2 度好友圈、已购过滤图书、推荐书单及执行的 Cypher 语句。
 */
public record RecommendationOverviewResponse(
        String username,
        List<String> directFriends,
        List<String> secondDegreeFriends,
        List<PurchasedBookBrief> purchasedBooks,
        List<RecommendedBookResponse> recommendations,
        String cypherQuery
) {
    public record PurchasedBookBrief(Long bookId, String title) {
    }
}

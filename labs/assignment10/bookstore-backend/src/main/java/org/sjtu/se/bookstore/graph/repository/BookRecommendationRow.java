package org.sjtu.se.bookstore.graph.repository;

import java.util.List;

/**
 * Spring Data Neo4j 自定义 @Query 多跳推荐查询的映射结果。
 */
public record BookRecommendationRow(
        Long bookId,
        String title,
        Long purchaseCount,
        Long directFriendCount,
        Long secondDegreeFriendCount,
        List<String> friendUsernames,
        List<String> directFriendUsernames
) {
}

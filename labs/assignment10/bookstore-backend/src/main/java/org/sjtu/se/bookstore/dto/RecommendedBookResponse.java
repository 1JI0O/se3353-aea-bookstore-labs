package org.sjtu.se.bookstore.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 推荐图书返回对象：融合 Neo4j 好友图谱统计结果与 MySQL 图书元数据，供前端展示与跳转详情页。
 */
public record RecommendedBookResponse(
        Long bookId,
        String title,
        String author,
        String isbn,
        BigDecimal price,
        String cover,
        String category,
        Integer stock,
        long purchaseCount,
        long directFriendCount,
        long secondDegreeFriendCount,
        List<String> friendUsernames,
        List<String> directFriendUsernames,
        List<String> secondDegreeFriendUsernames
) {
}

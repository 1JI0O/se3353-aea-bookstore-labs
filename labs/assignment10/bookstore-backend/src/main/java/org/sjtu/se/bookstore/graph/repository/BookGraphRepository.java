package org.sjtu.se.bookstore.graph.repository;

import org.sjtu.se.bookstore.graph.node.BookNode;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 图书图谱仓储接口，继承 Neo4jRepository，提供 1~2 度好友多跳图书推荐 Cypher 查询。
 */
public interface BookGraphRepository extends Neo4jRepository<BookNode, Long> {

    String RECOMMEND_BOOKS_CYPHER = """
            MATCH (me:User {username: $username})-[:FRIEND_OF*1..2]-(friend:User)-[:PURCHASED]->(book:Book)
            WHERE friend <> me
              AND NOT (me)-[:PURCHASED]->(book)
            WITH me, book, collect(DISTINCT friend) AS friends
            WITH book,
                 size(friends) AS purchaseCount,
                 [f IN friends | f.username] AS friendUsernames,
                 [f IN friends WHERE EXISTS { (me)-[:FRIEND_OF]-(f) } | f.username] AS directFriendUsernames
            RETURN book.bookId AS bookId,
                   book.title AS title,
                   purchaseCount,
                   size(directFriendUsernames) AS directFriendCount,
                   purchaseCount - size(directFriendUsernames) AS secondDegreeFriendCount,
                   friendUsernames,
                   directFriendUsernames
            ORDER BY purchaseCount DESC, directFriendCount DESC, book.bookId ASC
            LIMIT $limit
            """;

    /**
     * 查找指定用户的 1~2 度好友买过、但当前用户尚未购买的图书，按好友购买次数降序返回。
     * <ul>
     *   <li>{@code -[:FRIEND_OF*1..2]-}：无向 1~2 跳可变长度好友路径；</li>
     *   <li>{@code WHERE friend <> me}：排除无向 2 跳回到用户自身的环；</li>
     *   <li>{@code AND NOT (me)-[:PURCHASED]->(book)}：过滤当前用户已购图书；</li>
     *   <li>{@code collect(DISTINCT friend)}：多路径可达的同一 2 度好友仅计数一次。</li>
     * </ul>
     */
    @Query(RECOMMEND_BOOKS_CYPHER)
    List<BookRecommendationRow> findRecommendedBooksByUsername(
            @Param("username") String username,
            @Param("limit") int limit);

    @Query("""
            MATCH (:User {username: $username})-[:PURCHASED]->(book:Book)
            RETURN book
            ORDER BY book.bookId ASC
            """)
    List<BookNode> findPurchasedBooksByUsername(@Param("username") String username);

    @Query("""
            MERGE (b:Book {bookId: $bookId})
            SET b.title = $title,
                b.author = $author,
                b.category = $category
            """)
    void upsertBookMetadata(
            @Param("bookId") Long bookId,
            @Param("title") String title,
            @Param("author") String author,
            @Param("category") String category);
}

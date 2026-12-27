package org.sjtu.se.bookstore.graph.repository;

import org.sjtu.se.bookstore.graph.node.UserNode;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 用户社交图谱仓储接口，继承 Neo4jRepository，用于查询好友关系与同步购书边。
 */
public interface UserGraphRepository extends Neo4jRepository<UserNode, String> {

    @Query("""
            MATCH (me:User {username: $username})-[:FRIEND_OF]-(f:User)
            WHERE f <> me
            RETURN DISTINCT f.username AS username
            ORDER BY username ASC
            """)
    List<String> findDirectFriendUsernames(@Param("username") String username);

    @Query("""
            MATCH (me:User {username: $username})-[:FRIEND_OF*2..2]-(f:User)
            WHERE f <> me
              AND NOT (me)-[:FRIEND_OF]-(f)
            RETURN DISTINCT f.username AS username
            ORDER BY username ASC
            """)
    List<String> findSecondDegreeFriendUsernames(@Param("username") String username);

    @Query("""
            MERGE (u:User {username: $username})
              ON CREATE SET u.userId = $userId, u.displayName = $username
            MERGE (b:Book {bookId: $bookId})
              SET b.title = $title, b.author = $author, b.category = $category
            MERGE (u)-[:PURCHASED]->(b)
            """)
    void recordPurchase(
            @Param("username") String username,
            @Param("userId") Long userId,
            @Param("bookId") Long bookId,
            @Param("title") String title,
            @Param("author") String author,
            @Param("category") String category);
}

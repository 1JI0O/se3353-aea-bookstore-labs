package org.sjtu.se.bookstore.graph.node;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Neo4j 图谱中的用户节点（标签 :User），与 MySQL users 表通过 username 对应。
 * 对应唯一性约束：FOR (u:User) REQUIRE u.username IS UNIQUE。
 */
@Node("User")
public class UserNode {

    @Id
    private String username;

    private Long userId;

    private String displayName;

    @Relationship(type = "FRIEND_OF", direction = Relationship.Direction.OUTGOING)
    private Set<UserNode> friends = new HashSet<>();

    @Relationship(type = "PURCHASED", direction = Relationship.Direction.OUTGOING)
    private Set<BookNode> purchasedBooks = new HashSet<>();

    public UserNode() {
    }

    public UserNode(String username, Long userId, String displayName) {
        this.username = username;
        this.userId = userId;
        this.displayName = displayName;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public Set<UserNode> getFriends() {
        return friends;
    }

    public void setFriends(Set<UserNode> friends) {
        this.friends = friends;
    }

    public Set<BookNode> getPurchasedBooks() {
        return purchasedBooks;
    }

    public void setPurchasedBooks(Set<BookNode> purchasedBooks) {
        this.purchasedBooks = purchasedBooks;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof UserNode that)) {
            return false;
        }
        return Objects.equals(username, that.username);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(username);
    }
}

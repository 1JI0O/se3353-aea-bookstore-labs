package org.sjtu.se.bookstore.graph.node;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

import java.util.Objects;

/**
 * Neo4j 图谱中的图书节点（标签 :Book），与 MySQL books 表通过 bookId 一一对应。
 * 对应唯一性约束：FOR (b:Book) REQUIRE b.bookId IS UNIQUE。
 */
@Node("Book")
public class BookNode {

    @Id
    private Long bookId;

    private String title;

    private String author;

    private String category;

    public BookNode() {
    }

    public BookNode(Long bookId, String title, String author, String category) {
        this.bookId = bookId;
        this.title = title;
        this.author = author;
        this.category = category;
    }

    public Long getBookId() {
        return bookId;
    }

    public void setBookId(Long bookId) {
        this.bookId = bookId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BookNode that)) {
            return false;
        }
        return Objects.equals(bookId, that.bookId);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(bookId);
    }
}

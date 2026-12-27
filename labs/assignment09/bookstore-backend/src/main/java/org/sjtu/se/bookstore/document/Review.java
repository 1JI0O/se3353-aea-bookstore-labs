package org.sjtu.se.bookstore.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A book review stored in the MongoDB collection {@code reviews}:
 * <pre>
 * {
 *   _id: ObjectId, bookId: Long (MySQL books.id), bookTitle: String,
 *   reviewer: { userId: Long, username: String },
 *   rating: Int 1..5, content: String, createdAt: Date,
 *   replies: [ { replyId: ObjectId, replier: { userId, username }, replyTo?: String, content, createdAt } ]
 * }
 * </pre>
 * Replies are embedded instead of living in a child table: a review and its replies are always
 * read together, and adding a reply is a single atomic $push on the parent document.
 */
@Document(collection = Review.COLLECTION)
public class Review {

    public static final String COLLECTION = "reviews";

    @Id
    private String id;
    private Long bookId;
    private String bookTitle;
    private UserRef reviewer;
    private Integer rating;
    private String content;
    private Instant createdAt;
    private List<ReviewReply> replies = new ArrayList<>();

    public String getId() { return id; }

    public void setId(String id) { this.id = id; }

    public Long getBookId() { return bookId; }

    public void setBookId(Long bookId) { this.bookId = bookId; }

    public String getBookTitle() { return bookTitle; }

    public void setBookTitle(String bookTitle) { this.bookTitle = bookTitle; }

    public UserRef getReviewer() { return reviewer; }

    public void setReviewer(UserRef reviewer) { this.reviewer = reviewer; }

    public Integer getRating() { return rating; }

    public void setRating(Integer rating) { this.rating = rating; }

    public String getContent() { return content; }

    public void setContent(String content) { this.content = content; }

    public Instant getCreatedAt() { return createdAt; }

    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public List<ReviewReply> getReplies() { return replies; }

    public void setReplies(List<ReviewReply> replies) {
        this.replies = replies == null ? new ArrayList<>() : replies;
    }
}

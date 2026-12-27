package org.sjtu.se.bookstore.repository;

import org.sjtu.se.bookstore.document.Review;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/** CRUD on the reviews collection; statistics use the pipeline in {@link ReviewAggregations}. */
public interface ReviewRepository extends MongoRepository<Review, String> {

    /** Served by index idx_reviews_book_created { bookId: 1, createdAt: -1 }. */
    List<Review> findByBookIdOrderByCreatedAtDesc(Long bookId);

    boolean existsByBookIdAndReviewerUserId(Long bookId, Long userId);
}

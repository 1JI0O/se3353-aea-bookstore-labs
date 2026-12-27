package org.sjtu.se.bookstore.repository;

import org.bson.Document;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.ArithmeticOperators;
import org.springframework.data.mongodb.core.aggregation.ComparisonOperators;
import org.springframework.data.mongodb.core.aggregation.ConditionalOperators;
import org.springframework.data.mongodb.core.aggregation.DataTypeOperators;
import org.springframework.data.mongodb.core.aggregation.LiteralOperators;
import org.springframework.data.mongodb.core.query.Criteria;

import java.util.List;

/**
 * The aggregation pipeline of assignment 9, built with Spring Data MongoDB. It renders to the same
 * stages as database/mongo/02-aggregate-book-stats.js (checked by ReviewAggregationsTest).
 */
public final class ReviewAggregations {

    private ReviewAggregations() {
    }

    /** Average rating of one book and the total number of replies across all of its reviews. */
    public static Aggregation bookStats(long bookId) {
        return Aggregation.newAggregation(
                // ① $match: only the reviews of this book (index idx_reviews_book_created)
                Aggregation.match(Criteria.where("bookId").is(bookId)),
                // ② $unwind: one row per reply; a review without replies is kept as one row
                Aggregation.unwind("replies", true),
                // ③ $group per review: back to one row per review, with its rating and its reply count
                Aggregation.group("_id")
                        .first("rating").as("rating")
                        .sum(ConditionalOperators
                                .when(ComparisonOperators.valueOf(DataTypeOperators.Type.typeOf("replies"))
                                        .equalToValue("object"))
                                .then(1)
                                .otherwise(0)).as("replyCount"),
                // ④ $group per book: each rating counted once -> correct average; replies summed
                Aggregation.group()
                        .count().as("reviewCount")
                        .avg("rating").as("averageRating")
                        .sum("replyCount").as("totalReplies"),
                // ⑤ $project: output shape, average rounded to two decimals
                Aggregation.project()
                        .andExclude("_id")
                        .and(LiteralOperators.Literal.asLiteral(bookId)).as("bookId")
                        .andInclude("reviewCount")
                        .and(ArithmeticOperators.Round.roundValueOf("averageRating").place(2)).as("averageRating")
                        .andInclude("totalReplies"));
    }

    /** The stages exactly as sent to the server. */
    public static List<Document> render(Aggregation aggregation) {
        return aggregation.toPipeline(Aggregation.DEFAULT_CONTEXT);
    }
}

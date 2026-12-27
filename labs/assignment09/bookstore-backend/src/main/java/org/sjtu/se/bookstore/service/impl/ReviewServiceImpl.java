package org.sjtu.se.bookstore.service.impl;

import com.mongodb.ExplainVerbosity;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.sjtu.se.bookstore.document.Review;
import org.sjtu.se.bookstore.document.ReviewReply;
import org.sjtu.se.bookstore.document.UserRef;
import org.sjtu.se.bookstore.dto.BookReviewStats;
import org.sjtu.se.bookstore.dto.ReplyRequest;
import org.sjtu.se.bookstore.dto.ReviewPipelineResponse;
import org.sjtu.se.bookstore.dto.ReviewRequest;
import org.sjtu.se.bookstore.dto.ReviewResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.ReviewAggregations;
import org.sjtu.se.bookstore.repository.ReviewRepository;
import org.sjtu.se.bookstore.security.JwtPrincipal;
import org.sjtu.se.bookstore.service.BookService;
import org.sjtu.se.bookstore.service.ForbiddenOperationException;
import org.sjtu.se.bookstore.service.ReviewService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

@Service
public class ReviewServiceImpl implements ReviewService {

    static final int MAX_REVIEW_LENGTH = 2000;
    static final int MAX_REPLY_LENGTH = 1000;

    private final ReviewRepository reviewRepository;
    private final MongoTemplate mongoTemplate;
    private final BookService bookService;

    public ReviewServiceImpl(ReviewRepository reviewRepository, MongoTemplate mongoTemplate, BookService bookService) {
        this.reviewRepository = reviewRepository;
        this.mongoTemplate = mongoTemplate;
        this.bookService = bookService;
    }

    @Override
    public List<ReviewResponse> listReviews(Long bookId) {
        return reviewRepository.findByBookIdOrderByCreatedAtDesc(bookId).stream()
                .map(ReviewResponse::from)
                .toList();
    }

    @Override
    public BookReviewStats getStats(Long bookId) {
        Document row = mongoTemplate.aggregate(ReviewAggregations.bookStats(bookId), Review.COLLECTION, Document.class)
                .getUniqueMappedResult();
        return toStats(bookId, row);
    }

    @Override
    public ReviewPipelineResponse runPipeline(Long bookId) {
        Aggregation aggregation = ReviewAggregations.bookStats(bookId);
        List<Document> pipeline = ReviewAggregations.render(aggregation);

        long start = System.nanoTime();
        List<Document> result = mongoTemplate.aggregate(aggregation, Review.COLLECTION, Document.class)
                .getMappedResults();
        double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;

        Document explain = mongoTemplate.getCollection(Review.COLLECTION).aggregate(pipeline)
                .explain(ExplainVerbosity.EXECUTION_STATS);
        return new ReviewPipelineResponse(bookId, pipeline, result,
                toStats(bookId, result.isEmpty() ? null : result.get(0)), elapsedMs, summarize(explain));
    }

    @Override
    public ReviewResponse createReview(Long bookId, JwtPrincipal user, ReviewRequest request) {
        Book book = bookService.getBookById(bookId)
                .orElseThrow(() -> new NoSuchElementException("书籍不存在"));
        if (request == null || request.rating() == null || request.rating() < 1 || request.rating() > 5) {
            throw new IllegalArgumentException("评分必须是 1~5 的整数");
        }
        String content = requireText(request.content(), MAX_REVIEW_LENGTH, "评论内容");
        if (reviewRepository.existsByBookIdAndReviewerUserId(bookId, user.userId())) {
            throw new IllegalStateException("你已经评价过这本书，可以在原评论下继续回复");
        }

        Review review = new Review();
        review.setBookId(bookId);
        review.setBookTitle(book.getTitle());
        review.setReviewer(new UserRef(user.userId(), user.username()));
        review.setRating(request.rating());
        review.setContent(content);
        review.setCreatedAt(now());
        review.setReplies(new ArrayList<>());
        try {
            return ReviewResponse.from(reviewRepository.insert(review));
        } catch (DuplicateKeyException exception) {
            // Two concurrent requests passed the check above; unique index uk_reviews_book_reviewer decides.
            throw new IllegalStateException("你已经评价过这本书，可以在原评论下继续回复");
        }
    }

    @Override
    public ReviewResponse addReply(String reviewId, JwtPrincipal user, ReplyRequest request) {
        ObjectId id = parseId(reviewId);
        Review review = mongoTemplate.findById(id, Review.class);
        if (review == null) {
            throw new NoSuchElementException("评论不存在");
        }
        String content = requireText(request == null ? null : request.content(), MAX_REPLY_LENGTH, "回复内容");
        String replyTo = request.replyTo() == null || request.replyTo().isBlank() ? null : request.replyTo().trim();
        if (replyTo != null && !participants(review).contains(replyTo)) {
            throw new IllegalArgumentException("只能回复本楼中的评论人或回复人");
        }

        ReviewReply reply = new ReviewReply(new ObjectId(), new UserRef(user.userId(), user.username()),
                replyTo, content, now());
        // One atomic $push on the parent document; concurrent replies cannot overwrite each other.
        Review updated = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(id)),
                new Update().push("replies", reply),
                FindAndModifyOptions.options().returnNew(true),
                Review.class);
        if (updated == null) {
            throw new NoSuchElementException("评论不存在");
        }
        return ReviewResponse.from(updated);
    }

    @Override
    public void deleteReview(String reviewId, JwtPrincipal user) {
        Review review = reviewRepository.findById(parseId(reviewId).toHexString())
                .orElseThrow(() -> new NoSuchElementException("评论不存在"));
        requireOwnerOrAdmin(review.getReviewer(), user, "只能删除自己的评论");
        reviewRepository.deleteById(review.getId());
    }

    @Override
    public ReviewResponse deleteReply(String reviewId, String replyId, JwtPrincipal user) {
        ObjectId id = parseId(reviewId);
        ObjectId reply = parseId(replyId);
        Review review = mongoTemplate.findById(id, Review.class);
        if (review == null) {
            throw new NoSuchElementException("评论不存在");
        }
        ReviewReply target = review.getReplies().stream()
                .filter(item -> reply.equals(item.replyId()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("回复不存在"));
        requireOwnerOrAdmin(target.replier(), user, "只能删除自己的回复");

        Review updated = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(id)),
                new Update().pull("replies", new Document("replyId", reply)),
                FindAndModifyOptions.options().returnNew(true),
                Review.class);
        if (updated == null) {
            throw new NoSuchElementException("评论不存在");
        }
        return ReviewResponse.from(updated);
    }

    @Override
    public void syncBookTitle(Long bookId, String title) {
        mongoTemplate.updateMulti(Query.query(Criteria.where("bookId").is(bookId)),
                Update.update("bookTitle", title), Review.class);
    }

    @Override
    public void deleteReviewsOfBook(Long bookId) {
        mongoTemplate.remove(Query.query(Criteria.where("bookId").is(bookId)), Review.class);
    }

    private static BookReviewStats toStats(Long bookId, Document row) {
        if (row == null) {
            return BookReviewStats.empty(bookId);
        }
        Number average = row.get("averageRating", Number.class);
        return new BookReviewStats(bookId,
                row.get("reviewCount", Number.class).longValue(),
                average == null ? null : average.doubleValue(),
                row.get("totalReplies", Number.class).longValue());
    }

    private ReviewPipelineResponse.PlanSummary summarize(Document explain) {
        Set<String> stages = new LinkedHashSet<>();
        List<String> indexes = new ArrayList<>();
        Object winningPlan = findKey(explain, "winningPlan");
        collectStages(winningPlan, stages, indexes);
        Object stats = findKey(explain, "executionStats");
        Long keys = null;
        Long docs = null;
        if (stats instanceof Document executionStats) {
            keys = toLong(executionStats.get("totalKeysExamined"));
            docs = toLong(executionStats.get("totalDocsExamined"));
        }
        return new ReviewPipelineResponse.PlanSummary(List.copyOf(stages), indexes.isEmpty() ? null : indexes.get(0),
                keys, docs, mongoTemplate.getCollection(Review.COLLECTION).countDocuments());
    }

    /** Depth-first search: the explain layout differs between the classic and the SBE engine. */
    private static Object findKey(Object node, String key) {
        if (node instanceof Map<?, ?> map) {
            if (map.containsKey(key)) {
                return map.get(key);
            }
            for (Object value : map.values()) {
                Object hit = findKey(value, key);
                if (hit != null) {
                    return hit;
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object value : list) {
                Object hit = findKey(value, key);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    private static void collectStages(Object node, Set<String> stages, List<String> indexes) {
        if (node instanceof Map<?, ?> map) {
            if (map.get("stage") instanceof String stage) {
                stages.add(stage);
            }
            if (map.get("indexName") instanceof String index) {
                indexes.add(index);
            }
            map.values().forEach(value -> collectStages(value, stages, indexes));
        } else if (node instanceof List<?> list) {
            list.forEach(value -> collectStages(value, stages, indexes));
        }
    }

    private static Long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Set<String> participants(Review review) {
        Set<String> names = new LinkedHashSet<>();
        names.add(review.getReviewer().username());
        review.getReplies().forEach(reply -> names.add(reply.replier().username()));
        return names;
    }

    private static void requireOwnerOrAdmin(UserRef owner, JwtPrincipal user, String message) {
        if (!"ADMIN".equals(user.role()) && !owner.userId().equals(user.userId())) {
            throw new ForbiddenOperationException(message);
        }
    }

    private static ObjectId parseId(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new NoSuchElementException("评论或回复不存在");
        }
        return new ObjectId(id);
    }

    private static String requireText(String value, int maxLength, String label) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        if (text.codePointCount(0, text.length()) > maxLength) {
            throw new IllegalArgumentException(label + "不能超过 " + maxLength + " 字");
        }
        return text;
    }

    /** BSON dates keep milliseconds; truncating keeps the response equal to what is stored. */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}

package org.sjtu.se.bookstore.repository;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The Java pipeline must be the one shown in database/mongo/02-aggregate-book-stats.js. */
class ReviewAggregationsTest {

    /** Stage by stage, as printed by 02-aggregate-book-stats.js for bookId = 4. */
    private static final List<String> MONGOSH_PIPELINE = List.of(
            "{\"$match\":{\"bookId\":4}}",
            "{\"$unwind\":{\"path\":\"$replies\",\"preserveNullAndEmptyArrays\":true}}",
            "{\"$group\":{\"_id\":\"$_id\",\"rating\":{\"$first\":\"$rating\"},"
                    + "\"replyCount\":{\"$sum\":{\"$cond\":{\"if\":{\"$eq\":[{\"$type\":\"$replies\"},\"object\"]},"
                    + "\"then\":1,\"else\":0}}}}}",
            "{\"$group\":{\"_id\":null,\"reviewCount\":{\"$sum\":1},\"averageRating\":{\"$avg\":\"$rating\"},"
                    + "\"totalReplies\":{\"$sum\":\"$replyCount\"}}}",
            "{\"$project\":{\"_id\":0,\"bookId\":{\"$literal\":4},\"reviewCount\":1,"
                    + "\"averageRating\":{\"$round\":[\"$averageRating\",2]},\"totalReplies\":1}}");

    @Test
    void rendersMatchUnwindGroupGroupProject() {
        List<Document> stages = ReviewAggregations.render(ReviewAggregations.bookStats(4L));
        stages.forEach(stage -> System.out.println(stage.toJson()));

        assertThat(stages).extracting(stage -> stage.keySet().iterator().next())
                .containsExactly("$match", "$unwind", "$group", "$group", "$project");
        // Compare as BSON documents: numeric types (int vs long) aside, key order and values must match.
        for (int i = 0; i < stages.size(); i++) {
            assertThat(normalize(stages.get(i))).as("stage %d", i + 1)
                    .isEqualTo(normalize(Document.parse(MONGOSH_PIPELINE.get(i))));
        }
    }

    @Test
    void matchesOnlyTheRequestedBook() {
        Document match = ReviewAggregations.render(ReviewAggregations.bookStats(42L)).get(0);
        assertThat(match.get("$match", Document.class).get("bookId")).isEqualTo(42L);
    }

    /** JSON round trip in relaxed mode, so 4 (int32) and 4L (int64) compare equal. */
    private static String normalize(Document document) {
        return Document.parse(document.toJson()).toJson(
                org.bson.json.JsonWriterSettings.builder().outputMode(org.bson.json.JsonMode.RELAXED).build());
    }
}

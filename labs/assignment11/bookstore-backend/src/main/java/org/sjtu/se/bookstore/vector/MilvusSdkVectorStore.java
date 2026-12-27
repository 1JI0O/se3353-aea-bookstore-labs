package org.sjtu.se.bookstore.vector;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.milvus.v2.client.ConnectConfig;
import io.milvus.v2.client.MilvusClientV2;
import io.milvus.v2.common.DataType;
import io.milvus.v2.common.IndexParam;
import io.milvus.v2.service.collection.request.AddFieldReq;
import io.milvus.v2.service.collection.request.CreateCollectionReq;
import io.milvus.v2.service.collection.request.DescribeCollectionReq;
import io.milvus.v2.service.collection.request.GetLoadStateReq;
import io.milvus.v2.service.collection.request.HasCollectionReq;
import io.milvus.v2.service.collection.request.LoadCollectionReq;
import io.milvus.v2.service.index.request.DescribeIndexReq;
import io.milvus.v2.service.index.response.DescribeIndexResp;
import io.milvus.v2.service.utility.request.FlushReq;
import io.milvus.v2.service.vector.request.DeleteReq;
import io.milvus.v2.service.vector.request.QueryReq;
import io.milvus.v2.service.vector.request.SearchReq;
import io.milvus.v2.service.vector.request.UpsertReq;
import io.milvus.v2.service.vector.request.data.FloatVec;
import io.milvus.v2.service.vector.response.QueryResp;
import io.milvus.v2.service.vector.response.SearchResp;
import io.milvus.v2.service.vector.response.UpsertResp;
import jakarta.annotation.PreDestroy;
import org.sjtu.se.bookstore.config.EmbeddingProperties;
import org.sjtu.se.bookstore.config.MilvusProperties;
import org.sjtu.se.bookstore.dto.VectorCollectionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Milvus vector store backed by official milvus-sdk-java (MilvusClientV2 over gRPC).
 * Connection is established lazily so tests that do not exercise vector search run without Milvus.
 */
@Component
public class MilvusSdkVectorStore implements MilvusVectorStore {

    private static final Logger log = LoggerFactory.getLogger(MilvusSdkVectorStore.class);
    private static final String FIELD_BOOK_ID = "book_id";
    private static final String FIELD_TITLE = "title";
    private static final String FIELD_AUTHOR = "author";
    private static final String FIELD_CATEGORY = "category";
    private static final String FIELD_PRICE = "price";
    private static final String FIELD_EMBEDDING = "embedding";

    private final MilvusProperties milvusProperties;
    private final EmbeddingProperties embeddingProperties;
    private volatile MilvusClientV2 client;

    public MilvusSdkVectorStore(MilvusProperties milvusProperties, EmbeddingProperties embeddingProperties) {
        this.milvusProperties = milvusProperties;
        this.embeddingProperties = embeddingProperties;
    }

    private MilvusClientV2 getClient() {
        MilvusClientV2 current = this.client;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (this.client == null) {
                try {
                    ConnectConfig.ConnectConfigBuilder builder = ConnectConfig.builder()
                            .uri(milvusProperties.getUri());
                    if (milvusProperties.getToken() != null && !milvusProperties.getToken().isBlank()) {
                        builder.token(milvusProperties.getToken().trim());
                    }
                    this.client = new MilvusClientV2(builder.build());
                } catch (RuntimeException exception) {
                    throw new VectorSearchUnavailableException(
                            "无法连接 Milvus 向量数据库 (" + milvusProperties.getUri() + "): " + exception.getMessage(),
                            exception
                    );
                }
            }
            return this.client;
        }
    }

    @PreDestroy
    public void close() {
        MilvusClientV2 current = this.client;
        if (current != null) {
            try {
                current.close();
            } catch (Exception exception) {
                log.debug("Ignoring error while closing MilvusClientV2: {}", exception.getMessage());
            }
        }
    }

    @Override
    public void ensureCollectionAndIndex(int dimension) {
        String collection = milvusProperties.getCollection();
        try {
            MilvusClientV2 milvus = getClient();
            Boolean exists = milvus.hasCollection(HasCollectionReq.builder()
                    .collectionName(collection)
                    .build());
            if (!Boolean.TRUE.equals(exists)) {
                CreateCollectionReq.CollectionSchema schema = milvus.createSchema();
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_BOOK_ID)
                        .dataType(DataType.Int64)
                        .isPrimaryKey(true)
                        .autoID(false)
                        .build());
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_TITLE)
                        .dataType(DataType.VarChar)
                        .maxLength(256)
                        .build());
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_AUTHOR)
                        .dataType(DataType.VarChar)
                        .maxLength(256)
                        .build());
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_CATEGORY)
                        .dataType(DataType.VarChar)
                        .maxLength(128)
                        .build());
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_PRICE)
                        .dataType(DataType.Double)
                        .build());
                schema.addField(AddFieldReq.builder()
                        .fieldName(FIELD_EMBEDDING)
                        .dataType(DataType.FloatVector)
                        .dimension(dimension)
                        .build());

                IndexParam indexParam = IndexParam.builder()
                        .fieldName(FIELD_EMBEDDING)
                        .indexName(milvusProperties.getIndexName())
                        .indexType(IndexParam.IndexType.HNSW)
                        .metricType(IndexParam.MetricType.COSINE)
                        .extraParams(Map.of(
                                "M", milvusProperties.getHnswM(),
                                "efConstruction", milvusProperties.getHnswEfConstruction()
                        ))
                        .build();

                milvus.createCollection(CreateCollectionReq.builder()
                        .collectionName(collection)
                        .collectionSchema(schema)
                        .indexParams(Collections.singletonList(indexParam))
                        .build());
                log.info("Created Milvus collection '{}' with HNSW/COSINE index (dim={})", collection, dimension);
            }

            Boolean loaded = milvus.getLoadState(GetLoadStateReq.builder()
                    .collectionName(collection)
                    .build());
            if (!Boolean.TRUE.equals(loaded)) {
                milvus.loadCollection(LoadCollectionReq.builder()
                        .collectionName(collection)
                        .build());
            }
        } catch (RuntimeException exception) {
            throw wrapMilvusException("初始化 Milvus 集合失败", exception);
        }
    }

    @Override
    public int upsertBooks(List<BookVectorRecord> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        String collection = milvusProperties.getCollection();
        int dimension = records.get(0).embedding().length;
        ensureCollectionAndIndex(dimension);
        try {
            MilvusClientV2 milvus = getClient();
            List<JsonObject> rows = new ArrayList<>(records.size());
            for (BookVectorRecord record : records) {
                JsonObject row = new JsonObject();
                row.addProperty(FIELD_BOOK_ID, record.bookId());
                row.addProperty(FIELD_TITLE, record.title() == null ? "" : record.title());
                row.addProperty(FIELD_AUTHOR, record.author() == null ? "" : record.author());
                row.addProperty(FIELD_CATEGORY, record.category() == null ? "" : record.category());
                row.addProperty(FIELD_PRICE, record.price());
                JsonArray vector = new JsonArray(record.embedding().length);
                for (float v : record.embedding()) {
                    vector.add(v);
                }
                row.add(FIELD_EMBEDDING, vector);
                rows.add(row);
            }

            UpsertResp upsertResp = milvus.upsert(UpsertReq.builder()
                    .collectionName(collection)
                    .data(rows)
                    .build());
            milvus.flush(FlushReq.builder()
                    .collectionNames(Collections.singletonList(collection))
                    .waitFlushedTimeoutMs(10000L)
                    .build());
            return (int) upsertResp.getUpsertCnt();
        } catch (RuntimeException exception) {
            throw wrapMilvusException("向 Milvus 写入图书向量失败", exception);
        }
    }

    @Override
    public void deleteBook(long bookId) {
        String collection = milvusProperties.getCollection();
        try {
            MilvusClientV2 milvus = getClient();
            Boolean exists = milvus.hasCollection(HasCollectionReq.builder()
                    .collectionName(collection)
                    .build());
            if (!Boolean.TRUE.equals(exists)) {
                return;
            }
            milvus.delete(DeleteReq.builder()
                    .collectionName(collection)
                    .ids(Collections.singletonList(bookId))
                    .build());
        } catch (RuntimeException exception) {
            throw wrapMilvusException("从 Milvus 删除图书向量失败", exception);
        }
    }

    @Override
    public List<VectorSearchHit> search(float[] queryVector, int topK, String filterExpression) {
        String collection = milvusProperties.getCollection();
        try {
            MilvusClientV2 milvus = getClient();
            SearchReq.SearchReqBuilder<?, ?> builder = SearchReq.builder()
                    .collectionName(collection)
                    .annsField(FIELD_EMBEDDING)
                    .data(Collections.singletonList(new FloatVec(queryVector)))
                    .topK(topK)
                    .outputFields(List.of(FIELD_BOOK_ID, FIELD_TITLE, FIELD_AUTHOR, FIELD_CATEGORY, FIELD_PRICE))
                    .searchParams(Map.of("ef", milvusProperties.getHnswEf()));

            if (filterExpression != null && !filterExpression.isBlank()) {
                builder.filter(filterExpression);
            }

            SearchResp response = milvus.search(builder.build());
            List<List<SearchResp.SearchResult>> resultSets = response.getSearchResults();
            if (resultSets == null || resultSets.isEmpty()) {
                return List.of();
            }

            List<VectorSearchHit> hits = new ArrayList<>();
            for (SearchResp.SearchResult item : resultSets.get(0)) {
                Map<String, Object> entity = item.getEntity();
                long bookId = toLong(entity != null && entity.containsKey(FIELD_BOOK_ID)
                        ? entity.get(FIELD_BOOK_ID)
                        : item.getId());
                String title = entity != null && entity.get(FIELD_TITLE) != null
                        ? String.valueOf(entity.get(FIELD_TITLE)) : "";
                String author = entity != null && entity.get(FIELD_AUTHOR) != null
                        ? String.valueOf(entity.get(FIELD_AUTHOR)) : "";
                String category = entity != null && entity.get(FIELD_CATEGORY) != null
                        ? String.valueOf(entity.get(FIELD_CATEGORY)) : "";
                double price = entity != null && entity.get(FIELD_PRICE) != null
                        ? toDouble(entity.get(FIELD_PRICE)) : 0.0;
                double score = item.getScore() != null ? item.getScore().doubleValue() : 0.0;
                hits.add(new VectorSearchHit(bookId, title, author, category, price, score));
            }
            return hits;
        } catch (RuntimeException exception) {
            throw wrapMilvusException("执行 Milvus 向量语义检索失败", exception);
        }
    }

    @Override
    public VectorCollectionStatus getCollectionStatus() {
        String collection = milvusProperties.getCollection();
        try {
            MilvusClientV2 milvus = getClient();
            Boolean exists = milvus.hasCollection(HasCollectionReq.builder()
                    .collectionName(collection)
                    .build());
            if (!Boolean.TRUE.equals(exists)) {
                return new VectorCollectionStatus(
                        true,
                        collection,
                        false,
                        false,
                        "HNSW",
                        milvusProperties.getMetricType(),
                        embeddingProperties.getProvider(),
                        embeddingProperties.getModel(),
                        embeddingProperties.getDimension(),
                        0L,
                        List.of()
                );
            }

            milvus.describeCollection(DescribeCollectionReq.builder()
                    .collectionName(collection)
                    .build());

            Boolean loaded = milvus.getLoadState(GetLoadStateReq.builder()
                    .collectionName(collection)
                    .build());

            String indexType = "HNSW";
            String metricType = milvusProperties.getMetricType();
            try {
                DescribeIndexResp indexResp = milvus.describeIndex(DescribeIndexReq.builder()
                        .collectionName(collection)
                        .fieldName(FIELD_EMBEDDING)
                        .build());
                if (indexResp != null && indexResp.getIndexDescriptions() != null && !indexResp.getIndexDescriptions().isEmpty()) {
                    DescribeIndexResp.IndexDesc desc = indexResp.getIndexDescriptions().get(0);
                    if (desc.getIndexType() != null) {
                        indexType = desc.getIndexType().name();
                    }
                    if (desc.getMetricType() != null) {
                        metricType = desc.getMetricType().name();
                    }
                }
            } catch (RuntimeException ignored) {
                // Keep defaults if index has not been created yet
            }

            long entityCount = 0L;
            if (Boolean.TRUE.equals(loaded)) {
                QueryResp countResp = milvus.query(QueryReq.builder()
                        .collectionName(collection)
                        .filter("book_id > 0")
                        .outputFields(Collections.singletonList("count(*)"))
                        .build());
                if (countResp != null && countResp.getQueryResults() != null && !countResp.getQueryResults().isEmpty()) {
                    Object countVal = countResp.getQueryResults().get(0).getEntity().get("count(*)");
                    entityCount = toLong(countVal);
                }
            }

            return new VectorCollectionStatus(
                    true,
                    collection,
                    true,
                    Boolean.TRUE.equals(loaded),
                    indexType,
                    metricType,
                    embeddingProperties.getProvider(),
                    embeddingProperties.getModel(),
                    embeddingProperties.getDimension(),
                    entityCount,
                    List.of()
            );
        } catch (RuntimeException exception) {
            throw wrapMilvusException("获取 Milvus 集合状态失败", exception);
        }
    }

    private VectorSearchUnavailableException wrapMilvusException(String prefix, RuntimeException exception) {
        if (exception instanceof VectorSearchUnavailableException unavailable) {
            return unavailable;
        }
        return new VectorSearchUnavailableException(prefix + ": " + exception.getMessage(), exception);
    }

    private long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return value == null ? 0L : Long.parseLong(String.valueOf(value));
    }

    private double toDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return value == null ? 0.0 : Double.parseDouble(String.valueOf(value));
    }
}

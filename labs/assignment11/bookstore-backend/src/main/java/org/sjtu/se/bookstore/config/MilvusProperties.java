package org.sjtu.se.bookstore.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "bookstore.milvus")
public class MilvusProperties {

    private String uri = "http://localhost:19530";
    private String token = "";
    private String collection = "book_vectors";
    private String indexName = "idx_book_embedding_hnsw";
    private String metricType = "COSINE";
    private int hnswM = 16;
    private int hnswEfConstruction = 200;
    private int hnswEf = 64;

    public String getUri() {
        return uri;
    }

    public void setUri(String uri) {
        this.uri = uri;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getCollection() {
        return collection;
    }

    public void setCollection(String collection) {
        this.collection = collection;
    }

    public String getIndexName() {
        return indexName;
    }

    public void setIndexName(String indexName) {
        this.indexName = indexName;
    }

    public String getMetricType() {
        return metricType;
    }

    public void setMetricType(String metricType) {
        this.metricType = metricType;
    }

    public int getHnswM() {
        return hnswM;
    }

    public void setHnswM(int hnswM) {
        this.hnswM = hnswM;
    }

    public int getHnswEfConstruction() {
        return hnswEfConstruction;
    }

    public void setHnswEfConstruction(int hnswEfConstruction) {
        this.hnswEfConstruction = hnswEfConstruction;
    }

    public int getHnswEf() {
        return hnswEf;
    }

    public void setHnswEf(int hnswEf) {
        this.hnswEf = hnswEf;
    }
}

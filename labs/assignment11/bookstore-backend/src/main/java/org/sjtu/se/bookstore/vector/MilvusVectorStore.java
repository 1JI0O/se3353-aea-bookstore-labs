package org.sjtu.se.bookstore.vector;

import org.sjtu.se.bookstore.dto.VectorCollectionStatus;

import java.util.List;

public interface MilvusVectorStore {

    void ensureCollectionAndIndex(int dimension);

    int upsertBooks(List<BookVectorRecord> records);

    void deleteBook(long bookId);

    List<VectorSearchHit> search(float[] queryVector, int topK, String filterExpression);

    VectorCollectionStatus getCollectionStatus();
}

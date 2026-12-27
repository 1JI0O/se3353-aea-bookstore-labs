package org.sjtu.se.bookstore.repository;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.tm.api.transaction.TransactionHookAdapter;
import org.apache.seata.tm.api.transaction.TransactionHookManager;
import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.dto.BookQuery;
import org.sjtu.se.bookstore.dto.PageResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** RPC facade: all books and stock live in the inventory database. */
@Repository
public class BookRepository {
    private final RestClient client;
    private final BookDetailCache cache;
    public BookRepository(@Value("${bookstore.inventory.url}") String url,
                          @Value("${bookstore.internal-token}") String token,
                          BookDetailCache cache) {
        this.cache = cache;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(10000);
        client = RestClient.builder().baseUrl(url + "/internal/books").requestFactory(factory)
                .defaultHeader("X-Internal-Token", token)
                .requestInterceptor((request, body, execution) -> {
                    String xid = RootContext.getXID();
                    if (xid != null) request.getHeaders().set(RootContext.KEY_XID, xid);
                    return execution.execute(request, body);
                }).build();
    }
    public PageResponse<Book> findPage(BookQuery query) {
        Map<String, Object> filters = new java.util.LinkedHashMap<>();
        filters.put("category", query.category());
        filters.put("minPrice", query.minPrice());
        filters.put("maxPrice", query.maxPrice());
        filters.put("keyword", query.keyword());
        filters.put("page", query.page());
        filters.put("size", query.size());
        filters.values().removeIf(java.util.Objects::isNull);
        return client.get().uri(builder -> {
                    // URI variables are strictly encoded (Chinese, '&', '+'); literal query values are not.
                    filters.keySet().forEach(name -> builder.queryParam(name, "{" + name + "}"));
                    return builder.build(filters);
                })
                .retrieve().body(new ParameterizedTypeReference<PageResponse<Book>>() { });
    }
    /** Only the requested rows: the catalog holds 100k books, so callers must never load all of them. */
    public List<Book> findByIds(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return Arrays.asList(client.get().uri(builder -> builder.path("/batch").queryParam("ids", ids.toArray()).build())
                .retrieve().body(Book[].class));
    }
    public List<String> findCategories() {
        return Arrays.asList(client.get().uri("/categories").retrieve().body(String[].class));
    }
    public List<Map<String, Object>> explainCategoryPriceQuery(String category, BigDecimal minPrice, BigDecimal maxPrice) {
        return client.get().uri(builder -> builder.path("/explain").queryParam("category", "{category}")
                        .queryParam("minPrice", "{minPrice}").queryParam("maxPrice", "{maxPrice}")
                        .build(Map.of("category", category, "minPrice", minPrice, "maxPrice", maxPrice)))
                .retrieve().body(new ParameterizedTypeReference<List<Map<String, Object>>>() { });
    }
    public Optional<Book> findById(Long id) {
        try { return Optional.ofNullable(client.get().uri("/{id}", id).retrieve().body(Book.class)); }
        catch (HttpClientErrorException.NotFound missing) { return Optional.empty(); }
    }
    public boolean existsById(Long id) { return findById(id).isPresent(); }
    /** Cache-Aside 写路径：先写数据库，再删除缓存。 */
    public Book save(Book book) {
        Book saved;
        try { saved = client.post().body(book).retrieve().body(Book.class); }
        catch (HttpClientErrorException.BadRequest invalid) {
            // e.g. duplicate ISBN (unique index uk_books_isbn): surface the inventory message as a 400
            Map<?, ?> body = invalid.getResponseBodyAs(Map.class);
            throw new IllegalArgumentException(body != null && body.get("message") != null
                    ? body.get("message").toString() : "书籍信息无效");
        }
        cache.evictAfterWrite(saved.getId());
        return saved;
    }
    public void deleteById(Long id) {
        client.delete().uri("/{id}", id).retrieve().toBodilessEntity();
        cache.evictAfterWrite(id);
    }
    public int decreaseStock(Long id, Integer quantity) { return changeStock(id, quantity, true); }
    public int increaseStock(Long id, Integer quantity) { return changeStock(id, quantity, false); }
    private int changeStock(Long id, Integer quantity, boolean decrease) {
        if (!RootContext.inGlobalTransaction()) throw new IllegalStateException("Stock RPC requires a global transaction");
        // Register on the TM thread: after the GLOBAL commit/rollback, not the AT branch's local commit.
        TransactionHookManager.registerHook(new TransactionHookAdapter() {
            @Override public void afterCompletion() { cache.evictAfterWrite(id); }
        });
        return client.post().uri("/{id}/stock", id).body(Map.of("quantity", quantity, "decrease", decrease))
                .retrieve().body(Integer.class);
    }
}

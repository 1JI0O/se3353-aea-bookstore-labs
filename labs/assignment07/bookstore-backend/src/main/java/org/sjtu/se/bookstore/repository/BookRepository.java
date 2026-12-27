package org.sjtu.se.bookstore.repository;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.tm.api.transaction.TransactionHookAdapter;
import org.apache.seata.tm.api.transaction.TransactionHookManager;
import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.entity.Book;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import java.util.Arrays;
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
    public List<Book> findAllBooks() { return Arrays.asList(client.get().retrieve().body(Book[].class)); }
    public Optional<Book> findById(Long id) {
        try { return Optional.ofNullable(client.get().uri("/{id}", id).retrieve().body(Book.class)); }
        catch (HttpClientErrorException.NotFound missing) { return Optional.empty(); }
    }
    public boolean existsById(Long id) { return findById(id).isPresent(); }
    /** Cache-Aside 写路径：先写数据库，再删除缓存。 */
    public Book save(Book book) {
        Book saved = client.post().body(book).retrieve().body(Book.class);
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

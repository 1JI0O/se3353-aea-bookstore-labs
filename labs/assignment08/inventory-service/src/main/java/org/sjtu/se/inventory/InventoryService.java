package org.sjtu.se.inventory;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalLock;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@Service
public class InventoryService {
    static final int MAX_PAGE_SIZE = 100;
    private static final String BOOK_COLUMNS = "id,title,author,isbn,price,cover,category,publisher,stock,description";
    private final JdbcTemplate jdbc;
    private final BeanPropertyRowMapper<Book> mapper = new BeanPropertyRowMapper<>(Book.class);
    public InventoryService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /**
     * 分页查书。category 等值 + price 区间命中复合索引 idx_books_category_price(category, price)：
     * 带分类时按 (price, id) 排序，与索引顺序一致（二级索引叶子隐含主键 id），无需 filesort。
     */
    public BookPage page(BookQuery query) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (query.category() != null) { where.append(" AND category = ?"); args.add(query.category()); }
        if (query.minPrice() != null) { where.append(" AND price >= ?"); args.add(query.minPrice()); }
        if (query.maxPrice() != null) { where.append(" AND price <= ?"); args.add(query.maxPrice()); }
        if (query.keyword() != null) { where.append(" AND title LIKE ?"); args.add("%" + escapeLike(query.keyword()) + "%"); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM books" + where, Long.class, args.toArray());
        String order = query.category() != null ? " ORDER BY price, id" : " ORDER BY id";
        args.add(query.size());
        args.add((long) (query.page() - 1) * query.size());
        List<Book> content = jdbc.query("SELECT " + BOOK_COLUMNS + " FROM books" + where + order + " LIMIT ? OFFSET ?",
                mapper, args.toArray());
        return new BookPage(content, total == null ? 0 : total, query.page(), query.size());
    }

    public List<Book> findByIds(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        return jdbc.query("SELECT " + BOOK_COLUMNS + " FROM books WHERE id IN (" + marks + ")", mapper, ids.toArray());
    }

    /** 走复合索引前导列的松散索引扫描（Using index for group-by），10 万行也只读 10 个索引项。 */
    public List<String> categories() {
        return jdbc.queryForList("SELECT DISTINCT category FROM books ORDER BY category", String.class);
    }

    /**
     * 对作业8的测试查询执行 EXPLAIN。SQL 文本固定，参数以占位符绑定，管理员也不能传入任意 SQL。
     * 1) 业务查询：回表取整行 → Using index condition；2) 覆盖索引 → Using index；
     * 3) IGNORE INDEX 对照 → ALL 全表扫描；4) 缺少前导列 category → 无法使用复合索引。
     */
    public List<Map<String, Object>> explain(String category, BigDecimal minPrice, BigDecimal maxPrice) {
        String range = " WHERE category = ? AND price BETWEEN ? AND ?";
        Map<String, String> statements = new LinkedHashMap<>();
        statements.put("business", "SELECT id, title, author, price, stock FROM books" + range);
        statements.put("covering", "SELECT id, category, price FROM books" + range);
        statements.put("ignoreIndex", "SELECT id, title, author, price, stock FROM books IGNORE INDEX (idx_books_category_price)" + range);
        statements.put("noLeadingColumn", "SELECT id, title, author, price, stock FROM books WHERE price BETWEEN ? AND ?");
        List<Map<String, Object>> result = new ArrayList<>();
        statements.forEach((name, sql) -> {
            Object[] args = name.equals("noLeadingColumn")
                    ? new Object[]{minPrice, maxPrice} : new Object[]{category, minPrice, maxPrice};
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", name);
            item.put("sql", sql);
            item.put("params", args);
            item.put("plan", jdbc.queryForList("EXPLAIN " + sql, args));
            // EXPLAIN ANALYZE 真正执行一次，给出服务端 actual time；JDBC 计时取预热后 5 次中最快一次
            item.put("analyze", jdbc.queryForObject("EXPLAIN ANALYZE " + sql, String.class, args));
            int rows = jdbc.queryForList(sql, args).size();
            long best = Long.MAX_VALUE;
            for (int i = 0; i < 5; i++) {
                long started = System.nanoTime();
                jdbc.queryForList(sql, args);
                best = Math.min(best, System.nanoTime() - started);
            }
            item.put("rowsReturned", rows);
            item.put("elapsedMs", Math.round(best / 10_000.0) / 100.0);
            result.add(item);
        });
        return result;
    }

    public Book get(long id) {
        return jdbc.query("SELECT " + BOOK_COLUMNS + " FROM books WHERE id=?", mapper, id).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("书籍不存在"));
    }
    @Transactional
    public int changeStock(long id, int quantity, boolean decrease) {
        if (!RootContext.inGlobalTransaction()) throw new IllegalArgumentException("库存变更必须携带 Seata XID");
        if (quantity < 1) throw new IllegalArgumentException("数量必须大于 0");
        return decrease
                ? jdbc.update("UPDATE books SET stock=stock-? WHERE id=? AND stock>=?", quantity, id, quantity)
                : jdbc.update("UPDATE books SET stock=stock+? WHERE id=?", quantity, id);
    }
    @GlobalLock
    @Transactional
    public Book save(Book book) {
        if (book.getTitle() == null || book.getTitle().isBlank() || book.getAuthor() == null
                || book.getAuthor().isBlank() || book.getStock() == null || book.getStock() < 0
                || book.getPrice() == null || book.getPrice().signum() < 0)
            throw new IllegalArgumentException("书籍信息无效");
        // 空 ISBN 存 NULL：唯一索引允许多个 NULL，但不允许多个空串
        String isbn = book.getIsbn() == null || book.getIsbn().isBlank() ? null : book.getIsbn().trim();
        String category = book.getCategory() == null || book.getCategory().isBlank() ? "未分类" : book.getCategory().trim();
        Object[] values = {book.getTitle(), book.getAuthor(), isbn, book.getPrice(),
                book.getCover(), category, book.getPublisher(), book.getStock(), book.getDescription()};
        try {
            if (book.getId() == null) {
                var key = new GeneratedKeyHolder();
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement("INSERT INTO books "
                            + "(title,author,isbn,price,cover,category,publisher,stock,description) VALUES (?,?,?,?,?,?,?,?,?)",
                            Statement.RETURN_GENERATED_KEYS);
                    for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
                    return statement;
                }, key);
                book.setId(key.getKey().longValue());
            } else {
                var args = new ArrayList<>(java.util.Arrays.asList(values)); args.add(book.getId());
                if (jdbc.update("UPDATE books SET title=?,author=?,isbn=?,price=?,cover=?,category=?,publisher=?,stock=?,description=? WHERE id=?",
                        args.toArray()) == 0) throw new NoSuchElementException("书籍不存在");
            }
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new IllegalArgumentException("ISBN 已存在");
        }
        return get(book.getId());
    }
    @GlobalLock
    @Transactional
    public void delete(long id) { jdbc.update("DELETE FROM books WHERE id=?", id); }

    private static String escapeLike(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public record BookQuery(String category, BigDecimal minPrice, BigDecimal maxPrice, String keyword, int page, int size) {
        public BookQuery {
            category = blankToNull(category);
            keyword = blankToNull(keyword);
            if (page < 1) throw new IllegalArgumentException("页码必须从 1 开始");
            if (size < 1 || size > MAX_PAGE_SIZE) throw new IllegalArgumentException("每页条数必须在 1~" + MAX_PAGE_SIZE + " 之间");
            if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)
                throw new IllegalArgumentException("最低价不能高于最高价");
        }
        private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    }
    public record BookPage(List<Book> content, long total, int page, int size) { }
}

package org.sjtu.se.inventory;

import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalLock;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Statement;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class InventoryService {
    private final JdbcTemplate jdbc;
    private final BeanPropertyRowMapper<Book> mapper = new BeanPropertyRowMapper<>(Book.class);
    public InventoryService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public List<Book> list() { return jdbc.query("SELECT * FROM books ORDER BY id", mapper); }
    public Book get(long id) {
        return jdbc.query("SELECT * FROM books WHERE id=?", mapper, id).stream().findFirst()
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
        Object[] values = {book.getTitle(), book.getAuthor(), book.getIsbn(), book.getPrice(),
                book.getCover(), book.getCategory(), book.getPublisher(), book.getStock(), book.getDescription()};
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
            var args = new java.util.ArrayList<>(java.util.Arrays.asList(values)); args.add(book.getId());
            if (jdbc.update("UPDATE books SET title=?,author=?,isbn=?,price=?,cover=?,category=?,publisher=?,stock=?,description=? WHERE id=?",
                    args.toArray()) == 0) throw new NoSuchElementException("书籍不存在");
        }
        return get(book.getId());
    }
    @GlobalLock
    @Transactional
    public void delete(long id) { jdbc.update("DELETE FROM books WHERE id=?", id); }
}

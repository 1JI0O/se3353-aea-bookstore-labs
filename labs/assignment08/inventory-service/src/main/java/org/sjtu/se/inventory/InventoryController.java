package org.sjtu.se.inventory;

import org.apache.seata.core.context.RootContext;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/internal/books")
public class InventoryController {
    private final InventoryService inventory;
    public InventoryController(InventoryService inventory) { this.inventory = inventory; }
    @GetMapping public InventoryService.BookPage page(@RequestParam(required = false) String category,
                                                      @RequestParam(required = false) BigDecimal minPrice,
                                                      @RequestParam(required = false) BigDecimal maxPrice,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return inventory.page(new InventoryService.BookQuery(category, minPrice, maxPrice, keyword, page, size));
    }
    @GetMapping("/batch") public List<Book> batch(@RequestParam List<Long> ids) { return inventory.findByIds(ids); }
    @GetMapping("/categories") public List<String> categories() { return inventory.categories(); }
    @GetMapping("/explain") public List<Map<String, Object>> explain(@RequestParam String category,
                                                                    @RequestParam BigDecimal minPrice,
                                                                    @RequestParam BigDecimal maxPrice) {
        return inventory.explain(category, minPrice, maxPrice);
    }
    @GetMapping("/{id}") public Book get(@PathVariable long id) { return inventory.get(id); }
    @PostMapping public Book save(@RequestBody Book book) { return inventory.save(book); }
    @DeleteMapping("/{id}") public void delete(@PathVariable long id) { inventory.delete(id); }
    @PostMapping("/{id}/stock") public int stock(@PathVariable long id, @RequestBody StockChange request) {
        int before = inventory.get(id).getStock();
        int rows = inventory.changeStock(id, request.quantity(), request.decrease());
        // Service proxy has committed the local branch before returning here.
        LoggerFactory.getLogger(getClass()).info("INVENTORY_BRANCH_COMMITTED xid={} bookId={} before={} after={} rows={}",
                RootContext.getXID(), id, before, inventory.get(id).getStock(), rows);
        return rows;
    }
    @ExceptionHandler(NoSuchElementException.class) public ResponseEntity<?> missing(Exception ex) {
        return ResponseEntity.status(404).body(Map.of("message", ex.getMessage()));
    }
    @ExceptionHandler(IllegalArgumentException.class) public ResponseEntity<?> invalid(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
    }
    public record StockChange(int quantity, boolean decrease) { }
}

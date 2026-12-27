package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.dto.BookQuery;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.dto.PageResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.service.BookService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class BookServiceImpl implements BookService {

    static final int MAX_PAGE_SIZE = 100;

    private final BookRepository bookRepository;
    private final CartItemRepository cartItemRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookDetailCache cache;

    public BookServiceImpl(BookRepository bookRepository, CartItemRepository cartItemRepository,
                           OrderItemRepository orderItemRepository, BookDetailCache cache) {
        this.bookRepository = bookRepository;
        this.cartItemRepository = cartItemRepository;
        this.orderItemRepository = orderItemRepository;
        this.cache = cache;
    }

    @Override
    public PageResponse<Book> getBooks(BookQuery query) {
        if (query.page() < 1) {
            throw new IllegalArgumentException("页码必须从 1 开始");
        }
        if (query.size() < 1 || query.size() > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须在 1~" + MAX_PAGE_SIZE + " 之间");
        }
        if (isNegative(query.minPrice()) || isNegative(query.maxPrice())) {
            throw new IllegalArgumentException("价格不能为负数");
        }
        if (query.minPrice() != null && query.maxPrice() != null && query.minPrice().compareTo(query.maxPrice()) > 0) {
            throw new IllegalArgumentException("最低价不能高于最高价");
        }
        return bookRepository.findPage(new BookQuery(trimToNull(query.category()), query.minPrice(), query.maxPrice(),
                trimToNull(query.keyword()), query.page(), query.size()));
    }

    @Override
    public List<String> getCategories() {
        return bookRepository.findCategories();
    }

    @Override
    public List<Map<String, Object>> explainCategoryPriceQuery(String category, BigDecimal minPrice, BigDecimal maxPrice) {
        if (!StringUtils.hasText(category) || minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("请提供分类和有效的价格区间");
        }
        return bookRepository.explainCategoryPriceQuery(category.trim(), minPrice, maxPrice);
    }

    @Override
    public Optional<Book> getBookById(Long id) {
        // Cache-Aside 读路径：先查 Redis，未命中才经库存服务查 MySQL
        return cache.get(id, () -> bookRepository.findById(id));
    }

    @Override
    public Book createBook(BookRequest request) {
        Book book = new Book();
        applyRequest(book, request);
        return bookRepository.save(book);
    }

    @Override
    public Book updateBook(Long id, BookRequest request) {
        Book book = bookRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("书籍不存在"));
        applyRequest(book, request);
        return bookRepository.save(book);
    }

    @Override
    public void deleteBook(Long id) {
        if (!bookRepository.existsById(id)) {
            throw new IllegalArgumentException("书籍不存在");
        }
        if (cartItemRepository.existsByBookId(id) || orderItemRepository.existsByBookId(id)) {
            throw new IllegalArgumentException("该书存在购物车或订单记录，不能删除，可将库存改为 0 下架");
        }
        bookRepository.deleteById(id);
    }

    private static boolean isNegative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private void applyRequest(Book book, BookRequest request) {
        if (!StringUtils.hasText(request.getTitle())) {
            throw new IllegalArgumentException("书名不能为空");
        }
        if (!StringUtils.hasText(request.getAuthor())) {
            throw new IllegalArgumentException("作者不能为空");
        }
        if (request.getPrice() == null || request.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("价格不能为负数");
        }
        if (request.getStock() == null || request.getStock() < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }
        book.setTitle(request.getTitle().trim());
        book.setAuthor(request.getAuthor().trim());
        book.setIsbn(request.getIsbn());
        book.setPrice(request.getPrice());
        book.setCover(request.getCover());
        book.setCategory(request.getCategory());
        book.setPublisher(request.getPublisher());
        book.setStock(request.getStock());
        book.setDescription(request.getDescription());
    }
}

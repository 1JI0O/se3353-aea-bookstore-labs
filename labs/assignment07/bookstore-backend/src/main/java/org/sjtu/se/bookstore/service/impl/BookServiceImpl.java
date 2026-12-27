package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.dto.BookRequest;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.service.BookService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
public class BookServiceImpl implements BookService {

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
    public List<Book> getAllBooks() {
        return bookRepository.findAllBooks();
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

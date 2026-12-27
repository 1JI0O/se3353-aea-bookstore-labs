package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderItemResponse;
import org.sjtu.se.bookstore.dto.OrderResponse;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.Cart;
import org.sjtu.se.bookstore.entity.CartItem;
import org.sjtu.se.bookstore.entity.Order;
import org.sjtu.se.bookstore.entity.OrderItem;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.CartRepository;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.repository.OrderRepository;
import org.sjtu.se.bookstore.service.OrderService;
import org.sjtu.se.bookstore.service.RecommendationService;
import org.sjtu.se.bookstore.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OrderServiceImpl implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);
    private static final DateTimeFormatter ORDER_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final BookRepository bookRepository;
    private final UserService userService;
    private final RecommendationService recommendationService;

    public OrderServiceImpl(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                            CartRepository cartRepository, CartItemRepository cartItemRepository,
                            BookRepository bookRepository, UserService userService,
                            RecommendationService recommendationService) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.bookRepository = bookRepository;
        this.userService = userService;
        this.recommendationService = recommendationService;
    }

    @Override
    public List<OrderResponse> getOrders(Long userId) {
        userService.getUserById(userId);
        return searchOrders(userId, null, null, null);
    }

    @Override
    public List<OrderResponse> searchOrders(Long userId, LocalDateTime startAt, LocalDateTime endAt, String bookTitle) {
        userService.getUserById(userId);
        return orderRepository.searchOrders(userId, startAt, endAt, normalizeKeyword(bookTitle)).stream()
                .map(this::toOrderResponse)
                .toList();
    }

    @Override
    public List<OrderResponse> searchAllOrders(LocalDateTime startAt, LocalDateTime endAt, String bookTitle) {
        return orderRepository.searchOrders(null, startAt, endAt, normalizeKeyword(bookTitle)).stream()
                .map(this::toOrderResponse)
                .toList();
    }

    @Override
    @Transactional
    public OrderResponse createFromCart(Long userId, CheckoutRequest request) {
        userService.getUserById(userId);
        if (request.getCartItemIds() == null || request.getCartItemIds().isEmpty()) {
            throw new IllegalArgumentException("请选择要结算的购物车条目");
        }
        Cart cart = cartRepository.findByUserId(userId)
                .orElseThrow(() -> new IllegalArgumentException("购物车为空"));
        Set<Long> selectedIds = request.getCartItemIds().stream().collect(Collectors.toSet());
        List<CartItem> selectedItems = cartItemRepository.findByCartIdOrderById(cart.getId()).stream()
                .filter(item -> selectedIds.contains(item.getId()))
                .toList();
        if (selectedItems.size() != selectedIds.size()) {
            throw new IllegalArgumentException("购物车条目不存在");
        }

        Order order = createOrder(userId, selectedItems.stream()
                .map(item -> new OrderLine(item.getBookId(), item.getQuantity()))
                .toList());
        selectedItems.forEach(item -> cartItemRepository.deleteByIdAndCartId(item.getId(), cart.getId()));
        return toOrderResponse(order);
    }

    @Override
    @Transactional
    public OrderResponse createDirect(Long userId, CheckoutRequest request) {
        userService.getUserById(userId);
        if (request.getBookId() == null) {
            throw new IllegalArgumentException("请选择要购买的书籍");
        }
        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
        Order order = createOrder(userId, List.of(new OrderLine(request.getBookId(), request.getQuantity())));
        return toOrderResponse(order);
    }

    @Override
    @Transactional
    public OrderResponse cancelOrder(Long userId, Long orderId) {
        userService.getUserById(userId);
        Order order = orderRepository.findById(orderId)
                .filter(item -> item.getUserId().equals(userId))
                .orElseThrow(() -> new IllegalArgumentException("订单不存在"));
        if (!"pending".equals(order.getStatus())) {
            throw new IllegalArgumentException("只有待付款订单可以取消");
        }

        List<OrderItem> items = orderItemRepository.findByOrderIdOrderById(order.getId());
        for (OrderItem item : items) {
            bookRepository.increaseStock(item.getBookId(), item.getQuantity());
        }
        order.setStatus("cancelled");
        Order savedOrder = orderRepository.save(order);
        return toOrderResponse(savedOrder);
    }

    private Order createOrder(Long userId, List<OrderLine> lines) {
        Map<Long, Book> booksById = bookRepository.findAllBooks().stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));
        List<OrderItem> orderItems = lines.stream()
                .map(line -> toUnsavedOrderItem(line, booksById.get(line.bookId())))
                .toList();
        BigDecimal total = orderItems.stream()
                .map(OrderItem::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Order order = new Order();
        order.setOrderNo(generateOrderNo(userId));
        order.setUserId(userId);
        order.setStatus("pending");
        order.setTotalAmount(total);
        order.setCreatedAt(LocalDateTime.now());
        Order savedOrder = orderRepository.save(order);

        for (OrderItem item : orderItems) {
            int updatedRows = bookRepository.decreaseStock(item.getBookId(), item.getQuantity());
            if (updatedRows == 0) {
                throw new IllegalArgumentException("书籍库存不足");
            }
            item.setOrderId(savedOrder.getId());
            orderItemRepository.save(item);
        }

        // MySQL 订单成功后，尽力同步 (User)-[:PURCHASED]->(Book) 边至 Neo4j，确保推荐列表及时过滤新购图书。
        try {
            User buyer = userService.getUserById(userId);
            List<Book> boughtBooks = lines.stream()
                    .map(line -> booksById.get(line.bookId()))
                    .filter(book -> book != null)
                    .toList();
            recommendationService.syncPurchasedBooks(buyer.getId(), buyer.getUsername(), boughtBooks);
        } catch (RuntimeException exception) {
            log.warn("Order {} saved in MySQL, but syncing PURCHASED edges into Neo4j failed: {}",
                    savedOrder.getOrderNo(), exception.getMessage());
        }

        return savedOrder;
    }

    private OrderItem toUnsavedOrderItem(OrderLine line, Book book) {
        if (book == null) {
            throw new IllegalArgumentException("书籍不存在");
        }
        if (book.getStock() < line.quantity()) {
            throw new IllegalArgumentException("书籍库存不足");
        }
        BigDecimal subtotal = book.getPrice().multiply(BigDecimal.valueOf(line.quantity()));
        OrderItem item = new OrderItem();
        item.setBookId(book.getId());
        item.setTitle(book.getTitle());
        item.setAuthor(book.getAuthor());
        item.setCover(book.getCover());
        item.setUnitPrice(book.getPrice());
        item.setQuantity(line.quantity());
        item.setSubtotal(subtotal);
        return item;
    }

    private OrderResponse toOrderResponse(Order order) {
        List<OrderItemResponse> items = orderItemRepository.findByOrderIdOrderById(order.getId()).stream()
                .map(item -> new OrderItemResponse(
                        item.getId(),
                        item.getBookId(),
                        item.getTitle(),
                        item.getAuthor(),
                        item.getCover(),
                        item.getUnitPrice(),
                        item.getQuantity(),
                        item.getSubtotal()
                ))
                .toList();
        return new OrderResponse(
                order.getId(),
                order.getOrderNo(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                items
        );
    }

    private String generateOrderNo(Long userId) {
        return "ORD" + LocalDateTime.now().format(ORDER_NO_FORMAT) + userId + (System.nanoTime() % 100000);
    }

    private String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return keyword.trim();
    }

    private record OrderLine(Long bookId, Integer quantity) {
    }
}

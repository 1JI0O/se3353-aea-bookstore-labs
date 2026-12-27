package org.sjtu.se.bookstore.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.seata.core.context.RootContext;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.dto.OrderBookSnapshot;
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
import org.sjtu.se.bookstore.service.UserService;
import org.sjtu.se.bookstore.transaction.SimulatedOrderFailureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class OrderServiceImpl implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);

    private static final DateTimeFormatter ORDER_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ObjectMapper SNAPSHOT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<OrderBookSnapshot>> SNAPSHOT_TYPE = new TypeReference<>() { };

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final BookRepository bookRepository;
    private final UserService userService;
    private final long failurePauseMs;

    public OrderServiceImpl(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
                            CartRepository cartRepository, CartItemRepository cartItemRepository,
                            BookRepository bookRepository, UserService userService,
                            @Value("${bookstore.demo.failure-pause-ms}") long failurePauseMs) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.bookRepository = bookRepository;
        this.userService = userService;
        this.failurePauseMs = failurePauseMs;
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
        User user = userService.getUserById(userId);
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

        Order order = createOrder(user, selectedItems.stream()
                .map(item -> new OrderLine(item.getBookId(), item.getQuantity()))
                .toList(), request.isSimulateOrderFailure());
        selectedItems.forEach(item -> cartItemRepository.deleteByIdAndCartId(item.getId(), cart.getId()));
        return toOrderResponse(order);
    }

    @Override
    @Transactional
    public OrderResponse createDirect(Long userId, CheckoutRequest request) {
        User user = userService.getUserById(userId);
        if (request.getBookId() == null) {
            throw new IllegalArgumentException("请选择要购买的书籍");
        }
        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
        Order order = createOrder(user, List.of(new OrderLine(request.getBookId(), request.getQuantity())), request.isSimulateOrderFailure());
        return toOrderResponse(order);
    }

    @Override
    @GlobalTransactional(name = "cancel-order", rollbackFor = Exception.class)
    @Transactional
    public OrderResponse cancelOrder(Long userId, Long orderId) {
        userService.getUserById(userId);
        Order order = orderRepository.findByIdForUpdate(orderId)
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

    private Order createOrder(User user, List<OrderLine> lines, boolean simulateFailure) {
        Long userId = user.getId();
        List<OrderItem> orderItems = lines.stream()
                .map(line -> toUnsavedOrderItem(line, bookRepository.findById(line.bookId()).orElse(null)))
                .toList();
        BigDecimal total = orderItems.stream()
                .map(OrderItem::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Step 1: remote stock branches COMMIT locally before any order INSERT.
        for (OrderItem item : orderItems) {
            if (bookRepository.decreaseStock(item.getBookId(), item.getQuantity()) == 0)
                throw new IllegalArgumentException("书籍库存不足");
        }

        Order order = new Order();
        order.setOrderNo(generateOrderNo(userId));
        order.setUserId(userId);
        order.setStatus("pending");
        order.setTotalAmount(total);
        order.setCreatedAt(LocalDateTime.now());
        // 反范式化：把昵称和图书快照冗余写进订单主表，读订单列表时一次单表查询即可渲染。
        order.setUserNickname(user.getNickname());
        order.setItemCount(orderItems.size());
        order.setTotalQuantity(orderItems.stream().mapToInt(OrderItem::getQuantity).sum());
        order.setBookSnapshot(writeSnapshot(orderItems));
        // Step 2: write the order and its items into the order database.
        Order savedOrder = orderRepository.saveAndFlush(order);
        for (OrderItem item : orderItems) {
            item.setOrderId(savedOrder.getId());
            orderItemRepository.save(item);
        }
        orderItemRepository.flush();

        if (simulateFailure) {
            log.error("INJECT_ORDER_FAILURE xid={} orderId={} items={} (order rows flushed; remote inventory already committed)",
                    RootContext.getXID(), savedOrder.getId(), orderItems.size());
            // Observation window: lets the evidence script read the committed inventory branch and its undo_log.
            pauseBeforeFailure();
            throw new SimulatedOrderFailureException();
        }
        return savedOrder;
    }

    private void pauseBeforeFailure() {
        try {
            Thread.sleep(Math.max(0, failurePauseMs));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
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
        item.setIsbn(book.getIsbn());
        item.setCover(book.getCover());
        item.setUnitPrice(book.getPrice());
        item.setQuantity(line.quantity());
        item.setSubtotal(subtotal);
        return item;
    }

    /** 订单展示只读 orders 一张表：明细来自 book_snapshot，不再按订单逐个查询 order_items。 */
    private OrderResponse toOrderResponse(Order order) {
        List<OrderItemResponse> items = readSnapshot(order.getBookSnapshot()).stream()
                .map(book -> new OrderItemResponse(
                        null,
                        book.bookId(),
                        book.title(),
                        book.author(),
                        book.cover(),
                        book.unitPrice(),
                        book.quantity(),
                        book.subtotal()
                ))
                .toList();
        return new OrderResponse(
                order.getId(),
                order.getOrderNo(),
                order.getUserId(),
                order.getUserNickname(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getItemCount(),
                order.getTotalQuantity(),
                order.getCreatedAt(),
                items
        );
    }

    static String writeSnapshot(List<OrderItem> items) {
        List<OrderBookSnapshot> snapshot = items.stream()
                .map(item -> new OrderBookSnapshot(item.getBookId(), item.getTitle(), item.getAuthor(), item.getIsbn(),
                        item.getCover(), item.getUnitPrice(), item.getQuantity(), item.getSubtotal()))
                .toList();
        try {
            return SNAPSHOT_MAPPER.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("订单图书快照序列化失败", exception);
        }
    }

    static List<OrderBookSnapshot> readSnapshot(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return SNAPSHOT_MAPPER.readValue(json, SNAPSHOT_TYPE);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("订单图书快照解析失败", exception);
        }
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

package org.sjtu.se.bookstore.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.Order;
import org.sjtu.se.bookstore.entity.OrderItem;
import org.sjtu.se.bookstore.entity.User;
import org.mockito.ArgumentCaptor;
import org.sjtu.se.bookstore.dto.OrderBookSnapshot;
import org.sjtu.se.bookstore.dto.OrderResponse;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.CartRepository;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.repository.OrderRepository;
import org.sjtu.se.bookstore.service.UserService;
import org.sjtu.se.bookstore.transaction.SimulatedOrderFailureException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceImplTest {

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final OrderItemRepository orderItemRepository = mock(OrderItemRepository.class);
    private final BookRepository bookRepository = mock(BookRepository.class);
    private final UserService userService = mock(UserService.class);
    private final OrderServiceImpl orderService = new OrderServiceImpl(orderRepository, orderItemRepository,
            mock(CartRepository.class), mock(CartItemRepository.class), bookRepository, userService, 0);

    @org.junit.jupiter.api.BeforeEach
    void stubUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("demo");
        user.setNickname("书虫小明");
        when(userService.getUserById(1L)).thenReturn(user);
    }

    @Test
    void orderRowCarriesNicknameAndBookSnapshotSoListsNeedNoJoin() {
        Book book = book(4L, 10);
        book.setIsbn("9787536692930");
        book.setCover("/images/三体.jpg");
        when(bookRepository.findById(4L)).thenReturn(Optional.of(book));
        when(bookRepository.decreaseStock(4L, 2)).thenReturn(1);
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(20L);
            return order;
        });

        OrderResponse response = orderService.createDirect(1L, request(4L, 2, false));

        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).saveAndFlush(saved.capture());
        Order order = saved.getValue();
        assertEquals("书虫小明", order.getUserNickname());
        assertEquals(1, order.getItemCount());
        assertEquals(2, order.getTotalQuantity());
        assertEquals(List.of(new OrderBookSnapshot(4L, "三体", "刘慈欣", "9787536692930", "/images/三体.jpg",
                new BigDecimal("49.00"), 2, new BigDecimal("98.00"))), OrderServiceImpl.readSnapshot(order.getBookSnapshot()));
        ArgumentCaptor<OrderItem> item = ArgumentCaptor.forClass(OrderItem.class);
        verify(orderItemRepository).save(item.capture());
        assertEquals("9787536692930", item.getValue().getIsbn());

        // The response is rendered from the snapshot alone: no per-order order_items query.
        verify(orderItemRepository, never()).findByOrderIdOrderById(anyLong());
        assertEquals("书虫小明", response.getUserNickname());
        assertEquals("三体", response.getItems().get(0).getTitle());
        assertEquals(new BigDecimal("98.00"), response.getItems().get(0).getSubtotal());
    }

    @Test
    void laterBookChangesDoNotRewriteTheStoredSnapshot() {
        Order order = new Order();
        order.setBookSnapshot("[{\"bookId\":4,\"title\":\"三体（旧版）\",\"unitPrice\":39.00,\"quantity\":1,\"subtotal\":39.00}]");
        OrderBookSnapshot snapshot = OrderServiceImpl.readSnapshot(order.getBookSnapshot()).get(0);
        assertEquals("三体（旧版）", snapshot.title());
        assertEquals(new BigDecimal("39.00"), snapshot.unitPrice());
    }

    @Test
    void injectedFailureHappensAfterStockRpcAndOrderInsertWithoutManualCompensation() {
        when(bookRepository.findById(4L)).thenReturn(Optional.of(book(4L, 10)));
        when(bookRepository.decreaseStock(4L, 3)).thenReturn(1);
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(16L);
            return order;
        });

        assertThrows(SimulatedOrderFailureException.class,
                () -> orderService.createDirect(1L, request(4L, 3, true)));

        // Step 1 (inventory RPC) precedes step 2 (order rows); the exception comes after both.
        InOrder steps = inOrder(bookRepository, orderRepository, orderItemRepository);
        steps.verify(bookRepository).decreaseStock(4L, 3);
        steps.verify(orderRepository).saveAndFlush(any(Order.class));
        steps.verify(orderItemRepository).save(any(OrderItem.class));
        steps.verify(orderItemRepository).flush();
        // Restoring stock is Seata's job (undo_log), not the business code's.
        verify(bookRepository, never()).increaseStock(anyLong(), anyInt());
    }

    @Test
    void insufficientStockStopsBeforeAnyOrderIsWritten() {
        when(bookRepository.findById(4L)).thenReturn(Optional.of(book(4L, 10)));
        when(bookRepository.decreaseStock(4L, 3)).thenReturn(0);

        assertThrows(IllegalArgumentException.class,
                () -> orderService.createDirect(1L, request(4L, 3, false)));

        verify(orderRepository, never()).saveAndFlush(any(Order.class));
        verify(orderItemRepository, never()).save(any(OrderItem.class));
    }

    private static Book book(Long id, int stock) {
        Book book = new Book();
        book.setId(id);
        book.setTitle("三体");
        book.setAuthor("刘慈欣");
        book.setPrice(new BigDecimal("49.00"));
        book.setStock(stock);
        return book;
    }

    private static CheckoutRequest request(Long bookId, int quantity, boolean simulateFailure) {
        CheckoutRequest request = new CheckoutRequest();
        request.setBookId(bookId);
        request.setQuantity(quantity);
        request.setSimulateOrderFailure(simulateFailure);
        return request;
    }
}

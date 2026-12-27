package org.sjtu.se.bookstore.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.sjtu.se.bookstore.dto.CheckoutRequest;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.Order;
import org.sjtu.se.bookstore.entity.OrderItem;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.CartRepository;
import org.sjtu.se.bookstore.repository.OrderItemRepository;
import org.sjtu.se.bookstore.repository.OrderRepository;
import org.sjtu.se.bookstore.service.UserService;
import org.sjtu.se.bookstore.transaction.SimulatedOrderFailureException;

import java.math.BigDecimal;
import java.util.Optional;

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
    private final OrderServiceImpl orderService = new OrderServiceImpl(orderRepository, orderItemRepository,
            mock(CartRepository.class), mock(CartItemRepository.class), bookRepository, mock(UserService.class), 0);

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

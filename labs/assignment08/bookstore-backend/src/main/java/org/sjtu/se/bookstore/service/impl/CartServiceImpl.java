package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.AddCartItemRequest;
import org.sjtu.se.bookstore.dto.CartItemResponse;
import org.sjtu.se.bookstore.dto.CartResponse;
import org.sjtu.se.bookstore.dto.UpdateCartItemRequest;
import org.sjtu.se.bookstore.entity.Book;
import org.sjtu.se.bookstore.entity.Cart;
import org.sjtu.se.bookstore.entity.CartItem;
import org.sjtu.se.bookstore.repository.BookRepository;
import org.sjtu.se.bookstore.repository.CartItemRepository;
import org.sjtu.se.bookstore.repository.CartRepository;
import org.sjtu.se.bookstore.service.CartService;
import org.sjtu.se.bookstore.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CartServiceImpl implements CartService {

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final BookRepository bookRepository;
    private final UserService userService;

    public CartServiceImpl(CartRepository cartRepository, CartItemRepository cartItemRepository,
                           BookRepository bookRepository, UserService userService) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.bookRepository = bookRepository;
        this.userService = userService;
    }

    @Override
    @Transactional
    public CartResponse getCart(Long userId) {
        Cart cart = getOrCreateCart(userId);
        return buildCartResponse(cart);
    }

    @Override
    @Transactional
    public CartResponse addItem(Long userId, AddCartItemRequest request) {
        validateQuantity(request.getQuantity());
        Cart cart = getOrCreateCart(userId);
        Book book = bookRepository.findById(request.getBookId())
                .orElseThrow(() -> new IllegalArgumentException("书籍不存在"));
        if (book.getStock() < request.getQuantity()) {
            throw new IllegalArgumentException("书籍库存不足");
        }

        CartItem item = cartItemRepository.findByCartIdAndBookId(cart.getId(), book.getId())
                .orElseGet(() -> {
                    CartItem newItem = new CartItem();
                    newItem.setCartId(cart.getId());
                    newItem.setBookId(book.getId());
                    newItem.setQuantity(0);
                    newItem.setCreatedAt(LocalDateTime.now());
                    return newItem;
                });
        int nextQuantity = item.getQuantity() + request.getQuantity();
        if (book.getStock() < nextQuantity) {
            throw new IllegalArgumentException("书籍库存不足");
        }
        item.setQuantity(nextQuantity);
        item.setUpdatedAt(LocalDateTime.now());
        cartItemRepository.save(item);

        return buildCartResponse(cart);
    }

    @Override
    @Transactional
    public CartResponse updateItem(Long userId, Long itemId, UpdateCartItemRequest request) {
        validateQuantity(request.getQuantity());
        Cart cart = getOrCreateCart(userId);
        CartItem item = cartItemRepository.findById(itemId)
                .filter(cartItem -> cartItem.getCartId().equals(cart.getId()))
                .orElseThrow(() -> new IllegalArgumentException("购物车条目不存在"));
        Book book = bookRepository.findById(item.getBookId())
                .orElseThrow(() -> new IllegalArgumentException("书籍不存在"));
        if (book.getStock() < request.getQuantity()) {
            throw new IllegalArgumentException("书籍库存不足");
        }
        item.setQuantity(request.getQuantity());
        item.setUpdatedAt(LocalDateTime.now());
        cartItemRepository.save(item);

        return buildCartResponse(cart);
    }

    @Override
    @Transactional
    public CartResponse deleteItem(Long userId, Long itemId) {
        Cart cart = getOrCreateCart(userId);
        cartItemRepository.deleteByIdAndCartId(itemId, cart.getId());
        return buildCartResponse(cart);
    }

    private Cart getOrCreateCart(Long userId) {
        userService.getUserById(userId);
        return cartRepository.findByUserId(userId)
                .orElseGet(() -> {
                    Cart cart = new Cart();
                    cart.setUserId(userId);
                    cart.setCreatedAt(LocalDateTime.now());
                    cart.setUpdatedAt(LocalDateTime.now());
                    return cartRepository.save(cart);
                });
    }

    private CartResponse buildCartResponse(Cart cart) {
        List<CartItem> items = cartItemRepository.findByCartIdOrderById(cart.getId());
        Map<Long, Book> booksById = bookRepository.findByIds(items.stream().map(CartItem::getBookId).toList()).stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));

        List<CartItemResponse> itemResponses = items.stream()
                .map(item -> toCartItemResponse(item, booksById.get(item.getBookId())))
                .toList();
        BigDecimal total = itemResponses.stream()
                .map(CartItemResponse::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new CartResponse(cart.getId(), itemResponses, total);
    }

    private CartItemResponse toCartItemResponse(CartItem item, Book book) {
        if (book == null) {
            throw new IllegalArgumentException("购物车中存在已删除书籍");
        }
        BigDecimal subtotal = book.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
        return new CartItemResponse(
                item.getId(),
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getCover(),
                book.getPrice(),
                item.getQuantity(),
                book.getStock(),
                subtotal
        );
    }

    private void validateQuantity(Integer quantity) {
        if (quantity == null || quantity < 1) {
            throw new IllegalArgumentException("数量必须大于 0");
        }
    }
}

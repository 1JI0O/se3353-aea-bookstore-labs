package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.AddCartItemRequest;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.CartResponse;
import org.sjtu.se.bookstore.dto.UpdateCartItemRequest;
import org.sjtu.se.bookstore.service.CartService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/{userId}/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public CartResponse getCart(@PathVariable Long userId) {
        return cartService.getCart(userId);
    }

    @PostMapping("/items")
    public CartResponse addItem(@PathVariable Long userId, @RequestBody AddCartItemRequest request) {
        return cartService.addItem(userId, request);
    }

    @PatchMapping("/items/{itemId}")
    public CartResponse updateItem(@PathVariable Long userId, @PathVariable Long itemId,
                                   @RequestBody UpdateCartItemRequest request) {
        return cartService.updateItem(userId, itemId, request);
    }

    @DeleteMapping("/items/{itemId}")
    public CartResponse deleteItem(@PathVariable Long userId, @PathVariable Long itemId) {
        return cartService.deleteItem(userId, itemId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

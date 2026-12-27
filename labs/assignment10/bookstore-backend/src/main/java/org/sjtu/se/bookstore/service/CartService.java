package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.AddCartItemRequest;
import org.sjtu.se.bookstore.dto.CartResponse;
import org.sjtu.se.bookstore.dto.UpdateCartItemRequest;

public interface CartService {

    CartResponse getCart(Long userId);

    CartResponse addItem(Long userId, AddCartItemRequest request);

    CartResponse updateItem(Long userId, Long itemId, UpdateCartItemRequest request);

    CartResponse deleteItem(Long userId, Long itemId);
}

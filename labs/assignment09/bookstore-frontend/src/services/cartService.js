import { request } from './api.js'

function normalizeCartItem(item) {
  const price = Number(item.price ?? 0)
  const quantity = Number(item.quantity ?? 0)
  const stock = Number(item.stock ?? 0)
  return {
    ...item,
    id: String(item.id),
    bookId: String(item.bookId),
    price,
    quantity,
    stock,
    subtotal: Number(item.subtotal ?? price * quantity),
  }
}

function normalizeCart(cart) {
  const items = (cart.items ?? []).map(normalizeCartItem)
  return {
    ...cart,
    cartId: cart.cartId ? String(cart.cartId) : null,
    items,
    totalAmount: Number(cart.totalAmount ?? 0),
  }
}

export function getCart(userId) {
  return request(`/api/v1/users/${userId}/cart`).then(normalizeCart)
}

export function addCartItem(userId, payload) {
  return request(`/api/v1/users/${userId}/cart/items`, {
    method: 'POST',
    body: JSON.stringify(payload),
  }).then(normalizeCart)
}

export function updateCartItem(userId, itemId, payload) {
  return request(`/api/v1/users/${userId}/cart/items/${itemId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  }).then(normalizeCart)
}

export function deleteCartItem(userId, itemId) {
  return request(`/api/v1/users/${userId}/cart/items/${itemId}`, {
    method: 'DELETE',
  }).then(normalizeCart)
}

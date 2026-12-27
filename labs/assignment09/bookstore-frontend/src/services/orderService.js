import { request } from './api.js'
import { formatDateTime } from '../utils/format.js'

function normalizeOrderItem(item) {
  return {
    ...item,
    id: String(item.id),
    bookId: String(item.bookId),
    unitPrice: Number(item.unitPrice ?? 0),
    quantity: Number(item.quantity ?? 0),
    subtotal: Number(item.subtotal ?? 0),
  }
}

function normalizeOrder(order) {
  return {
    ...order,
    id: String(order.id),
    orderNo: order.orderNo ?? String(order.id),
    createdAtText: formatDateTime(order.createdAt),
    totalAmount: Number(order.totalAmount ?? 0),
    items: (order.items ?? []).map(normalizeOrderItem),
  }
}

export function getOrders(userId) {
  return request(`/api/v1/users/${userId}/orders`).then((orders) =>
    orders.map(normalizeOrder),
  )
}

export function searchOrders(userId, filters = {}) {
  const query = buildOrderQuery(filters)
  return request(`/api/v1/users/${userId}/orders${query}`).then((orders) =>
    orders.map(normalizeOrder),
  )
}

export function searchAllOrders(filters = {}) {
  const query = buildOrderQuery(filters)
  return request(`/api/v1/admin/orders${query}`).then((orders) =>
    orders.map(normalizeOrder),
  )
}

/** Synchronous checkout of selected cart items: payload is { cartItemIds }. */
export function createOrderFromCart(userId, cartItemIds) {
  return request(`/api/v1/users/${userId}/orders`, {
    method: 'POST',
    body: JSON.stringify({ cartItemIds }),
  }).then(normalizeOrder)
}

/** "Buy now" from the detail page: payload is { bookId, quantity }. */
export function createDirectOrder(userId, bookId, quantity = 1) {
  return request(`/api/v1/users/${userId}/orders/direct`, {
    method: 'POST',
    body: JSON.stringify({ bookId, quantity }),
  }).then(normalizeOrder)
}

export function cancelOrder(userId, orderId) {
  return request(`/api/v1/users/${userId}/orders/${orderId}/cancel`, {
    method: 'POST',
  }).then(normalizeOrder)
}

function buildOrderQuery(filters) {
  const params = new URLSearchParams()
  if (filters.startAt) {
    params.set('startAt', filters.startAt)
  }
  if (filters.endAt) {
    params.set('endAt', filters.endAt)
  }
  if (filters.bookTitle?.trim()) {
    params.set('bookTitle', filters.bookTitle.trim())
  }
  const query = params.toString()
  return query ? `?${query}` : ''
}

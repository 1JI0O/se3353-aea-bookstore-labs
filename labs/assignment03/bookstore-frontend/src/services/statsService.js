import { request } from './api.js'

function buildStatsQuery(filters = {}) {
  const params = new URLSearchParams()
  if (filters.startAt) {
    params.set('startAt', filters.startAt)
  }
  if (filters.endAt) {
    params.set('endAt', filters.endAt)
  }
  const query = params.toString()
  return query ? `?${query}` : ''
}

function normalizeBookStats(item) {
  return {
    ...item,
    bookId: String(item.bookId),
    quantity: Number(item.quantity ?? 0),
    amount: Number(item.amount ?? 0),
  }
}

function normalizeUserStats(item) {
  return {
    ...item,
    userId: String(item.userId),
    quantity: Number(item.quantity ?? 0),
    amount: Number(item.amount ?? 0),
  }
}

export function getAdminBookStats(filters) {
  return request(`/api/v1/admin/stats/books${buildStatsQuery(filters)}`).then((items) =>
    items.map(normalizeBookStats),
  )
}

export function getAdminUserStats(filters) {
  return request(`/api/v1/admin/stats/users${buildStatsQuery(filters)}`).then((items) =>
    items.map(normalizeUserStats),
  )
}

export function getCustomerBookStats(userId, filters) {
  return request(`/api/v1/users/${userId}/stats/books${buildStatsQuery(filters)}`).then((items) =>
    items.map(normalizeBookStats),
  )
}

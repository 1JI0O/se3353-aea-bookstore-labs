import { request } from './api.js'

function buildQuery(params = {}) {
  const search = new URLSearchParams()
  if (params.username) {
    search.set('username', params.username)
  }
  if (params.limit) {
    search.set('limit', String(params.limit))
  }
  const qs = search.toString()
  return qs ? `?${qs}` : ''
}

export function getRecommendedBooks(params = {}) {
  return request(`/api/recommend/books${buildQuery(params)}`)
}

export function getRecommendationOverview(params = {}) {
  return request(`/api/recommend/overview${buildQuery(params)}`)
}

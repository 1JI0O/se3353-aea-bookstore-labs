import { request } from './api.js'

export function semanticSearchBooks({ query, topK = 6, category, minPrice, maxPrice }) {
  const params = new URLSearchParams()
  params.set('query', query)
  if (topK != null && topK !== '') {
    params.set('topK', String(topK))
  }
  if (category && category !== '全部') {
    params.set('category', category)
  }
  if (minPrice != null && minPrice !== '') {
    params.set('minPrice', String(minPrice))
  }
  if (maxPrice != null && maxPrice !== '') {
    params.set('maxPrice', String(maxPrice))
  }
  return request(`/api/books/semantic-search?${params.toString()}`)
}

export function getSemanticSearchStatus() {
  return request('/api/books/semantic-search/status')
}

export function syncBookVectors() {
  return request('/api/admin/books/vectors/sync', { method: 'POST' })
}

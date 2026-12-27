import { request } from './api.js'

function normalizeBook(book) {
  const stock = Number(book.stock ?? 0)
  return {
    ...book,
    id: String(book.id),
    isbn: book.isbn ?? '',
    price: Number(book.price ?? 0),
    stock,
    stockText: stock > 0 ? `有货（库存 ${stock} 件）` : '暂时缺货',
  }
}

/**
 * Server-side paged book query. category + minPrice/maxPrice is answered by the composite
 * index idx_books_category_price (category, price); the catalog holds 100k books.
 */
export function getBooks({ category, minPrice, maxPrice, keyword, page = 1, size = 20 } = {}) {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (category) params.set('category', category)
  if (minPrice !== undefined && minPrice !== null && minPrice !== '') params.set('minPrice', String(minPrice))
  if (maxPrice !== undefined && maxPrice !== null && maxPrice !== '') params.set('maxPrice', String(maxPrice))
  if (keyword) params.set('keyword', keyword)
  return request(`/api/v1/books?${params}`).then((result) => ({
    ...result,
    content: result.content.map(normalizeBook),
  }))
}

export function getCategories() {
  return request('/api/v1/book-categories')
}

export function explainCategoryPriceQuery({ category, minPrice, maxPrice }) {
  const params = new URLSearchParams({ category, minPrice: String(minPrice), maxPrice: String(maxPrice) })
  return request(`/api/v1/admin/db/books-explain?${params}`)
}

export function getBook(id) {
  return request(`/api/v1/books/${id}`).then(normalizeBook)
}

export function createBook(payload) {
  return request('/api/v1/admin/books', {
    method: 'POST',
    body: JSON.stringify(payload),
  }).then(normalizeBook)
}

export function updateBook(id, payload) {
  return request(`/api/v1/admin/books/${id}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  }).then(normalizeBook)
}

export function deleteBook(id) {
  return request(`/api/v1/admin/books/${id}`, {
    method: 'DELETE',
  })
}

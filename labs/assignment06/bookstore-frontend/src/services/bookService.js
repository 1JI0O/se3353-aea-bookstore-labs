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

export function getBooks() {
  return request('/api/v1/books').then((books) => books.map(normalizeBook))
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

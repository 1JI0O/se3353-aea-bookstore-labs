import { request } from './api.js'
import { formatDateTime } from '../utils/format.js'

function normalizeReview(review) {
  return {
    ...review,
    createdAtText: formatDateTime(review.createdAt),
    replies: (review.replies ?? []).map((reply) => ({
      ...reply,
      createdAtText: formatDateTime(reply.createdAt),
    })),
  }
}

export function getReviews(bookId) {
  return request(`/api/v1/books/${bookId}/reviews`).then((reviews) => reviews.map(normalizeReview))
}

/** { bookId, reviewCount, averageRating, totalReplies } computed by the MongoDB aggregation pipeline. */
export function getReviewStats(bookId) {
  return request(`/api/v1/books/${bookId}/reviews/stats`)
}

export function createReview(bookId, { rating, content }) {
  return request(`/api/v1/books/${bookId}/reviews`, {
    method: 'POST',
    body: JSON.stringify({ rating, content }),
  }).then(normalizeReview)
}

export function addReply(reviewId, { content, replyTo }) {
  return request(`/api/v1/reviews/${reviewId}/replies`, {
    method: 'POST',
    body: JSON.stringify({ content, replyTo: replyTo || null }),
  }).then(normalizeReview)
}

export function deleteReview(reviewId) {
  return request(`/api/v1/reviews/${reviewId}`, { method: 'DELETE' })
}

export function deleteReply(reviewId, replyId) {
  return request(`/api/v1/reviews/${reviewId}/replies/${replyId}`, { method: 'DELETE' }).then(normalizeReview)
}

/** Admin: pipeline stages as sent to MongoDB, raw result, timing and explain() summary. */
export function runReviewPipeline(bookId) {
  return request(`/api/v1/admin/reviews/pipeline?bookId=${encodeURIComponent(bookId)}`)
}

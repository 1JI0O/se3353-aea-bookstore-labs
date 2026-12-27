import { request } from './api.js'

export function registerUser(payload) {
  return request('/api/v1/users/register', {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function loginUser(payload) {
  return request('/api/v1/users/login', {
    method: 'POST',
    body: JSON.stringify(payload),
  }).then((response) => response.data)
}

export function getUsers() {
  return request('/api/v1/users')
}

export function setUserEnabled(userId, enabled) {
  return request(`/api/v1/users/${userId}/${enabled ? 'enable' : 'disable'}`, {
    method: 'POST',
  }).then((response) => response.data)
}

/** Persists users.nickname; orders keep the nickname snapshot taken when they were placed. */
export function updateProfile(userId, payload) {
  return request(`/api/v1/users/${userId}/profile`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  }).then((response) => response.data)
}

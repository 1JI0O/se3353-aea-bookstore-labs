import { getAccessToken, clearCurrentUser } from './authService.js'

export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8098'

export function authHeaders() {
  const token = getAccessToken()
  return token ? { Authorization: `Bearer ${token}` } : {}
}

export function redirectToLoginIfUnauthorized(response, path = '') {
  if (response.status === 401) {
    clearCurrentUser()
    if (window.location.pathname !== '/login' && !path.endsWith('/login')) {
      window.location.assign('/login')
    }
  }
}

export async function request(path, options = {}) {
  const { data } = await requestWithStatus(path, options)
  return data
}

/** Like request(), but also returns the HTTP status (e.g. 202 Accepted for queued orders). */
export async function requestWithStatus(path, options = {}) {
  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...options,
    credentials: 'omit',
    headers: {
      'Content-Type': 'application/json',
      ...authHeaders(),
      ...(options.headers ?? {}),
    },
  })

  if (!response.ok) {
    redirectToLoginIfUnauthorized(response, path)
    const text = await response.text()
    try {
      const data = JSON.parse(text)
      throw new Error(data.message || `请求失败：${response.status}`)
    } catch (err) {
      if (err instanceof SyntaxError) {
        throw new Error(text || `请求失败：${response.status}`)
      }
      throw err
    }
  }

  if (response.status === 204) {
    return { status: response.status, data: null }
  }

  return { status: response.status, data: await response.json() }
}

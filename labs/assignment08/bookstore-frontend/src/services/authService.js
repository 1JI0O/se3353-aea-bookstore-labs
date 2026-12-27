const CURRENT_USER_KEY = 'bookstore.currentUser'
const ACCESS_TOKEN_KEY = 'bookstore.accessToken'
const EXPIRES_AT_KEY = 'bookstore.expiresAt'

export function getAccessToken() {
  const token = window.localStorage.getItem(ACCESS_TOKEN_KEY)
  const expiresAt = Number(window.localStorage.getItem(EXPIRES_AT_KEY))
  if (!token || !expiresAt || Date.now() >= expiresAt) {
    clearCurrentUser()
    return null
  }
  return token
}

export function getCurrentUser() {
  if (!getAccessToken()) return null
  const raw = window.localStorage.getItem(CURRENT_USER_KEY)
  if (!raw) {
    return null
  }

  try {
    return JSON.parse(raw)
  } catch {
    clearCurrentUser()
    return null
  }
}

export function setCurrentUser(user, accessToken, expiresIn) {
  window.localStorage.setItem(CURRENT_USER_KEY, JSON.stringify(user))
  // ProfilePage also updates local profile data; it must preserve the existing JWT.
  if (accessToken && expiresIn > 0) {
    window.localStorage.setItem(ACCESS_TOKEN_KEY, accessToken)
    window.localStorage.setItem(EXPIRES_AT_KEY, String(Date.now() + expiresIn * 1000))
  }
}

export function clearCurrentUser() {
  window.localStorage.removeItem(CURRENT_USER_KEY)
  window.localStorage.removeItem(ACCESS_TOKEN_KEY)
  window.localStorage.removeItem(EXPIRES_AT_KEY)
}

export function getUserInitial(user) {
  return (user?.nickname || user?.username)?.trim()?.slice(0, 1)?.toUpperCase() || 'U'
}

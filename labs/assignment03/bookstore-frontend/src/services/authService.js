const CURRENT_USER_KEY = 'bookstore.currentUser'

export function getCurrentUser() {
  const raw = window.localStorage.getItem(CURRENT_USER_KEY)
  if (!raw) {
    return null
  }

  try {
    return JSON.parse(raw)
  } catch {
    window.localStorage.removeItem(CURRENT_USER_KEY)
    return null
  }
}

export function setCurrentUser(user) {
  window.localStorage.setItem(CURRENT_USER_KEY, JSON.stringify(user))
}

export function clearCurrentUser() {
  window.localStorage.removeItem(CURRENT_USER_KEY)
}

export function getUserInitial(user) {
  return user?.username?.trim()?.slice(0, 1)?.toUpperCase() || 'U'
}

import { Navigate, Outlet } from 'react-router-dom'
import { getCurrentUser } from '../services/authService.js'

function RequireRole({ role, fallback = '/books' }) {
  const currentUser = getCurrentUser()

  if (!currentUser) {
    return <Navigate to="/login" replace />
  }

  if (currentUser.role !== role) {
    return <Navigate to={fallback} replace />
  }

  return <Outlet />
}

export default RequireRole

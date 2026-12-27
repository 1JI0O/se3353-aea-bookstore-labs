import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { getCurrentUser } from '../services/authService.js'

function RequireAuth() {
  const location = useLocation()
  const currentUser = getCurrentUser()

  if (!currentUser) {
    return <Navigate to="/login" replace state={{ from: location }} />
  }

  return <Outlet />
}

export default RequireAuth

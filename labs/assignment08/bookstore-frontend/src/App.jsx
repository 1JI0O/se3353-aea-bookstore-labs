import { Navigate, Route, Routes } from 'react-router-dom'
import AppLayout from './components/AppLayout.jsx'
import BookDetailPage from './pages/BookDetailPage.jsx'
import BookListPage from './pages/BookListPage.jsx'
import CartPage from './pages/CartPage.jsx'
import RequireAuth from './components/RequireAuth.jsx'
import RequireRole from './components/RequireRole.jsx'
import LoginPage from './pages/LoginPage.jsx'
import OrderPage from './pages/OrderPage.jsx'
import ProfilePage from './pages/ProfilePage.jsx'
import RegisterPage from './pages/RegisterPage.jsx'
import AdminBookPage from './pages/AdminBookPage.jsx'
import AdminOrderPage from './pages/AdminOrderPage.jsx'
import AdminStatsPage from './pages/AdminStatsPage.jsx'
import AdminUserPage from './pages/AdminUserPage.jsx'
import CustomerStatsPage from './pages/CustomerStatsPage.jsx'
import AdminDbExplainPage from './pages/AdminDbExplainPage.jsx'

import TransactionDemoPage from './pages/TransactionDemoPage.jsx'
import GovernanceDemoPage from './pages/GovernanceDemoPage.jsx'

function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />
      <Route element={<AppLayout />}>
        <Route path="/" element={<Navigate to="/login" replace />} />
        <Route element={<RequireAuth />}>
          <Route path="/books" element={<BookListPage />} />
          <Route path="/books/:id" element={<BookDetailPage />} />
          <Route path="/cart" element={<CartPage />} />
          <Route path="/orders" element={<OrderPage />} />
          <Route path="/transactions" element={<TransactionDemoPage />} />
          <Route path="/governance" element={<GovernanceDemoPage />} />
          <Route path="/stats" element={<CustomerStatsPage />} />
          <Route element={<RequireRole role="ADMIN" />}>
            <Route path="/admin/books" element={<AdminBookPage />} />
            <Route path="/admin/users" element={<AdminUserPage />} />
            <Route path="/admin/orders" element={<AdminOrderPage />} />
            <Route path="/admin/stats" element={<AdminStatsPage />} />
            <Route path="/admin/db-explain" element={<AdminDbExplainPage />} />
          </Route>
          <Route path="/profile" element={<ProfilePage />} />
        </Route>
        <Route path="*" element={<Navigate to="/login" replace />} />
      </Route>
    </Routes>
  )
}

export default App

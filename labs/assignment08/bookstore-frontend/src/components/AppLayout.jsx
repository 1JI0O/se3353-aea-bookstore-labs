import { useEffect, useState } from 'react'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import { Avatar, Button, Dropdown, Input, Layout, Menu, Space } from 'antd'
import {
  HomeOutlined,
  ShoppingCartOutlined,
  FileTextOutlined,
  UserOutlined,
  TeamOutlined,
  BookOutlined,
  BarChartOutlined,
  DatabaseOutlined,
} from '@ant-design/icons'
import { clearCurrentUser, getCurrentUser, getUserInitial } from '../services/authService.js'
import { OrderQueueProvider } from '../context/OrderQueueContext.jsx'
import OrderQueuePanel from './OrderQueuePanel.jsx'
import './AppLayout.css'

const { Sider, Header, Content } = Layout

const customerMenuItems = [
  { key: '/books', icon: <HomeOutlined />, label: '书籍列表' },
  { key: '/cart', icon: <ShoppingCartOutlined />, label: '我的购物车' },
  { key: '/orders', icon: <FileTextOutlined />, label: '我的订单' },
  { key: '/stats', icon: <BarChartOutlined />, label: '我的统计' },
  { key: '/transactions', icon: <FileTextOutlined />, label: '分布式事务验证' },
  { key: '/governance', icon: <BarChartOutlined />, label: '缓存与限流验证' },
  { key: '/profile', icon: <UserOutlined />, label: '个人信息' },
]

const adminMenuItems = [
  { key: '/books', icon: <HomeOutlined />, label: '书籍列表' },
  { key: '/admin/books', icon: <BookOutlined />, label: '书籍管理' },
  { key: '/admin/users', icon: <TeamOutlined />, label: '用户管理' },
  { key: '/admin/orders', icon: <FileTextOutlined />, label: '订单管理' },
  { key: '/admin/stats', icon: <BarChartOutlined />, label: '统计报表' },
  { key: '/admin/db-explain', icon: <DatabaseOutlined />, label: '索引与执行计划' },
  { key: '/transactions', icon: <FileTextOutlined />, label: '分布式事务验证' },
  { key: '/governance', icon: <BarChartOutlined />, label: '缓存与限流验证' },
  { key: '/profile', icon: <UserOutlined />, label: '个人信息' },
]

function AppLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const [keyword, setKeyword] = useState('')
  const currentUser = getCurrentUser()
  const menuItems = currentUser?.role === 'ADMIN' ? adminMenuItems : customerMenuItems

  const isBooksRoute = location.pathname.startsWith('/books')

  const selectedKey =
    menuItems.find((item) => location.pathname.startsWith(item.key))?.key ||
    '/books'

  useEffect(() => {
    const searchParams = new URLSearchParams(location.search)
    setKeyword(isBooksRoute ? searchParams.get('q') ?? '' : '')
  }, [isBooksRoute, location.search])

  const handleSearch = (value) => {
    const nextKeyword = value.trim()
    const nextPath = nextKeyword
      ? `/books?q=${encodeURIComponent(nextKeyword)}`
      : '/books'

    navigate(nextPath)
  }

  const handleKeywordChange = (event) => {
    const nextValue = event.target.value
    setKeyword(nextValue)

    if (!nextValue.trim() && isBooksRoute && location.search) {
      navigate('/books', { replace: true })
    }
  }

  const handleUserMenuClick = ({ key }) => {
    if (key === 'profile') {
      navigate('/profile')
      return
    }
    if (key === 'logout') {
      clearCurrentUser()
      navigate('/login', { replace: true })
    }
  }

  return (
    <OrderQueueProvider>
      <Layout style={{ minHeight: '100vh' }}>
        <Sider width={200} theme="light" className="app-sider">
          <div className="app-logo">
            <span className="app-logo-icon">📚</span>
            <span>书香书店</span>
          </div>
          <Menu
            mode="inline"
            selectedKeys={[selectedKey]}
            items={menuItems}
            onClick={({ key }) => navigate(key)}
            style={{ borderRight: 'none', marginTop: 8 }}
          />
        </Sider>

        <Layout style={{ marginLeft: 200 }}>
          <Header className="app-header">
            <Input.Search
              placeholder="搜索书名..."
              value={keyword}
              allowClear
              enterButton="搜索"
              onChange={handleKeywordChange}
              onSearch={handleSearch}
              style={{ width: 320 }}
            />
            {currentUser ? (
              <Dropdown
                menu={{
                  items: [
                    { key: 'profile', label: '个人信息' },
                    { key: 'logout', danger: true, label: '退出登录' },
                  ],
                  onClick: handleUserMenuClick,
                }}
                trigger={['click']}
              >
                <Space style={{ cursor: 'pointer' }}>
                  <span className="app-username">Hi, {currentUser.nickname || currentUser.username}</span>
                  <Avatar style={{ backgroundColor: '#4263eb' }}>
                    {getUserInitial(currentUser)}
                  </Avatar>
                </Space>
              </Dropdown>
            ) : (
              <Button type="primary" onClick={() => navigate('/login')}>
                登录
              </Button>
            )}
          </Header>

          <Content style={{ padding: 28 }}>
            <Outlet />
          </Content>
        </Layout>
      </Layout>
      <OrderQueuePanel />
    </OrderQueueProvider>
  )
}

export default AppLayout

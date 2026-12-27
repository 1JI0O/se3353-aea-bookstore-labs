import { useEffect, useState } from 'react'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import { Avatar, Button, Dropdown, Input, Layout, Menu, Space, Switch, Tooltip } from 'antd'
import {
  HomeOutlined,
  ShoppingCartOutlined,
  FileTextOutlined,
  UserOutlined,
  TeamOutlined,
  BookOutlined,
  BarChartOutlined,
  BulbOutlined,
} from '@ant-design/icons'
import { clearCurrentUser, getCurrentUser, getUserInitial } from '../services/authService.js'
import './AppLayout.css'

const { Sider, Header, Content } = Layout

const customerMenuItems = [
  { key: '/books', icon: <HomeOutlined />, label: '书籍列表' },
  { key: '/semantic-search', icon: <BulbOutlined />, label: 'AI 语义搜书' },
  { key: '/cart', icon: <ShoppingCartOutlined />, label: '我的购物车' },
  { key: '/orders', icon: <FileTextOutlined />, label: '我的订单' },
  { key: '/stats', icon: <BarChartOutlined />, label: '我的统计' },
  { key: '/profile', icon: <UserOutlined />, label: '个人信息' },
]

const adminMenuItems = [
  { key: '/books', icon: <HomeOutlined />, label: '书籍列表' },
  { key: '/semantic-search', icon: <BulbOutlined />, label: 'AI 语义搜书' },
  { key: '/admin/books', icon: <BookOutlined />, label: '书籍管理' },
  { key: '/admin/users', icon: <TeamOutlined />, label: '用户管理' },
  { key: '/admin/orders', icon: <FileTextOutlined />, label: '订单管理' },
  { key: '/admin/stats', icon: <BarChartOutlined />, label: '统计报表' },
  { key: '/profile', icon: <UserOutlined />, label: '个人信息' },
]

function AppLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const [keyword, setKeyword] = useState('')
  const [aiMode, setAiMode] = useState(false)
  const currentUser = getCurrentUser()
  const menuItems = currentUser?.role === 'ADMIN' ? adminMenuItems : customerMenuItems

  const isBooksRoute = location.pathname === '/books'
  const isSemanticRoute = location.pathname.startsWith('/semantic-search')

  const selectedKey =
    menuItems.find((item) => location.pathname.startsWith(item.key))?.key ||
    '/books'

  useEffect(() => {
    const searchParams = new URLSearchParams(location.search)
    if (isSemanticRoute) {
      setAiMode(true)
      setKeyword(searchParams.get('q') ?? '')
    } else if (isBooksRoute) {
      setAiMode(searchParams.get('mode') === 'semantic')
      setKeyword(searchParams.get('q') ?? '')
    } else {
      setKeyword('')
    }
  }, [isBooksRoute, isSemanticRoute, location.search])

  const handleToggleAiMode = (checked) => {
    setAiMode(checked)
    if (isBooksRoute) {
      const nextParams = new URLSearchParams(location.search)
      if (checked) {
        nextParams.set('mode', 'semantic')
      } else {
        nextParams.delete('mode')
        nextParams.delete('category')
        nextParams.delete('maxPrice')
      }
      const queryStr = nextParams.toString()
      navigate(queryStr ? `/books?${queryStr}` : '/books', { replace: true })
    }
  }

  const handleSearch = (value) => {
    const nextKeyword = value.trim()
    if (aiMode) {
      if (!nextKeyword) {
        navigate('/books?mode=semantic')
        return
      }
      const params = new URLSearchParams()
      params.set('mode', 'semantic')
      params.set('q', nextKeyword)
      navigate(`/books?${params.toString()}`)
      return
    }
    const nextPath = nextKeyword
      ? `/books?q=${encodeURIComponent(nextKeyword)}`
      : '/books'
    navigate(nextPath)
  }

  const handleKeywordChange = (event) => {
    const nextValue = event.target.value
    setKeyword(nextValue)

    if (!nextValue.trim() && isBooksRoute && location.search && !aiMode) {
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
          <div className="app-search-group">
            <Input.Search
              placeholder={
                aiMode
                  ? 'AI 语义搜书：用自然语言描述想看的书...'
                  : '关键词搜索书名...'
              }
              value={keyword}
              allowClear
              enterButton={aiMode ? 'AI 搜书' : '搜索'}
              onChange={handleKeywordChange}
              onSearch={handleSearch}
              style={{ width: aiMode ? 410 : 320, transition: 'width 0.2s ease' }}
              data-testid="header-search-input"
            />
            <Tooltip title="开启后基于 Milvus 向量检索与 Embedding 模型理解自然语言意图">
              <Space size={6} className={`app-ai-switch ${aiMode ? 'active' : ''}`}>
                <BulbOutlined />
                <span>AI 语义搜书</span>
                <Switch
                  size="small"
                  checked={aiMode}
                  onChange={handleToggleAiMode}
                  data-testid="header-ai-toggle"
                />
              </Space>
            </Tooltip>
          </div>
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
                <span className="app-username">Hi, {currentUser.username}</span>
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
  )
}

export default AppLayout

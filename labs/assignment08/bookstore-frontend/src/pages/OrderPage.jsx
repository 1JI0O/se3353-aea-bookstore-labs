import { useEffect, useRef, useState } from 'react'
import {
  Alert,
  Button,
  Card,
  DatePicker,
  Divider,
  Empty,
  Form,
  Input,
  Skeleton,
  Space,
  Tag,
  Typography,
  message,
} from 'antd'
import { Link } from 'react-router-dom'
import { getCurrentUser } from '../services/authService.js'
import { cancelOrder, searchOrders } from '../services/orderService.js'
import { useOrderQueue } from '../context/OrderQueueContext.jsx'
import { formatCurrency } from '../utils/format.js'
import './OrderPage.css'

const statusTagMap = {
  pending: { color: 'orange', text: '待付款' },
  paid: { color: 'green', text: '已付款' },
  shipped: { color: 'blue', text: '已发货' },
  cancelled: { color: 'default', text: '已取消' },
}

function toOrderFilters(values = {}) {
  const range = values.range ?? []
  return {
    bookTitle: values.bookTitle,
    startAt: range[0]?.startOf('day').format('YYYY-MM-DDTHH:mm:ss'),
    endAt: range[1]?.endOf('day').format('YYYY-MM-DDTHH:mm:ss'),
  }
}

function OrderPage() {
  const currentUser = getCurrentUser()
  const [orders, setOrders] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [cancellingId, setCancellingId] = useState('')
  const [form] = Form.useForm()
  const { settledCount } = useOrderQueue()
  const seenSettledCount = useRef(settledCount)

  useEffect(() => {
    let ignore = false

    loadOrders()
    return () => {
      ignore = true
    }

    async function loadOrders() {
      try {
        setLoading(true)
        const data = await searchOrders(currentUser.id)
        if (!ignore) {
          setOrders(data)
          setError('')
        }
      } catch (err) {
        if (!ignore) {
          setOrders([])
          setError(err.message || '订单加载失败')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }
  }, [currentUser.id])

  // When a queued order finishes, reload quietly with the current filters so it shows up
  // without a manual refresh and without replacing the form by the loading skeleton.
  useEffect(() => {
    if (settledCount === seenSettledCount.current) {
      return undefined
    }
    seenSettledCount.current = settledCount
    let ignore = false
    searchOrders(currentUser.id, toOrderFilters(form.getFieldsValue()))
      .then((data) => {
        if (!ignore) setOrders(data)
      })
      .catch(() => {})
    return () => {
      ignore = true
    }
  }, [settledCount, currentUser.id, form])

  if (loading) {
    return <Skeleton active paragraph={{ rows: 8 }} />
  }

  const handleSearch = async (values = {}) => {
    try {
      setLoading(true)
      const data = await searchOrders(currentUser.id, toOrderFilters(values))
      setOrders(data)
      setError('')
    } catch (err) {
      setOrders([])
      setError(err.message || '订单加载失败')
    } finally {
      setLoading(false)
    }
  }

  const handleCancelOrder = async (orderId) => {
    try {
      setCancellingId(orderId)
      const nextOrder = await cancelOrder(currentUser.id, orderId)
      setOrders((prev) =>
        prev.map((order) => (order.id === orderId ? nextOrder : order)),
      )
      message.success('订单已取消')
    } catch (err) {
      message.error(err.message || '取消订单失败')
    } finally {
      setCancellingId('')
    }
  }

  return (
    <>
      <Typography.Title level={4}>我的订单</Typography.Title>

      <Form form={form} layout="inline" onFinish={handleSearch} style={{ marginBottom: 16 }}>
        <Form.Item name="range">
          <DatePicker.RangePicker />
        </Form.Item>
        <Form.Item name="bookTitle">
          <Input placeholder="书名过滤" allowClear />
        </Form.Item>
        <Form.Item>
          <Space>
            <Button type="primary" htmlType="submit">搜索</Button>
            <Button onClick={() => { form.resetFields(); handleSearch() }}>重置</Button>
          </Space>
        </Form.Item>
      </Form>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="订单加载失败"
          description={error}
          action={
            <Button size="small" onClick={() => window.location.reload()}>
              重试
            </Button>
          }
          style={{ marginBottom: 20 }}
        />
      ) : null}

      {!error && orders.length === 0 ? (
        <Empty description="还没有订单">
          <Button type="primary">
            <Link to="/books">去挑选书籍</Link>
          </Button>
        </Empty>
      ) : null}

      <div className="order-list">
        {orders.map((order) => {
          const tagInfo = statusTagMap[order.status] || {
            color: 'default',
            text: order.statusText,
          }
          return (
            <Card
              key={order.id}
              title={
                <Space direction="vertical" size={2}>
                  <Typography.Text type="secondary" className="order-id">
                    订单号：{order.orderNo}
                  </Typography.Text>
                  <Typography.Text type="secondary" className="order-time">
                    下单人：{order.userNickname} · 共 {order.itemCount} 种 {order.totalQuantity} 册
                  </Typography.Text>
                  {order.createdAtText ? (
                    <Typography.Text type="secondary" className="order-time">
                      下单时间：{order.createdAtText}
                    </Typography.Text>
                  ) : null}
                </Space>
              }
              extra={<Tag color={tagInfo.color}>{tagInfo.text}</Tag>}
            >
              {order.items.map((item) => (
                <div className="order-item-row" key={item.bookId}>
                  <div className="order-cover-wrap">
                    <img
                      src={item.cover || '/images/book-placeholder.svg'}
                      onError={(event) => {
                        event.currentTarget.src = '/images/book-placeholder.svg'
                      }}
                      alt={`${item.title}封面`}
                      className="order-cover-img"
                    />
                  </div>
                  <div>
                    <Typography.Text strong>{item.title}</Typography.Text>
                    <br />
                    <Typography.Text type="secondary" className="order-item-qty">
                      数量：{item.quantity}
                    </Typography.Text>
                    <br />
                    <Typography.Text className="order-item-price">
                      {formatCurrency(item.unitPrice)}
                    </Typography.Text>
                  </div>
                </div>
              ))}

              <Divider style={{ margin: '14px 0' }} />

              <div className="order-footer">
                <Typography.Text>
                  总计：
                  <Typography.Text strong className="order-total-amount">
                    {formatCurrency(order.totalAmount)}
                  </Typography.Text>
                </Typography.Text>
                <Space>
                  {order.status === 'pending' && (
                    <>
                      <Button
                        size="small"
                        loading={cancellingId === order.id}
                        onClick={() => handleCancelOrder(order.id)}
                      >
                        取消订单
                      </Button>
                      <Button type="primary" size="small">
                        立即付款
                      </Button>
                    </>
                  )}
                  {order.status === 'paid' && (
                    <Button size="small">查看物流</Button>
                  )}
                  {order.status === 'shipped' && (
                    <>
                      <Button size="small">查看物流</Button>
                      <Button type="primary" size="small">
                        确认收货
                      </Button>
                    </>
                  )}
                </Space>
              </div>
            </Card>
          )
        })}
      </div>
    </>
  )
}

export default OrderPage

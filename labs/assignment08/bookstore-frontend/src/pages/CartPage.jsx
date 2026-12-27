import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Empty,
  InputNumber,
  Skeleton,
  Space,
  Typography,
  message,
} from 'antd'
import { DeleteOutlined } from '@ant-design/icons'
import { getCurrentUser } from '../services/authService.js'
import {
  deleteCartItem,
  getCart,
  updateCartItem,
} from '../services/cartService.js'
import { useOrderQueue } from '../context/OrderQueueContext.jsx'
import './CartPage.css'

function CartPage() {
  const currentUser = getCurrentUser()
  const { submit } = useOrderQueue()
  const [cart, setCart] = useState({ items: [], totalAmount: 0 })
  const [selectedIds, setSelectedIds] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [checkoutLoading, setCheckoutLoading] = useState(false)

  useEffect(() => {
    let ignore = false

    loadCart()
    return () => {
      ignore = true
    }

    async function loadCart() {
      try {
        setLoading(true)
        const data = await getCart(currentUser.id)
        if (!ignore) {
          setCart(data)
          setSelectedIds(data.items.map((item) => item.id))
          setError('')
        }
      } catch (err) {
        if (!ignore) {
          setCart({ items: [], totalAmount: 0 })
          setSelectedIds([])
          setError(err.message || '购物车加载失败')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }
  }, [currentUser.id])

  const selectedItems = useMemo(
    () => cart.items.filter((item) => selectedIds.includes(item.id)),
    [cart.items, selectedIds],
  )
  const total = selectedItems.reduce(
    (sum, item) => sum + item.price * item.quantity,
    0,
  )
  const allSelected =
    cart.items.length > 0 && selectedIds.length === cart.items.length

  const handleSelectAll = (checked) => {
    setSelectedIds(checked ? cart.items.map((item) => item.id) : [])
  }

  const handleSelectItem = (id, checked) => {
    setSelectedIds((prev) =>
      checked ? [...prev, id] : prev.filter((itemId) => itemId !== id),
    )
  }

  const refreshCart = (nextCart) => {
    setCart(nextCart)
    setSelectedIds((prev) =>
      nextCart.items
        .filter((item) => prev.includes(item.id))
        .map((item) => item.id),
    )
  }

  const handleQuantityChange = async (itemId, quantity) => {
    try {
      const nextCart = await updateCartItem(currentUser.id, itemId, {
        quantity,
      })
      refreshCart(nextCart)
    } catch (err) {
      message.error(err.message || '修改数量失败')
    }
  }

  const handleDelete = async (itemId) => {
    try {
      const nextCart = await deleteCartItem(currentUser.id, itemId)
      refreshCart(nextCart)
      message.success('已删除')
    } catch (err) {
      message.error(err.message || '删除失败')
    }
  }

  const handleCheckout = async () => {
    if (selectedIds.length === 0) {
      message.warning('请先选择要结算的书籍')
      return
    }
    try {
      setCheckoutLoading(true)
      // Only waits for 202 Accepted; the cart is reloaded once the queued order has been processed.
      const { settled } = await submit(
        { cartItemIds: selectedIds.map(Number) },
        `购物车结算（${selectedIds.length} 项）`,
      )
      message.success('订单已提交，正在排队处理')
      // Deselect the queued items so a second click cannot queue the same items again.
      setSelectedIds([])
      settled.then(() => getCart(currentUser.id).then(refreshCart)).catch(() => {})
    } catch (err) {
      message.error(err.message || '提交订单失败')
    } finally {
      setCheckoutLoading(false)
    }
  }

  if (loading) {
    return <Skeleton active paragraph={{ rows: 8 }} />
  }

  return (
    <>
      <Typography.Title level={4}>购物车</Typography.Title>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="购物车加载失败"
          description={error}
          action={
            <Button size="small" onClick={() => window.location.reload()}>
              重试
            </Button>
          }
          style={{ marginBottom: 20 }}
        />
      ) : null}

      {!error && cart.items.length === 0 ? (
        <Empty description="购物车还是空的">
          <Button type="primary">
            <Link to="/books">去挑选书籍</Link>
          </Button>
        </Empty>
      ) : null}

      <div className="cart-list">
        {cart.items.map((item) => (
          <Card key={item.id} styles={{ body: { padding: 18 } }}>
            <div className="cart-item-row">
              <Checkbox
                checked={selectedIds.includes(item.id)}
                onChange={(event) =>
                  handleSelectItem(item.id, event.target.checked)
                }
              />
              <div className="cart-cover-wrap">
                <img
                  src={item.cover || '/images/book-placeholder.svg'}
                  onError={(event) => {
                    event.currentTarget.src = '/images/book-placeholder.svg'
                  }}
                  alt={`${item.title}封面`}
                  className="cart-cover-img"
                />
              </div>
              <div className="cart-item-info">
                <Typography.Text strong>{item.title}</Typography.Text>
                <br />
                <Typography.Text type="secondary" className="cart-item-author">
                  {item.author}
                </Typography.Text>
                <br />
                <Typography.Text className="cart-item-price">
                ¥{item.price.toFixed(2)}
              </Typography.Text>
              </div>
              <InputNumber
                min={1}
                max={item.stock}
                value={item.quantity}
                size="small"
                onChange={(value) => handleQuantityChange(item.id, value)}
              />
              <Button
                type="text"
                danger
                icon={<DeleteOutlined />}
                onClick={() => handleDelete(item.id)}
              >
                删除
              </Button>
            </div>
          </Card>
        ))}
      </div>

      <Card styles={{ body: { padding: '18px 24px' } }}>
        <div className="cart-footer-row">
          <Checkbox checked={allSelected} onChange={(event) => handleSelectAll(event.target.checked)}>
            全选
          </Checkbox>
          <Space size="large">
            <span>
              <Typography.Text type="secondary">总计：</Typography.Text>
              <Typography.Text className="cart-total">
                ¥{total.toFixed(2)}
              </Typography.Text>
            </span>
            <Button
              type="primary"
              size="large"
              loading={checkoutLoading}
              onClick={handleCheckout}
            >
              结算
            </Button>
          </Space>
        </div>
      </Card>
    </>
  )
}

export default CartPage

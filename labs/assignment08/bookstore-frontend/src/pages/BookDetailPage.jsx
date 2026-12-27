import { useEffect, useState } from 'react'
import { useLocation, useNavigate, useParams } from 'react-router-dom'
import { Result, Button, Alert, Skeleton, message } from 'antd'
import { Link } from 'react-router-dom'
import BookDetailPanel from '../components/BookDetailPanel.jsx'
import { getBook } from '../services/bookService.js'
import { getCurrentUser } from '../services/authService.js'
import { addCartItem } from '../services/cartService.js'
import { useOrderQueue } from '../context/OrderQueueContext.jsx'

function BookDetailPage() {
  const { id } = useParams()
  const location = useLocation()
  const navigate = useNavigate()
  const [book, setBook] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const backToListPath = `/books${location.search}`
  const { submit } = useOrderQueue()
  const [buying, setBuying] = useState(false)

  useEffect(() => {
    let ignore = false

    loadBook()
    return () => {
      ignore = true
    }

    async function loadBook() {
      try {
        setLoading(true)
        const data = await getBook(id)
        if (!ignore) {
          setBook(data)
          setError('')
        }
      } catch (err) {
        if (!ignore) {
          setBook(null)
          setError(err.message || '后端书籍详情暂时不可用。')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }
  }, [id])

  const requireUser = () => {
    const currentUser = getCurrentUser()
    if (!currentUser) {
      navigate('/login', { state: { from: location } })
      return null
    }
    return currentUser
  }

  const handleAddToCart = async () => {
    const currentUser = requireUser()
    if (!currentUser) {
      return
    }
    try {
      await addCartItem(currentUser.id, { bookId: Number(id), quantity: 1 })
      message.success('已加入购物车')
      navigate('/cart')
    } catch (err) {
      message.error(err.message || '加入购物车失败')
    }
  }

  const handleBuyNow = async () => {
    const currentUser = requireUser()
    if (!currentUser) {
      return
    }
    try {
      // Disabled only until 202 Accepted (tens of ms); this guards against double clicks, and the
      // page stays usable while the order waits in the queue.
      setBuying(true)
      const { settled } = await submit({ bookId: Number(id), quantity: 1 }, book.title)
      message.success('订单已提交，正在排队处理')
      settled.then(() => getBook(id).then(setBook)).catch(() => {})
    } catch (err) {
      message.error(err.message || '提交订单失败')
    } finally {
      setBuying(false)
    }
  }

  if (loading) {
    return <Skeleton active paragraph={{ rows: 10 }} />
  }

  if (!book) {
    return (
      <Result
        status="404"
        title="未找到对应书籍"
        subTitle="请返回书籍列表页重新选择一本书查看详情。"
        extra={
          <Button type="primary">
            <Link to={backToListPath}>返回书籍列表</Link>
          </Button>
        }
      />
    )
  }

  return (
    <>
      {error ? (
        <Alert
          type="error"
          showIcon
          message="书籍详情加载失败"
          description={error}
          style={{ marginBottom: 20 }}
        />
      ) : null}
      <BookDetailPanel
        book={book}
        onAddToCart={handleAddToCart}
        onBuyNow={handleBuyNow}
        buying={buying}
      />
    </>
  )
}

export default BookDetailPage

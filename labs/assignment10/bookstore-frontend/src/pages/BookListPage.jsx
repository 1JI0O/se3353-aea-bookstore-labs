import { useEffect, useState } from 'react'
import { Row, Col, Typography, Tag, Empty, Alert, Skeleton, Button } from 'antd'
import { useLocation, useSearchParams } from 'react-router-dom'
import BookCard from '../components/BookCard.jsx'
import BookRecommendationSection from '../components/BookRecommendationSection.jsx'
import { getBooks } from '../services/bookService.js'
import './BookListPage.css'

function BookListPage() {
  const location = useLocation()
  const [searchParams] = useSearchParams()
  const [books, setBooks] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const keyword = searchParams.get('q')?.trim() ?? ''
  const normalizedKeyword = keyword.toLowerCase()

  useEffect(() => {
    let ignore = false

    loadBooks()
    return () => {
      ignore = true
    }

    async function loadBooks() {
      try {
        setLoading(true)
        const data = await getBooks()
        if (!ignore) {
          setBooks(data)
          setError('')
        }
      } catch (err) {
        if (!ignore) {
          setBooks([])
          setError(err.message || '后端书籍列表暂时不可用。')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }
  }, [])

  const filteredBooks = books.filter((book) =>
    book.title.toLowerCase().includes(normalizedKeyword)
  )

  const isSearching = normalizedKeyword.length > 0

  return (
    <>
      <div className="banner">
        <div>
          <Typography.Title level={3} className="banner-title">
            发现好书，开启阅读之旅
          </Typography.Title>
          <Typography.Text className="banner-subtitle">
            精选优质书籍，每日特价推荐
          </Typography.Text>
        </div>
        <Tag color="blue" style={{ fontSize: '0.85rem', padding: '6px 16px' }}>
          今日特惠
        </Tag>
      </div>

      {!isSearching ? <BookRecommendationSection limit={4} /> : null}

      <div className="book-list-header">
        <Typography.Title level={4} style={{ marginBottom: 0 }}>
          {isSearching ? `“${keyword}”的搜索结果` : '全部书籍'}
        </Typography.Title>
        <Typography.Text type="secondary">
          {isSearching
            ? `共找到 ${filteredBooks.length} 本相关书籍`
            : `共 ${books.length} 本在售书籍`}
        </Typography.Text>
      </div>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="书籍列表加载失败"
          description={error}
          action={
            <Button size="small" onClick={() => window.location.reload()}>
              重试
            </Button>
          }
          style={{ marginBottom: 20 }}
        />
      ) : null}

      {loading ? (
        <Skeleton active paragraph={{ rows: 8 }} />
      ) : filteredBooks.length > 0 ? (
        <Row gutter={[20, 20]}>
          {filteredBooks.map((book) => (
            <Col xs={12} sm={8} md={6} key={book.id}>
              <BookCard
                book={book}
                to={`/books/${book.id}${location.search}`}
                state={{ book }}
              />
            </Col>
          ))}
        </Row>
      ) : (
        <Empty
          className="book-list-empty"
          description={`没有找到和“${keyword}”相关的书籍`}
        />
      )}
    </>
  )
}

export default BookListPage

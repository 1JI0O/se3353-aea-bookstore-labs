import { useEffect, useMemo, useState } from 'react'
import { Row, Col, Typography, Tag, Empty, Alert, Skeleton, Button, Segmented } from 'antd'
import { BulbOutlined, SearchOutlined } from '@ant-design/icons'
import { useLocation, useSearchParams } from 'react-router-dom'
import BookCard from '../components/BookCard.jsx'
import SemanticSearchPanel from '../components/SemanticSearchPanel.jsx'
import { getBooks } from '../services/bookService.js'
import './BookListPage.css'

function BookListPage() {
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const [books, setBooks] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const searchMode = searchParams.get('mode') === 'semantic' ? 'semantic' : 'keyword'
  const keyword = searchParams.get('q')?.trim() ?? ''
  const categoryParam = searchParams.get('category')?.trim() ?? ''
  const maxPriceParam = searchParams.get('maxPrice')?.trim() ?? ''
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

  const categories = useMemo(() => {
    const set = new Set()
    books.forEach((book) => {
      if (book.category) set.add(book.category)
    })
    return Array.from(set)
  }, [books])

  const filteredBooks = books.filter((book) =>
    book.title.toLowerCase().includes(normalizedKeyword)
  )

  const isKeywordSearching = searchMode === 'keyword' && normalizedKeyword.length > 0

  const handleModeChange = (nextMode) => {
    const next = new URLSearchParams()
    if (nextMode === 'semantic') {
      next.set('mode', 'semantic')
      if (keyword) next.set('q', keyword)
    } else if (keyword) {
      next.set('q', keyword)
    }
    setSearchParams(next, { replace: true })
  }

  const handleSyncSemanticUrl = ({ query, category, maxPrice }) => {
    const next = new URLSearchParams()
    next.set('mode', 'semantic')
    if (query) next.set('q', query)
    if (category) next.set('category', category)
    if (maxPrice != null && maxPrice !== '') next.set('maxPrice', String(maxPrice))
    setSearchParams(next, { replace: true })
  }

  return (
    <>
      <div className="banner">
        <div>
          <Typography.Title level={3} className="banner-title">
            发现好书，开启阅读之旅
          </Typography.Title>
          <Typography.Text className="banner-subtitle">
            支持传统书名检索与 Milvus AI 自然语言语义找书
          </Typography.Text>
        </div>
        <Segmented
          value={searchMode}
          onChange={handleModeChange}
          data-testid="search-mode-segmented"
          options={[
            {
              label: (
                <span>
                  <SearchOutlined /> 关键词检索
                </span>
              ),
              value: 'keyword',
            },
            {
              label: (
                <span>
                  <BulbOutlined /> AI 语义搜书
                </span>
              ),
              value: 'semantic',
            },
          ]}
        />
      </div>

      {searchMode === 'semantic' ? (
        <SemanticSearchPanel
          initialQuery={keyword}
          initialCategory={categoryParam}
          initialMaxPrice={maxPriceParam}
          categories={categories}
          onSyncUrlParams={handleSyncSemanticUrl}
        />
      ) : null}

      <div className="book-list-header">
        <Typography.Title level={4} style={{ marginBottom: 0 }}>
          {isKeywordSearching ? `“${keyword}”的关键词搜索结果` : '全部书籍'}
        </Typography.Title>
        <Typography.Text type="secondary">
          {isKeywordSearching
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
      ) : (searchMode === 'semantic' ? books : filteredBooks).length > 0 ? (
        <Row gutter={[20, 20]}>
          {(searchMode === 'semantic' ? books : filteredBooks).map((book) => (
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
          description={
            <div>
              <div>没有找到书名包含“{keyword}”的书籍</div>
              <Button
                type="link"
                icon={<BulbOutlined />}
                onClick={() => handleModeChange('semantic')}
                style={{ marginTop: 8 }}
              >
                试试用 AI 语义搜书理解“{keyword}”
              </Button>
            </div>
          }
        />
      )}
    </>
  )
}

export default BookListPage

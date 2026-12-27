import { useEffect, useState } from 'react'
import {
  Row, Col, Typography, Tag, Empty, Alert, Skeleton, Button, Select, InputNumber, Space, Pagination,
} from 'antd'
import { useLocation, useSearchParams } from 'react-router-dom'
import BookCard from '../components/BookCard.jsx'
import { getBooks, getCategories } from '../services/bookService.js'
import './BookListPage.css'

const PAGE_SIZE = 20

function toNumberOrNull(value) {
  if (value === null || value === '') return null
  const number = Number(value)
  return Number.isFinite(number) ? number : null
}

function BookListPage() {
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const [result, setResult] = useState({ content: [], total: 0 })
  const [categories, setCategories] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  // Filters live in the URL so the detail page's “back” returns to the same page and filters.
  const keyword = searchParams.get('q')?.trim() ?? ''
  const category = searchParams.get('category') ?? ''
  const minPrice = toNumberOrNull(searchParams.get('minPrice'))
  const maxPrice = toNumberOrNull(searchParams.get('maxPrice'))
  const page = Math.max(1, Number(searchParams.get('page')) || 1)
  const [draft, setDraft] = useState({ category, minPrice, maxPrice })

  useEffect(() => {
    setDraft({ category, minPrice, maxPrice })
  }, [category, minPrice, maxPrice])

  useEffect(() => {
    getCategories().then(setCategories).catch(() => setCategories([]))
  }, [])

  useEffect(() => {
    let ignore = false
    setLoading(true)
    getBooks({ category, minPrice, maxPrice, keyword, page, size: PAGE_SIZE })
      .then((data) => {
        if (!ignore) {
          setResult(data)
          setError('')
        }
      })
      .catch((err) => {
        if (!ignore) {
          setResult({ content: [], total: 0 })
          setError(err.message || '后端书籍列表暂时不可用。')
        }
      })
      .finally(() => {
        if (!ignore) setLoading(false)
      })
    return () => {
      ignore = true
    }
  }, [category, minPrice, maxPrice, keyword, page])

  const updateParams = (changes) => {
    const next = new URLSearchParams(searchParams)
    Object.entries(changes).forEach(([key, value]) => {
      if (value === null || value === undefined || value === '') next.delete(key)
      else next.set(key, String(value))
    })
    setSearchParams(next)
  }

  const applyFilters = () => {
    updateParams({ category: draft.category, minPrice: draft.minPrice, maxPrice: draft.maxPrice, page: null })
  }

  const resetFilters = () => {
    updateParams({ category: null, minPrice: null, maxPrice: null, page: null })
  }

  const isFiltering = Boolean(keyword || category || minPrice !== null || maxPrice !== null)
  const invalidRange = draft.minPrice !== null && draft.maxPrice !== null && draft.minPrice > draft.maxPrice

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

      <div className="book-filter-bar">
        <Space wrap>
          <Select
            aria-label="分类"
            placeholder="全部分类"
            allowClear
            style={{ width: 180 }}
            value={draft.category || undefined}
            onChange={(value) => setDraft((prev) => ({ ...prev, category: value ?? '' }))}
            options={categories.map((item) => ({ value: item, label: item }))}
          />
          <InputNumber
            aria-label="最低价"
            placeholder="最低价"
            min={0}
            precision={2}
            value={draft.minPrice}
            onChange={(value) => setDraft((prev) => ({ ...prev, minPrice: value }))}
          />
          <span>—</span>
          <InputNumber
            aria-label="最高价"
            placeholder="最高价"
            min={0}
            precision={2}
            value={draft.maxPrice}
            onChange={(value) => setDraft((prev) => ({ ...prev, maxPrice: value }))}
          />
          <Button type="primary" onClick={applyFilters} disabled={invalidRange}>筛选</Button>
          <Button onClick={resetFilters}>重置</Button>
        </Space>
        <Typography.Text type="secondary" className="book-filter-hint">
          选择分类后按价格升序排列，由复合索引 (category, price) 支撑
        </Typography.Text>
      </div>

      <div className="book-list-header">
        <Typography.Title level={4} style={{ marginBottom: 0 }}>
          {keyword ? `“${keyword}”的搜索结果` : category || '全部书籍'}
        </Typography.Title>
        <Typography.Text type="secondary">
          {isFiltering ? `共找到 ${result.total} 本相关书籍` : `共 ${result.total} 本在售书籍`}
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
      ) : result.content.length > 0 ? (
        <>
          <Row gutter={[20, 20]}>
            {result.content.map((book) => (
              <Col xs={12} sm={8} md={6} key={book.id}>
                <BookCard
                  book={book}
                  to={`/books/${book.id}${location.search}`}
                  state={{ book }}
                />
              </Col>
            ))}
          </Row>
          <Pagination
            className="book-list-pagination"
            current={page}
            pageSize={PAGE_SIZE}
            total={result.total}
            showSizeChanger={false}
            showTotal={(total) => `共 ${total} 本`}
            onChange={(next) => updateParams({ page: next === 1 ? null : next })}
          />
        </>
      ) : (
        <Empty
          className="book-list-empty"
          description={isFiltering ? '没有找到符合条件的书籍' : '暂无书籍'}
        />
      )}
    </>
  )
}

export default BookListPage

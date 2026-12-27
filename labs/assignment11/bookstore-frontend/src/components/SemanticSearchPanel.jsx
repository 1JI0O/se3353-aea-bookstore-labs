import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import {
  Alert,
  Button,
  Card,
  Col,
  Empty,
  Input,
  InputNumber,
  Progress,
  Row,
  Select,
  Skeleton,
  Space,
  Tag,
  Typography,
} from 'antd'
import {
  BulbOutlined,
  FilterOutlined,
  RightOutlined,
  SearchOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons'
import { semanticSearchBooks } from '../services/semanticSearchService.js'
import { formatCurrency } from '../utils/format.js'
import './SemanticSearchPanel.css'

const SAMPLE_QUERIES = [
  {
    label: '宇宙文明生存博弈的硬核科幻',
    query: '讲述宇宙文明生存博弈的硬核科幻',
    category: undefined,
    maxPrice: undefined,
  },
  {
    label: '分布式系统底层原理技术书',
    query: '想看一本关于分布式系统底层原理的经典技术书',
    category: '计算机科学',
    maxPrice: 130,
  },
  {
    label: '直觉偏见与理性决策心理学',
    query: '探讨人类直觉偏见与理性决策的心理学著作',
    category: undefined,
    maxPrice: undefined,
  },
  {
    label: '魔幻现实主义家族兴衰史诗',
    query: '拉丁美洲魔幻现实主义家族兴衰史诗',
    category: undefined,
    maxPrice: undefined,
  },
]

const DEFAULT_CATEGORIES = ['计算机科学', '科幻小说', '文学小说', '历史社科', '商业心理']

function SemanticSearchPanel({
  initialQuery = '',
  initialCategory = '',
  initialMaxPrice = '',
  categories = DEFAULT_CATEGORIES,
  compactHeader = false,
  onSyncUrlParams,
}) {
  const location = useLocation()
  const [queryText, setQueryText] = useState(initialQuery)
  const [category, setCategory] = useState(initialCategory || undefined)
  const [maxPrice, setMaxPrice] = useState(
    initialMaxPrice !== '' && initialMaxPrice != null ? Number(initialMaxPrice) : null
  )
  const [topK, setTopK] = useState(6)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [result, setResult] = useState(null)

  const categoryOptions = (categories && categories.length > 0 ? categories : DEFAULT_CATEGORIES).map(
    (item) => ({ label: item, value: item })
  )

  useEffect(() => {
    setQueryText(initialQuery || '')
    setCategory(initialCategory || undefined)
    setMaxPrice(initialMaxPrice !== '' && initialMaxPrice != null ? Number(initialMaxPrice) : null)
    if (initialQuery && initialQuery.trim()) {
      executeSearch({
        query: initialQuery.trim(),
        category: initialCategory || undefined,
        maxPrice: initialMaxPrice !== '' && initialMaxPrice != null ? Number(initialMaxPrice) : null,
        topK,
      })
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialQuery, initialCategory, initialMaxPrice])

  async function executeSearch(params) {
    const trimmed = (params.query || '').trim()
    if (!trimmed) {
      setError('请输入自然语言描述，例如“讲述宇宙文明生存博弈的硬核科幻”')
      return
    }
    try {
      setLoading(true)
      setError('')
      const data = await semanticSearchBooks({
        query: trimmed,
        topK: params.topK ?? topK,
        category: params.category,
        maxPrice: params.maxPrice,
      })
      setResult(data)
    } catch (err) {
      setResult(null)
      setError(err.message || 'AI 语义检索服务暂不可用，请确认 Milvus 与 Embedding 服务已启动。')
    } finally {
      setLoading(false)
    }
  }

  const handleSubmit = () => {
    const trimmed = queryText.trim()
    if (onSyncUrlParams) {
      onSyncUrlParams({ query: trimmed, category, maxPrice })
    }
    executeSearch({ query: trimmed, category, maxPrice, topK })
  }

  const handleApplySample = (sample) => {
    setQueryText(sample.query)
    setCategory(sample.category)
    setMaxPrice(sample.maxPrice ?? null)
    if (onSyncUrlParams) {
      onSyncUrlParams({ query: sample.query, category: sample.category, maxPrice: sample.maxPrice })
    }
    executeSearch({
      query: sample.query,
      category: sample.category,
      maxPrice: sample.maxPrice,
      topK,
    })
  }

  const handleResetFilters = () => {
    setCategory(undefined)
    setMaxPrice(null)
    setTopK(6)
    if (queryText.trim()) {
      if (onSyncUrlParams) {
        onSyncUrlParams({ query: queryText.trim(), category: undefined, maxPrice: undefined })
      }
      executeSearch({ query: queryText.trim(), category: undefined, maxPrice: null, topK: 6 })
    }
  }

  return (
    <div className="semantic-panel" data-testid="semantic-search-panel">
      <Card className="semantic-search-box" bordered={false}>
        {!compactHeader && (
          <div className="semantic-box-header">
            <Space align="center">
              <span className="semantic-badge-icon">
                <BulbOutlined />
              </span>
              <div>
                <Typography.Title level={4} style={{ margin: 0 }}>
                  AI 语义搜书 / 灵感找书
                </Typography.Title>
                <Typography.Text type="secondary" style={{ fontSize: '0.86rem' }}>
                  输入自然语言意图，实时调用 Embedding 模型生成高维向量，并在 Milvus 中执行 HNSW + COSINE 语义检索与标量元数据过滤
                </Typography.Text>
              </div>
            </Space>
          </div>
        )}

        <div className="semantic-input-row">
          <Input
            size="large"
            allowClear
            data-testid="semantic-query-input"
            prefix={<ThunderboltOutlined style={{ color: '#4f46e5' }} />}
            placeholder="用自然语言描述你想找的书，例如：讲述宇宙文明生存博弈的硬核科幻..."
            value={queryText}
            onChange={(event) => setQueryText(event.target.value)}
            onPressEnter={handleSubmit}
          />
          <Button
            type="primary"
            size="large"
            icon={<SearchOutlined />}
            loading={loading}
            onClick={handleSubmit}
            data-testid="semantic-search-submit"
            className="semantic-submit-btn"
          >
            AI 语义检索
          </Button>
        </div>

        <div className="semantic-filter-row">
          <Space wrap size={[12, 10]} align="center">
            <span className="semantic-filter-label">
              <FilterOutlined /> 标量元数据过滤：
            </span>
            <Select
              allowClear
              placeholder="全部分类"
              value={category}
              onChange={(val) => setCategory(val)}
              options={categoryOptions}
              style={{ width: 150 }}
              data-testid="semantic-category-select"
            />
            <InputNumber
              min={1}
              max={1000}
              precision={0}
              prefix="≤ ¥"
              placeholder="最高价格"
              value={maxPrice}
              onChange={(val) => setMaxPrice(val)}
              style={{ width: 145 }}
              data-testid="semantic-maxprice-input"
            />
            <Select
              value={topK}
              onChange={(val) => setTopK(val)}
              style={{ width: 120 }}
              options={[
                { label: 'Top 3', value: 3 },
                { label: 'Top 5', value: 5 },
                { label: 'Top 6', value: 6 },
                { label: 'Top 10', value: 10 },
              ]}
              data-testid="semantic-topk-select"
            />
            {(category || maxPrice != null) && (
              <Button size="small" type="link" onClick={handleResetFilters}>
                重置筛选
              </Button>
            )}
          </Space>
        </div>

        <div className="semantic-samples-row">
          <span className="semantic-samples-label">灵感试一试：</span>
          <Space wrap size={[8, 8]}>
            {SAMPLE_QUERIES.map((sample) => (
              <Tag
                key={sample.label}
                className="semantic-sample-chip"
                onClick={() => handleApplySample(sample)}
              >
                {sample.label}
              </Tag>
            ))}
          </Space>
        </div>
      </Card>

      {error && (
        <Alert
          type="error"
          showIcon
          message="语义检索失败"
          description={error}
          style={{ marginTop: 16 }}
        />
      )}

      {loading && (
        <Card style={{ marginTop: 16, borderRadius: 12 }}>
          <Skeleton active paragraph={{ rows: 5 }} />
        </Card>
      )}

      {!loading && result && (
        <div className="semantic-results-section" data-testid="semantic-results-section">
          <div className="semantic-telemetry-bar" data-testid="semantic-telemetry-bar">
            <Space wrap size={[8, 8]}>
              <Tag color="geekblue">
                Milvus: {result.collectionName} ({result.indexType} / {result.metricType})
              </Tag>
              <Tag color="purple">
                Embedding: {result.embeddingModel} ({result.embeddingDimension}维)
              </Tag>
              <Tag color={result.filterExpression ? 'orange' : 'default'}>
                Metadata Filter: {result.filterExpression || '无标量过滤'}
              </Tag>
              <Tag color="cyan">
                命中 {result.totalHits} 本 · 耗时 {result.latencyMs} ms
              </Tag>
            </Space>
          </div>

          {result.items.length === 0 ? (
            <Empty
              className="semantic-empty"
              description="当前筛选条件下未召回匹配图书，请尝试放宽分类或价格上限"
            />
          ) : (
            <Row gutter={[18, 18]}>
              {result.items.map((book, idx) => (
                <Col xs={24} md={12} key={book.id}>
                  <Link
                    to={`/books/${book.id}${location.search}`}
                    state={{ book }}
                    className="semantic-card-link"
                    data-testid="semantic-result-card"
                  >
                    <Card hoverable className="semantic-book-card" styles={{ body: { padding: 16 } }}>
                      <div className="semantic-card-inner">
                        <div className="semantic-cover-wrap">
                          <span className={`semantic-rank-badge ${idx === 0 ? 'top1' : ''}`}>
                            TOP {idx + 1}
                          </span>
                          {book.cover ? (
                            <img
                              src={book.cover}
                              alt={`${book.title}封面`}
                              className="semantic-cover-img"
                              onError={(event) => {
                                event.currentTarget.onerror = null
                                event.currentTarget.src = '/images/book-placeholder.svg'
                              }}
                            />
                          ) : (
                            <div className="semantic-cover-img semantic-cover-placeholder">
                              暂无封面
                            </div>
                          )}
                        </div>

                        <div className="semantic-card-content">
                          <div className="semantic-card-top">
                            <Typography.Title level={5} className="semantic-book-title">
                              {book.title}
                            </Typography.Title>
                            <span className="semantic-book-price">
                              {formatCurrency(book.price)}
                            </span>
                          </div>

                          <Space size={[6, 4]} wrap style={{ marginBottom: 8 }}>
                            {book.category && <Tag color="blue">{book.category}</Tag>}
                            <Typography.Text type="secondary" style={{ fontSize: '0.82rem' }}>
                              {book.author}
                            </Typography.Text>
                            {!book.literalMatch && (
                              <Tag color="green" style={{ marginInlineEnd: 0 }}>
                                无字面重合精准召回
                              </Tag>
                            )}
                          </Space>

                          <Typography.Paragraph
                            type="secondary"
                            ellipsis={{ rows: 2 }}
                            className="semantic-book-desc"
                          >
                            {book.description || '暂无简介'}
                          </Typography.Paragraph>

                          <div className="semantic-score-row">
                            <div className="semantic-score-header">
                              <span className="semantic-score-label">
                                语义匹配度（COSINE 相似度）
                              </span>
                              <span className="semantic-score-value" data-testid="semantic-score-value">
                                {book.score.toFixed(4)} ({book.matchPercent.toFixed(1)}%)
                              </span>
                            </div>
                            <Progress
                              percent={Math.min(100, Math.max(0, book.matchPercent))}
                              showInfo={false}
                              size="small"
                              strokeColor={{ '0%': '#4f46e5', '100%': '#06b6d4' }}
                            />
                          </div>

                          <div className="semantic-card-footer">
                            <Typography.Text type="secondary" style={{ fontSize: '0.78rem' }}>
                              库存 {book.stock ?? 0} 本 · {book.publisher || '在线书城自营'}
                            </Typography.Text>
                            <span className="semantic-detail-cta">
                              查看详情 <RightOutlined />
                            </span>
                          </div>
                        </div>
                      </div>
                    </Card>
                  </Link>
                </Col>
              ))}
            </Row>
          )}
        </div>
      )}
    </div>
  )
}

export default SemanticSearchPanel

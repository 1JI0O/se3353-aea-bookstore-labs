import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Alert, Card, Col, Empty, Row, Skeleton, Space, Tag, Typography } from 'antd'
import { FireOutlined, RightOutlined, TeamOutlined } from '@ant-design/icons'
import { getRecommendedBooks } from '../services/recommendService.js'
import { formatCurrency } from '../utils/format.js'
import './BookRecommendationSection.css'

function BookRecommendationSection({ limit = 4 }) {
  const [items, setItems] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    let ignore = false

    loadRecommendations()
    return () => {
      ignore = true
    }

    async function loadRecommendations() {
      try {
        setLoading(true)
        const data = await getRecommendedBooks({ limit })
        if (!ignore) {
          setItems(Array.isArray(data) ? data : [])
          setError('')
        }
      } catch (err) {
        if (!ignore) {
          setItems([])
          setError(err.message || '个性化推荐暂时不可用')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }
  }, [limit])

  return (
    <section className="recommend-section" data-testid="recommend-section">
      <div className="recommend-section-header">
        <div className="recommend-section-title-group">
          <FireOutlined className="recommend-section-icon" />
          <Typography.Title level={4} style={{ margin: 0 }}>
            好友在读 / 猜你喜欢
          </Typography.Title>
          <Tag color="geekblue" icon={<TeamOutlined />}>
            Neo4j 1~2 度好友多跳推荐
          </Tag>
        </div>
        <Link to="/recommendations" style={{ fontWeight: 500 }}>
          查看完整推荐与图谱说明 <RightOutlined />
        </Link>
      </div>

      {error ? (
        <Alert
          type="warning"
          showIcon
          message="好友推荐暂时不可用"
          description={error}
        />
      ) : loading ? (
        <Skeleton active paragraph={{ rows: 4 }} />
      ) : items.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description="暂无来自 1~2 度好友的新书推荐（好友买过的书你都已收藏，或尚未建立好友关系）"
        />
      ) : (
        <Row gutter={[18, 18]}>
          {items.map((item, index) => (
            <Col xs={24} sm={12} md={6} key={item.bookId}>
              <Link
                to={`/books/${item.bookId}`}
                className="recommend-card-link"
                data-testid="recommend-card"
              >
                <Card
                  hoverable
                  className="recommend-card"
                  styles={{ body: { padding: 14 } }}
                  cover={
                    <div className="recommend-cover-wrap">
                      {item.cover ? (
                        <img
                          alt={`${item.title}封面`}
                          src={item.cover}
                          className="recommend-cover-img"
                          onError={(event) => {
                            event.currentTarget.onerror = null
                            event.currentTarget.src = '/images/book-placeholder.svg'
                          }}
                        />
                      ) : (
                        <div className="recommend-cover-placeholder">暂无封面</div>
                      )}
                      <span className="recommend-rank-badge">TOP {index + 1}</span>
                      <span className="recommend-heat-badge" data-testid="recommend-heat">
                        <FireOutlined /> {item.purchaseCount} 位好友买过
                      </span>
                    </div>
                  }
                >
                  <span className="recommend-card-title">{item.title}</span>
                  <Typography.Text type="secondary" className="recommend-card-author">
                    {item.author || '精选推荐'}
                  </Typography.Text>

                  <div className="recommend-friend-tags">
                    {item.directFriendCount > 0 ? (
                      <Tag color="blue" style={{ marginInlineEnd: 0 }}>
                        1度: {item.directFriendUsernames?.join(', ')}
                      </Tag>
                    ) : null}
                    {item.secondDegreeFriendCount > 0 ? (
                      <Tag color="purple" style={{ marginInlineEnd: 0 }}>
                        2度: {item.secondDegreeFriendUsernames?.join(', ')}
                      </Tag>
                    ) : null}
                  </div>

                  <div className="recommend-card-footer">
                    <span className="recommend-card-price">
                      {item.price != null ? formatCurrency(item.price) : '查看价格'}
                    </span>
                    <Space size={4} className="recommend-card-cta">
                      <span>查看详情</span>
                      <RightOutlined />
                    </Space>
                  </div>
                </Card>
              </Link>
            </Col>
          ))}
        </Row>
      )}
    </section>
  )
}

export default BookRecommendationSection

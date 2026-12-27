import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  Alert,
  Button,
  Card,
  Col,
  Empty,
  Progress,
  Row,
  Select,
  Skeleton,
  Space,
  Statistic,
  Tag,
  Typography,
} from 'antd'
import {
  ArrowRightOutlined,
  BookOutlined,
  CodeOutlined,
  FireOutlined,
  NodeIndexOutlined,
  ReloadOutlined,
  TeamOutlined,
} from '@ant-design/icons'
import { getCurrentUser } from '../services/authService.js'
import { getRecommendationOverview } from '../services/recommendService.js'
import { formatCurrency } from '../utils/format.js'
import './RecommendationPage.css'

const SAMPLE_USERS = ['demo', 'alice', 'bob', 'carol', 'dave', 'erin', 'frank']

function RecommendationPage() {
  const currentUser = getCurrentUser()
  const isAdmin = currentUser?.role === 'ADMIN'
  const [selectedUsername, setSelectedUsername] = useState(
    isAdmin ? 'demo' : currentUser?.username || 'demo'
  )
  const [overview, setOverview] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const loadOverview = async (targetUser) => {
    try {
      setLoading(true)
      const params = isAdmin ? { username: targetUser, limit: 10 } : { limit: 10 }
      const data = await getRecommendationOverview(params)
      setOverview(data)
      setError('')
    } catch (err) {
      setOverview(null)
      setError(err.message || '加载图谱推荐失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadOverview(selectedUsername)
  }, [selectedUsername])

  const recommendations = overview?.recommendations ?? []
  const maxHeat = Math.max(1, ...recommendations.map((item) => item.purchaseCount || 0))

  return (
    <div data-testid="recommendation-page">
      <div className="rec-page-header">
        <div>
          <Typography.Title level={3} className="rec-page-title">
            <FireOutlined style={{ marginRight: 10 }} />
            好友在读 / 猜你喜欢
          </Typography.Title>
          <span className="rec-page-subtitle">
            基于 Neo4j 图数据库可变长度路径（-[:FRIEND_OF*1..2]-）实时推荐 1~2 度好友买过、但当前用户尚未购买的图书
          </span>
        </div>
        <Space>
          {isAdmin ? (
            <Select
              value={selectedUsername}
              onChange={setSelectedUsername}
              style={{ width: 170 }}
              options={SAMPLE_USERS.map((name) => ({
                value: name,
                label: `读者视角：${name}`,
              }))}
            />
          ) : null}
          <Button
            icon={<ReloadOutlined />}
            onClick={() => loadOverview(selectedUsername)}
          >
            刷新推荐
          </Button>
        </Space>
      </div>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="推荐接口调用失败"
          description={error}
          style={{ marginBottom: 20 }}
        />
      ) : null}

      {loading ? (
        <Skeleton active paragraph={{ rows: 10 }} />
      ) : overview ? (
        <>
          <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
            <Col xs={24} sm={12} lg={6}>
              <Card className="rec-stat-card">
                <Statistic
                  title="当前分析用户"
                  value={overview.username}
                  prefix={<NodeIndexOutlined style={{ color: '#4263eb' }} />}
                />
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  匹配图谱节点 (:User &#123;username&#125;)
                </Typography.Text>
              </Card>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Card className="rec-stat-card">
                <Statistic
                  title="1 度好友（直接好友）"
                  value={overview.directFriends.length}
                  suffix="人"
                  prefix={<TeamOutlined style={{ color: '#1971c2' }} />}
                />
                <div className="rec-tag-list">
                  {overview.directFriends.length > 0 ? (
                    overview.directFriends.map((name) => (
                      <Tag color="blue" key={name}>{name}</Tag>
                    ))
                  ) : (
                    <Typography.Text type="secondary">暂无</Typography.Text>
                  )}
                </div>
              </Card>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Card className="rec-stat-card">
                <Statistic
                  title="2 度好友（好友的好友）"
                  value={overview.secondDegreeFriends.length}
                  suffix="人"
                  prefix={<TeamOutlined style={{ color: '#6741d9' }} />}
                />
                <div className="rec-tag-list">
                  {overview.secondDegreeFriends.length > 0 ? (
                    overview.secondDegreeFriends.map((name) => (
                      <Tag color="purple" key={name}>{name}</Tag>
                    ))
                  ) : (
                    <Typography.Text type="secondary">暂无</Typography.Text>
                  )}
                </div>
              </Card>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Card className="rec-stat-card">
                <Statistic
                  title="已购图书（WHERE NOT 过滤）"
                  value={overview.purchasedBooks.length}
                  suffix="本"
                  prefix={<BookOutlined style={{ color: '#2b8a3e' }} />}
                />
                <div className="rec-tag-list">
                  {overview.purchasedBooks.length > 0 ? (
                    overview.purchasedBooks.map((book) => (
                      <Link key={book.bookId} to={`/books/${book.bookId}`}>
                        <Tag color="green">《{book.title}》</Tag>
                      </Link>
                    ))
                  ) : (
                    <Typography.Text type="secondary">尚未购书</Typography.Text>
                  )}
                </div>
              </Card>
            </Col>
          </Row>

          <Card
            className="rec-list-card"
            title={
              <Space>
                <FireOutlined style={{ color: '#eb5e28' }} />
                <span>为你精选的推荐书单（共 {recommendations.length} 本，按好友购买次数降序）</span>
              </Space>
            }
          >
            {recommendations.length === 0 ? (
              <Empty description="当前用户的 1~2 度好友圈暂无未购新书可推荐" />
            ) : (
              <Space direction="vertical" size={14} style={{ width: '100%' }}>
                {recommendations.map((item, idx) => (
                  <div
                    className="rec-item-row"
                    key={item.bookId}
                    data-testid="recommendation-row"
                  >
                    <div className={`rec-rank-circle ${idx < 3 ? `top${idx + 1}` : ''}`}>
                      {idx + 1}
                    </div>
                    {item.cover ? (
                      <img
                        src={item.cover}
                        alt={item.title}
                        className="rec-item-cover"
                        onError={(event) => {
                          event.currentTarget.onerror = null
                          event.currentTarget.src = '/images/book-placeholder.svg'
                        }}
                      />
                    ) : (
                      <div className="rec-item-cover-placeholder">暂无封面</div>
                    )}

                    <div className="rec-item-main">
                      <div className="rec-item-title-line">
                        <Link to={`/books/${item.bookId}`} className="rec-item-title">
                          {item.title}
                        </Link>
                        {item.category ? <Tag>{item.category}</Tag> : null}
                        {item.price != null ? (
                          <Typography.Text strong style={{ color: '#e53935' }}>
                            {formatCurrency(item.price)}
                          </Typography.Text>
                        ) : null}
                      </div>
                      <Typography.Text type="secondary" style={{ display: 'block', marginTop: 4 }}>
                        作者：{item.author || '未知'} · Book ID: {item.bookId}
                      </Typography.Text>
                      <div className="rec-tag-list">
                        {item.directFriendUsernames?.length > 0 ? (
                          <Tag color="blue">
                            1 度好友已购（{item.directFriendCount}）：{item.directFriendUsernames.join('、')}
                          </Tag>
                        ) : null}
                        {item.secondDegreeFriendUsernames?.length > 0 ? (
                          <Tag color="purple">
                            2 度好友已购（{item.secondDegreeFriendCount}）：{item.secondDegreeFriendUsernames.join('、')}
                          </Tag>
                        ) : null}
                      </div>
                    </div>

                    <div className="rec-item-heat">
                      <Space style={{ justifyContent: 'space-between', width: '100%' }}>
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                          推荐热度
                        </Typography.Text>
                        <Typography.Text strong style={{ color: '#d9480f' }}>
                          {item.purchaseCount} 位好友买过
                        </Typography.Text>
                      </Space>
                      <Progress
                        percent={Math.round((item.purchaseCount / maxHeat) * 100)}
                        showInfo={false}
                        strokeColor="#eb5e28"
                        size="small"
                      />
                    </div>

                    <Link to={`/books/${item.bookId}`}>
                      <Button type="primary" icon={<ArrowRightOutlined />} iconPosition="end">
                        查看详情
                      </Button>
                    </Link>
                  </div>
                ))}
              </Space>
            )}
          </Card>

          <Card
            title={
              <Space>
                <CodeOutlined />
                <span>后端 Spring Data Neo4j 执行的参数化 Cypher 多跳查询</span>
              </Space>
            }
          >
            <pre className="rec-cypher-box" data-testid="cypher-code">
              {overview.cypherQuery}
            </pre>
          </Card>
        </>
      ) : null}
    </div>
  )
}

export default RecommendationPage

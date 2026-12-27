import { useCallback, useEffect, useState } from 'react'
import {
  Alert,
  Avatar,
  Button,
  Card,
  Empty,
  Input,
  Popconfirm,
  Rate,
  Space,
  Spin,
  Statistic,
  Tag,
  Typography,
  message,
} from 'antd'
import { CommentOutlined, DeleteOutlined, MessageOutlined, StarFilled } from '@ant-design/icons'
import { getCurrentUser } from '../services/authService.js'
import {
  addReply,
  createReview,
  deleteReply,
  deleteReview,
  getReviewStats,
  getReviews,
} from '../services/reviewService.js'
import './BookReviewSection.css'

const AVATAR_COLORS = ['#4263eb', '#0ca678', '#f08c00', '#ae3ec9', '#e8590c', '#1098ad', '#d6336c']

function UserAvatar({ user, size = 36 }) {
  const color = AVATAR_COLORS[Number(user.userId ?? 0) % AVATAR_COLORS.length]
  return (
    <Avatar size={size} style={{ backgroundColor: color, flexShrink: 0 }}>
      {user.username?.slice(0, 1).toUpperCase()}
    </Avatar>
  )
}

/** Reader reviews of one book (MongoDB): pipeline statistics, the review form and nested replies. */
function BookReviewSection({ bookId }) {
  const currentUser = getCurrentUser()
  const [reviews, setReviews] = useState([])
  const [stats, setStats] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [rating, setRating] = useState(5)
  const [content, setContent] = useState('')
  const [submitting, setSubmitting] = useState(false)
  // Which review the reply box is open under, and whom the reply addresses.
  const [replyTarget, setReplyTarget] = useState(null)
  const [replyText, setReplyText] = useState('')

  const reload = useCallback(async () => {
    try {
      const [list, summary] = await Promise.all([getReviews(bookId), getReviewStats(bookId)])
      setReviews(list)
      setStats(summary)
      setError('')
    } catch (err) {
      setError(err.message || '评论加载失败')
    } finally {
      setLoading(false)
    }
  }, [bookId])

  useEffect(() => {
    setLoading(true)
    reload()
  }, [reload])

  const isAdmin = currentUser?.role === 'ADMIN'
  const canDelete = (user) => isAdmin || Number(user.userId) === Number(currentUser?.id)
  const alreadyReviewed = reviews.some((review) => Number(review.reviewer.userId) === Number(currentUser?.id))

  const handleCreate = async () => {
    if (!content.trim()) {
      message.warning('请填写评论内容')
      return
    }
    try {
      setSubmitting(true)
      await createReview(bookId, { rating, content })
      setContent('')
      setRating(5)
      message.success('评论已发布')
      await reload()
    } catch (err) {
      message.error(err.message || '发布失败')
    } finally {
      setSubmitting(false)
    }
  }

  const openReply = (review, replyTo) => {
    setReplyTarget({ reviewId: review.id, replyTo })
    setReplyText('')
  }

  const handleReply = async () => {
    if (!replyText.trim()) {
      message.warning('请填写回复内容')
      return
    }
    try {
      setSubmitting(true)
      await addReply(replyTarget.reviewId, { content: replyText, replyTo: replyTarget.replyTo })
      setReplyTarget(null)
      setReplyText('')
      message.success('回复成功')
      await reload()
    } catch (err) {
      message.error(err.message || '回复失败')
    } finally {
      setSubmitting(false)
    }
  }

  const handleDeleteReview = async (reviewId) => {
    try {
      await deleteReview(reviewId)
      message.success('评论已删除')
      await reload()
    } catch (err) {
      message.error(err.message || '删除失败')
    }
  }

  const handleDeleteReply = async (reviewId, replyId) => {
    try {
      await deleteReply(reviewId, replyId)
      message.success('回复已删除')
      await reload()
    } catch (err) {
      message.error(err.message || '删除失败')
    }
  }

  return (
    <Card
      className="review-section"
      title={
        <Space>
          <CommentOutlined />
          读者评价
        </Space>
      }
      extra={<Typography.Text type="secondary">评论存储于 MongoDB</Typography.Text>}
    >
      {error ? <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} /> : null}
      <Spin spinning={loading}>
        <div className="review-summary" data-testid="review-summary">
          <div className="review-score">
            <span className="review-score-value">
              {stats?.averageRating != null ? stats.averageRating.toFixed(2) : '—'}
            </span>
            <Rate disabled allowHalf value={Math.round((stats?.averageRating ?? 0) * 2) / 2} />
          </div>
          <Statistic title="评价数" value={stats?.reviewCount ?? 0} suffix="条" />
          <Statistic title="回复总数" value={stats?.totalReplies ?? 0} suffix="条" />
          <Typography.Text type="secondary" className="review-summary-note">
            平均分与回复数由聚合管道 $match → $unwind → $group 实时计算
          </Typography.Text>
        </div>

        {alreadyReviewed ? (
          <Alert type="info" showIcon message="你已经评价过这本书，可以在评论下继续回复。" style={{ marginBottom: 20 }} />
        ) : (
          <div className="review-form">
            <Space align="center" style={{ marginBottom: 8 }}>
              <Typography.Text>我的评分</Typography.Text>
              <Rate value={rating} onChange={(value) => setRating(value || 1)} />
            </Space>
            <Input.TextArea
              rows={3}
              maxLength={2000}
              showCount
              placeholder="分享你对这本书的看法……"
              value={content}
              onChange={(event) => setContent(event.target.value)}
            />
            <Button type="primary" loading={submitting} onClick={handleCreate} style={{ marginTop: 12 }}>
              发布评论
            </Button>
          </div>
        )}

        {reviews.length === 0 && !loading ? <Empty description="还没有评论，来写第一条吧" /> : null}

        <div className="review-list">
          {reviews.map((review) => (
            <div className="review-item" key={review.id} data-testid="review-item">
              <UserAvatar user={review.reviewer} />
              <div className="review-body">
                <div className="review-head">
                  <Typography.Text strong>{review.reviewer.username}</Typography.Text>
                  <Rate disabled value={review.rating} className="review-rate" />
                  <Typography.Text type="secondary" className="review-time">
                    {review.createdAtText}
                  </Typography.Text>
                </div>
                <Typography.Paragraph className="review-content">{review.content}</Typography.Paragraph>
                <Space size={4} className="review-actions">
                  <Button
                    type="link"
                    size="small"
                    icon={<MessageOutlined />}
                    onClick={() => openReply(review, null)}
                  >
                    回复{review.replies.length ? `（${review.replies.length}）` : ''}
                  </Button>
                  {canDelete(review.reviewer) ? (
                    <Popconfirm title="删除这条评论及其全部回复？" onConfirm={() => handleDeleteReview(review.id)}>
                      <Button type="link" size="small" danger icon={<DeleteOutlined />}>
                        删除
                      </Button>
                    </Popconfirm>
                  ) : null}
                </Space>

                {review.replies.length ? (
                  <div className="reply-list">
                    {review.replies.map((reply) => (
                      <div className="reply-item" key={reply.replyId}>
                        <UserAvatar user={reply.replier} size={24} />
                        <div className="reply-body">
                          <div>
                            <Typography.Text strong>{reply.replier.username}</Typography.Text>
                            {reply.replyTo ? (
                              <>
                                <Typography.Text type="secondary"> 回复 </Typography.Text>
                                <Typography.Text strong>@{reply.replyTo}</Typography.Text>
                              </>
                            ) : null}
                            {reply.replier.username === review.reviewer.username ? (
                              <Tag color="blue" className="reply-author-tag">楼主</Tag>
                            ) : null}
                            <Typography.Text>：{reply.content}</Typography.Text>
                          </div>
                          <Space size={4}>
                            <Typography.Text type="secondary" className="review-time">
                              {reply.createdAtText}
                            </Typography.Text>
                            <Button type="link" size="small" onClick={() => openReply(review, reply.replier.username)}>
                              回复
                            </Button>
                            {canDelete(reply.replier) ? (
                              <Popconfirm title="删除这条回复？" onConfirm={() => handleDeleteReply(review.id, reply.replyId)}>
                                <Button type="link" size="small" danger>
                                  删除
                                </Button>
                              </Popconfirm>
                            ) : null}
                          </Space>
                        </div>
                      </div>
                    ))}
                  </div>
                ) : null}

                {replyTarget?.reviewId === review.id ? (
                  <div className="reply-form">
                    <Input.TextArea
                      rows={2}
                      maxLength={1000}
                      autoFocus
                      placeholder={replyTarget.replyTo ? `回复 @${replyTarget.replyTo}` : `回复 ${review.reviewer.username} 的评论`}
                      value={replyText}
                      onChange={(event) => setReplyText(event.target.value)}
                    />
                    <Space style={{ marginTop: 8 }}>
                      <Button type="primary" size="small" loading={submitting} onClick={handleReply}>
                        发送回复
                      </Button>
                      <Button size="small" onClick={() => setReplyTarget(null)}>
                        取消
                      </Button>
                    </Space>
                  </div>
                ) : null}
              </div>
            </div>
          ))}
        </div>
      </Spin>
      <Typography.Text type="secondary" className="review-footnote">
        <StarFilled style={{ color: '#fadb14' }} /> 每位读者对同一本书只能评价一次；回复以嵌套数组 replies 存在评论文档中。
      </Typography.Text>
    </Card>
  )
}

export default BookReviewSection

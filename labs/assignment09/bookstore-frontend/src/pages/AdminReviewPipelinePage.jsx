import { useEffect, useState } from 'react'
import {
  Alert,
  Button,
  Card,
  Col,
  Descriptions,
  Row,
  Select,
  Space,
  Statistic,
  Steps,
  Tag,
  Typography,
  message,
} from 'antd'
import { PlayCircleOutlined } from '@ant-design/icons'
import { getBooks } from '../services/bookService.js'
import { runReviewPipeline } from '../services/reviewService.js'

const STAGE_NOTES = {
  $match: '只保留目标图书的评论',
  $unwind: '展开 replies，一条回复一行；无回复的评论保留一行',
  $group: ['按评论收拢：取评分，数回复', '按书汇总：平均分、回复总数'],
  $project: '整理输出，平均分保留两位小数',
}

function stageNote(name, index) {
  const note = STAGE_NOTES[name]
  if (Array.isArray(note)) {
    return index === 2 ? note[0] : note[1]
  }
  return note
}

/** Admin: run the review aggregation pipeline for one book and show stages, result and explain(). */
function AdminReviewPipelinePage() {
  const [books, setBooks] = useState([])
  const [bookId, setBookId] = useState('4')
  const [report, setReport] = useState(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getBooks()
      .then(setBooks)
      .catch((err) => message.error(err.message || '书籍加载失败'))
  }, [])

  const run = async (id = bookId) => {
    try {
      setLoading(true)
      setReport(await runReviewPipeline(id))
      setError('')
    } catch (err) {
      setReport(null)
      setError(err.message || '聚合执行失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    run('4')
    // Run once for 《三体》 when the page opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const stats = report?.stats
  const stageNames = (report?.pipeline ?? []).map((stage) => Object.keys(stage)[0])
  const shellText = report
    ? `db.reviews.aggregate([\n${report.pipeline.map((stage) => `  ${JSON.stringify(stage)}`).join(',\n')}\n])`
    : ''

  return (
    <>
      <Typography.Title level={4}>评论聚合分析</Typography.Title>
      <Typography.Paragraph type="secondary">
        后端用 Spring Data MongoDB 构建管道（ReviewAggregations.bookStats），下面展示实际发送给 MongoDB 的阶段与返回结果。
      </Typography.Paragraph>

      <Space style={{ marginBottom: 20 }}>
        <Select
          style={{ width: 280 }}
          value={bookId}
          onChange={setBookId}
          options={books.map((book) => ({ value: book.id, label: `${book.id} · ${book.title}` }))}
          showSearch
          optionFilterProp="label"
        />
        <Button type="primary" icon={<PlayCircleOutlined />} loading={loading} onClick={() => run()}>
          执行聚合
        </Button>
      </Space>

      {error ? <Alert type="error" showIcon message={error} style={{ marginBottom: 20 }} /> : null}

      {report ? (
        <>
          <Row gutter={16} style={{ marginBottom: 20 }}>
            <Col span={6}>
              <Card><Statistic title="评价数 reviewCount" value={stats.reviewCount} /></Card>
            </Col>
            <Col span={6}>
              <Card>
                <Statistic
                  title="总平均分 averageRating"
                  value={stats.averageRating ?? '—'}
                  precision={stats.averageRating != null ? 2 : undefined}
                />
              </Card>
            </Col>
            <Col span={6}>
              <Card><Statistic title="回复总数 totalReplies" value={stats.totalReplies} /></Card>
            </Col>
            <Col span={6}>
              <Card><Statistic title="服务端耗时" value={report.elapsedMs} precision={2} suffix="ms" /></Card>
            </Col>
          </Row>

          <Card title="管道阶段" style={{ marginBottom: 20 }}>
            <Steps
              size="small"
              current={stageNames.length}
              items={stageNames.map((name, index) => ({
                title: name,
                description: stageNote(name, index),
              }))}
            />
          </Card>

          <Card title="管道语句（mongosh 写法）" style={{ marginBottom: 20 }}>
            <pre className="pipeline-code" data-testid="pipeline-code">{shellText}</pre>
          </Card>
          <Row gutter={16}>
            <Col span={12}>
              <Card title="运行结果" style={{ height: '100%' }}>
                <pre className="pipeline-code">{JSON.stringify(report.result, null, 2)}</pre>
              </Card>
            </Col>
            <Col span={12}>
              <Card title="$match 执行计划（explain）" style={{ height: '100%' }}>
                <Descriptions column={1} size="small">
                  <Descriptions.Item label="winningPlan">
                    {report.plan.stages.map((stage) => (
                      <Tag key={stage} color={stage === 'IXSCAN' ? 'green' : stage === 'COLLSCAN' ? 'red' : 'blue'}>
                        {stage}
                      </Tag>
                    ))}
                  </Descriptions.Item>
                  <Descriptions.Item label="使用索引">{report.plan.indexName ?? '无（全集合扫描）'}</Descriptions.Item>
                  <Descriptions.Item label="扫描索引键">{report.plan.keysExamined ?? '—'}</Descriptions.Item>
                  <Descriptions.Item label="读取文档">
                    {report.plan.docsExamined ?? '—'} / 集合共 {report.plan.documentsInCollection} 条
                  </Descriptions.Item>
                </Descriptions>
              </Card>
            </Col>
          </Row>
        </>
      ) : null}
    </>
  )
}

export default AdminReviewPipelinePage

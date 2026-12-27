import { useState } from 'react'
import { Alert, Button, Card, Col, InputNumber, Row, Space, Statistic, Table, Tag, Typography } from 'antd'
import { API_BASE_URL, authHeaders } from '../services/api.js'

export default function GovernanceDemoPage() {
  const [bookId, setBookId] = useState(1)
  const [count, setCount] = useState(20)
  const [busy, setBusy] = useState(false)
  const [rows, setRows] = useState([])
  const [selected, setSelected] = useState(null)
  const [startedAt, setStartedAt] = useState('')
  const run = async (size) => {
    setBusy(true)
    setSelected(null)
    setStartedAt(new Date().toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false }))
    const result = await Promise.all(Array.from({ length: size }, async (_, index) => {
      const started = performance.now()
      const url = `${API_BASE_URL}/api/v1/books/${bookId}`
      try {
        const response = await fetch(url, { headers: authHeaders() })
        const body = await response.text()
        return { key: index + 1, url, status: response.status, ms: Math.round(performance.now() - started),
          retryAfter: response.headers.get('Retry-After'), limit: response.headers.get('X-RateLimit-Limit'), body }
      } catch (error) {
        return { key: index + 1, url, status: '网络错误', ms: Math.round(performance.now() - started), body: error.message }
      }
    }))
    setRows(result)
    setSelected(result.find(row => row.status === 429) ?? result[0])
    setBusy(false)
  }
  const success = rows.filter(row => row.status === 200).length
  const limited = rows.filter(row => row.status === 429).length
  return <Space direction="vertical" size={20} style={{ width: '100%' }}>
    <div><Typography.Title level={2}>缓存与限流验证</Typography.Title>
      <Typography.Text type="secondary">并发请求真实图书详情接口，保留 HTTP 状态、耗时与原始响应。测试时间：{startedAt || '尚未开始'}</Typography.Text></div>
    <Alert type="info" showIcon message="默认规则：图书详情共享每秒 5 次请求配额" description="超过阈值返回 HTTP 429；等待至少 1 秒后可再次访问。普通查询经过 Redis 缓存，订单结算继续使用真实库存。" />
    <Card><Space wrap>
      <span>图书 ID</span><InputNumber aria-label="图书 ID" min={1} precision={0} value={bookId} onChange={value => setBookId(value || 1)} />
      <span>并发请求数</span><InputNumber aria-label="并发请求数" min={6} max={100} precision={0} value={count} onChange={value => setCount(value || 20)} />
      <Button type="primary" loading={busy} onClick={() => run(count)}>发起并发压测</Button>
      <Button disabled={busy} onClick={() => run(1)}>单次查询 / 验证恢复</Button>
    </Space></Card>
    <Row gutter={16}>{[['总请求数', rows.length], ['HTTP 200', success], ['HTTP 429', limited], ['其他响应', rows.length - success - limited]].map(([title, value]) =>
      <Col span={6} key={title}><Card><Statistic title={title} value={value} /></Card></Col>)}</Row>
    {selected && <Card title={`原始响应 · 请求 #${selected.key} · HTTP ${selected.status}`}>
      <pre style={{ margin: 0, whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{`GET ${selected.url}\nHTTP ${selected.status}\nRetry-After: ${selected.retryAfter ?? '—'}\nX-RateLimit-Limit: ${selected.limit ?? '—'}\n\n${selected.body}`}</pre>
    </Card>}
    <Table size="small" dataSource={rows} pagination={{ pageSize: 10 }} onRow={row => ({ onClick: () => setSelected(row), style: { cursor: 'pointer' } })}
      columns={[{ title: '请求', dataIndex: 'key' }, { title: 'HTTP 状态', dataIndex: 'status', render: status => <Tag color={status === 429 ? 'red' : status === 200 ? 'green' : 'orange'}>{status}</Tag> },
        { title: '耗时（ms）', dataIndex: 'ms' }, { title: 'Retry-After', dataIndex: 'retryAfter', render: value => value || '—' },
        { title: '操作', render: () => '点击查看原始响应' }]} />
  </Space>
}

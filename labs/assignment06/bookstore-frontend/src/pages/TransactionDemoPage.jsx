import { useEffect, useState } from 'react'
import { Alert, Button, Card, InputNumber, Select, Space, Table, Tag, Typography, message } from 'antd'
import { request } from '../services/api.js'
import { useOrderQueue } from '../context/OrderQueueContext.jsx'

export default function TransactionDemoPage() {
  const [books, setBooks] = useState([])
  const [bookId, setBookId] = useState(null)
  const [quantity, setQuantity] = useState(1)
  const [busy, setBusy] = useState(false)
  const [history, setHistory] = useState([])
  const { submit } = useOrderQueue()
  useEffect(() => {
    request('/api/v1/books').then((data) => {
      const list = Array.isArray(data) ? data : data.data
      setBooks(list ?? [])
      setBookId(list?.[0]?.id ?? null)
    }).catch((error) => message.error(error.message))
  }, [])

  async function run(simulateOrderFailure) {
    setBusy(true)
    try {
      const before = await request(`/api/books/${bookId}`)
      const { ticket, settled } = await submit({ bookId, quantity, simulateOrderFailure },
        simulateOrderFailure ? '跨库回滚验证' : '正常下单验证')
      const final = await settled
      const after = await request(`/api/books/${bookId}`)
      setHistory((rows) => [{ key: ticket.queueId, book: before.title,
        mode: simulateOrderFailure ? '订单入库异常' : '正常下单', before: before.stock,
        after: after.stock, status: final?.status ?? 'UNKNOWN', order: final?.orderNo,
        detail: final?.message ?? '连接中断，请到订单页确认结果' }, ...rows])
    } catch (error) { message.error(error.message) }
    finally { setBusy(false) }
  }

  return <Space direction="vertical" size="large" style={{ width: '100%' }}>
    <div><Typography.Title level={2}>分布式事务验证</Typography.Title>
      <Typography.Paragraph type="secondary">库存中心与订单中心使用独立数据库。统一下单后，观察库存变化与订单结果。</Typography.Paragraph></div>
    <Alert type="info" showIcon message="验证方式"
      description="正常下单将扣减库存并创建订单；异常验证会在库存扣减成功、订单写入后抛出异常，由 Seata AT 自动恢复库存。异常按钮需后端开启演示开关。" />
    <Card title="选择书籍并运行">
      <Space wrap>
        <Select aria-label="验证书籍" style={{ width: 320 }} value={bookId} disabled={busy}
          onChange={setBookId} options={books.map((book) => ({ value: book.id, label: book.title }))} />
        <InputNumber aria-label="购买数量" min={1} max={1000} value={quantity} disabled={busy} onChange={setQuantity} />
        <Button type="primary" disabled={!bookId || !quantity || busy} loading={busy} onClick={() => run(false)}>正常下单</Button>
        <Button danger disabled={!bookId || !quantity || busy} onClick={() => run(true)}>模拟订单入库异常</Button>
      </Space>
    </Card>
    <Card title="本次会话的验证结果">
      <Table dataSource={history} pagination={false} scroll={{ x: 900 }} columns={[
        { title: '场景', dataIndex: 'mode' }, { title: '书籍', dataIndex: 'book' },
        { title: '下单前库存', dataIndex: 'before' }, { title: '完成后库存', dataIndex: 'after' },
        { title: '结果', dataIndex: 'status', render: (value) => <Tag color={value === 'SUCCEEDED' ? 'green' : 'red'}>{value}</Tag> },
        { title: '订单号', dataIndex: 'order', render: (value) => value || '未创建' },
        { title: '说明', dataIndex: 'detail' },
      ]} locale={{ emptyText: '选择一个场景开始验证，实际查询结果将在这里显示。' }} />
    </Card>
  </Space>
}

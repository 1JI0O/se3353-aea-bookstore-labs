import { useEffect, useMemo, useState } from 'react'
import { Button, Card, DatePicker, Form, Space, Statistic, Table, Typography, message } from 'antd'
import { getCurrentUser } from '../services/authService.js'
import { getCustomerBookStats } from '../services/statsService.js'
import { formatCurrency } from '../utils/format.js'

function CustomerStatsPage() {
  const currentUser = getCurrentUser()
  const [stats, setStats] = useState([])
  const [loading, setLoading] = useState(false)
  const [form] = Form.useForm()

  const summary = useMemo(() => ({
    quantity: stats.reduce((sum, item) => sum + item.quantity, 0),
    amount: stats.reduce((sum, item) => sum + item.amount, 0),
  }), [stats])

  const loadStats = async (values = {}) => {
    const range = values.range ?? []
    setLoading(true)
    try {
      setStats(await getCustomerBookStats(currentUser.id, {
        startAt: range[0]?.startOf('day').format('YYYY-MM-DDTHH:mm:ss'),
        endAt: range[1]?.endOf('day').format('YYYY-MM-DDTHH:mm:ss'),
      }))
    } catch (err) {
      message.error(err.message || '统计加载失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadStats()
  }, [])

  return (
    <>
      <Typography.Title level={4}>我的购书统计</Typography.Title>
      <Form form={form} layout="inline" onFinish={loadStats} style={{ marginBottom: 16 }}>
        <Form.Item name="range">
          <DatePicker.RangePicker />
        </Form.Item>
        <Form.Item>
          <Space>
            <Button type="primary" htmlType="submit">统计</Button>
            <Button onClick={() => { form.resetFields(); loadStats() }}>重置</Button>
          </Space>
        </Form.Item>
      </Form>
      <Space size="large" style={{ marginBottom: 20 }}>
        <Card>
          <Statistic title="购书总本数" value={summary.quantity} loading={loading} />
        </Card>
        <Card>
          <Statistic title="购书总金额" value={formatCurrency(summary.amount)} loading={loading} />
        </Card>
      </Space>
      <Table
        rowKey="bookId"
        loading={loading}
        dataSource={stats}
        columns={[
          { title: '书名', dataIndex: 'title' },
          { title: '作者', dataIndex: 'author' },
          { title: '购买数量', dataIndex: 'quantity' },
          { title: '金额', dataIndex: 'amount', render: formatCurrency },
        ]}
      />
    </>
  )
}

export default CustomerStatsPage

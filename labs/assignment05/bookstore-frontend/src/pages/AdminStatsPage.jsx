import { useEffect, useState } from 'react'
import { Button, Card, DatePicker, Form, Space, Table, Typography, message } from 'antd'
import { getAdminBookStats, getAdminUserStats } from '../services/statsService.js'
import { formatCurrency } from '../utils/format.js'

function AdminStatsPage() {
  const [bookStats, setBookStats] = useState([])
  const [userStats, setUserStats] = useState([])
  const [loading, setLoading] = useState(false)
  const [form] = Form.useForm()

  const loadStats = async (values = {}) => {
    const range = values.range ?? []
    const filters = {
      startAt: range[0]?.startOf('day').format('YYYY-MM-DDTHH:mm:ss'),
      endAt: range[1]?.endOf('day').format('YYYY-MM-DDTHH:mm:ss'),
    }
    setLoading(true)
    try {
      const [books, users] = await Promise.all([
        getAdminBookStats(filters),
        getAdminUserStats(filters),
      ])
      setBookStats(books)
      setUserStats(users)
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
      <Typography.Title level={4}>统计报表</Typography.Title>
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
      <Card title="热销榜" style={{ marginBottom: 20 }}>
        <Table
          rowKey="bookId"
          loading={loading}
          dataSource={bookStats}
          pagination={false}
          columns={[
            { title: '书名', dataIndex: 'title' },
            { title: '作者', dataIndex: 'author' },
            { title: '销量', dataIndex: 'quantity' },
            { title: '销售额', dataIndex: 'amount', render: formatCurrency },
          ]}
        />
      </Card>
      <Card title="消费榜">
        <Table
          rowKey="userId"
          loading={loading}
          dataSource={userStats}
          pagination={false}
          columns={[
            { title: '用户', dataIndex: 'username' },
            { title: '购书总数', dataIndex: 'quantity' },
            { title: '累计消费', dataIndex: 'amount', render: formatCurrency },
          ]}
        />
      </Card>
    </>
  )
}

export default AdminStatsPage

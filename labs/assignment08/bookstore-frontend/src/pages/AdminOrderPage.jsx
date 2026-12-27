import { useEffect, useState } from 'react'
import { Button, DatePicker, Form, Input, Space, Table, Tag, Typography, message } from 'antd'
import { searchAllOrders } from '../services/orderService.js'
import { formatCurrency } from '../utils/format.js'

function AdminOrderPage() {
  const [orders, setOrders] = useState([])
  const [loading, setLoading] = useState(false)
  const [form] = Form.useForm()

  const loadOrders = async (values = {}) => {
    setLoading(true)
    try {
      const range = values.range ?? []
      setOrders(await searchAllOrders({
        bookTitle: values.bookTitle,
        startAt: range[0]?.startOf('day').format('YYYY-MM-DDTHH:mm:ss'),
        endAt: range[1]?.endOf('day').format('YYYY-MM-DDTHH:mm:ss'),
      }))
    } catch (err) {
      message.error(err.message || '订单加载失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadOrders()
  }, [])

  return (
    <>
      <Typography.Title level={4}>订单管理</Typography.Title>
      <Form form={form} layout="inline" onFinish={loadOrders} style={{ marginBottom: 16 }}>
        <Form.Item name="range">
          <DatePicker.RangePicker />
        </Form.Item>
        <Form.Item name="bookTitle">
          <Input placeholder="书名过滤" allowClear />
        </Form.Item>
        <Form.Item>
          <Space>
            <Button type="primary" htmlType="submit">搜索</Button>
            <Button onClick={() => { form.resetFields(); loadOrders() }}>重置</Button>
          </Space>
        </Form.Item>
      </Form>
      <Table
        rowKey="id"
        loading={loading}
        dataSource={orders}
        expandable={{
          expandedRowRender: (order) => (
            <Table
              rowKey="bookId"
              pagination={false}
              dataSource={order.items}
              columns={[
                { title: '书名', dataIndex: 'title' },
                { title: '数量', dataIndex: 'quantity' },
                { title: '单价', dataIndex: 'unitPrice', render: formatCurrency },
                { title: '小计', dataIndex: 'subtotal', render: formatCurrency },
              ]}
            />
          ),
        }}
        columns={[
          { title: '订单号', dataIndex: 'orderNo' },
          { title: '下单用户（昵称快照）', dataIndex: 'userNickname' },
          { title: '图书', render: (_, order) => `${order.itemCount} 种 / ${order.totalQuantity} 册` },
          { title: '状态', dataIndex: 'status', render: (status) => <Tag>{status}</Tag> },
          { title: '下单时间', dataIndex: 'createdAtText' },
          { title: '总额', dataIndex: 'totalAmount', render: formatCurrency },
        ]}
      />
    </>
  )
}

export default AdminOrderPage

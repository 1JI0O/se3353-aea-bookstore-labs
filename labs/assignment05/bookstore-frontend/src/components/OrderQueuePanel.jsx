import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Badge, Button, Card, Space, Tag, Typography } from 'antd'
import {
  CheckCircleOutlined,
  ClockCircleOutlined,
  CloseCircleOutlined,
  CloseOutlined,
  ExclamationCircleOutlined,
  SyncOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons'
import { useOrderQueue } from '../context/OrderQueueContext.jsx'
import './OrderQueuePanel.css'

const statusTagMap = {
  QUEUED: { color: 'blue', text: '排队中', icon: <ClockCircleOutlined /> },
  PROCESSING: { color: 'processing', text: '处理中', icon: <SyncOutlined spin /> },
  SUCCEEDED: { color: 'success', text: '成功', icon: <CheckCircleOutlined /> },
  FAILED: { color: 'error', text: '失败', icon: <CloseCircleOutlined /> },
  LOST: { color: 'warning', text: '推送中断', icon: <ExclamationCircleOutlined /> },
}

const isFinal = (status) => status === 'SUCCEEDED' || status === 'FAILED' || status === 'LOST'

function OrderQueuePanel() {
  const { tickets, dismiss } = useOrderQueue()
  const [collapsed, setCollapsed] = useState(false)

  if (tickets.length === 0) {
    return null
  }
  const activeCount = tickets.filter((item) => !isFinal(item.status)).length

  return (
    <Card
      className="order-queue-panel"
      size="small"
      styles={{ body: collapsed ? { display: 'none' } : undefined }}
      title={
        <Space>
          <ThunderboltOutlined />
          订单排队进度
          <Badge count={activeCount} color="#2f6fed" />
        </Space>
      }
      extra={
        <Button type="link" size="small" onClick={() => setCollapsed((value) => !value)}>
          {collapsed ? '展开' : '收起'}
        </Button>
      }
    >
      {collapsed ? null : (
        <div className="order-queue-list">
          {tickets.map((item) => (
            <TicketItem key={item.queueId} ticket={item} onDismiss={() => dismiss(item.queueId)} />
          ))}
        </div>
      )}
    </Card>
  )
}

function TicketItem({ ticket, onDismiss }) {
  const tag = statusTagMap[ticket.status] ?? statusTagMap.QUEUED
  return (
    <div className="order-queue-item" data-queue-id={ticket.queueId} data-status={ticket.status}>
      <div className="order-queue-item-head">
        <Typography.Text strong ellipsis className="order-queue-label">
          {ticket.label}
        </Typography.Text>
        <Tag color={tag.color} icon={tag.icon}>
          {tag.text}
        </Tag>
        {isFinal(ticket.status) ? (
          <Button type="text" size="small" icon={<CloseOutlined />} onClick={onDismiss} aria-label="移除" />
        ) : null}
      </div>
      <Typography.Text type="secondary" className="order-queue-id">
        排队 ID：{ticket.queueId}
      </Typography.Text>
      <ol className="order-queue-log">
        {ticket.log.map((entry, index) => (
          <li key={index}>
            <span className="order-queue-time">+{Math.round(entry.at)} ms</span>
            <span>
              {entry.text}
              {entry.detail ? <span className="order-queue-detail"> · {entry.detail}</span> : null}
            </span>
          </li>
        ))}
      </ol>
      {ticket.orderNo ? (
        <Typography.Text className="order-queue-result">
          订单号：<Link to="/orders">{ticket.orderNo}</Link>
        </Typography.Text>
      ) : null}
      {ticket.status === 'FAILED' || ticket.status === 'LOST' ? (
        <Typography.Text type="danger" className="order-queue-result">
          {ticket.message}
        </Typography.Text>
      ) : null}
    </div>
  )
}

export default OrderQueuePanel

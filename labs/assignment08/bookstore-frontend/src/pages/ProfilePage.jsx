import { useEffect, useState } from 'react'
import {
  Alert,
  Card,
  Avatar,
  Tag,
  Typography,
  Statistic,
  Descriptions,
  Row,
  Col,
  Button,
  Form,
  Input,
  Space,
  message,
} from 'antd'
import { EditOutlined, SaveOutlined } from '@ant-design/icons'
import { getCurrentUser, getUserInitial, setCurrentUser } from '../services/authService.js'
import { getCart } from '../services/cartService.js'
import { getOrders } from '../services/orderService.js'
import { updateProfile } from '../services/userService.js'
import './ProfilePage.css'

function ProfilePage() {
  const currentUser = getCurrentUser()
  const [formData, setFormData] = useState({
    username: currentUser.username,
    nickname: currentUser.nickname ?? currentUser.username,
    email: currentUser.email ?? '',
    phone: currentUser.phone ?? '',
    address: currentUser.address ?? '',
  })
  const [stats, setStats] = useState({
    cartCount: 0,
    orderCount: 0,
    pendingOrderCount: 0,
  })
  const [statsLoading, setStatsLoading] = useState(true)
  const [statsError, setStatsError] = useState('')
  const [editing, setEditing] = useState(false)
  const [form] = Form.useForm()

  useEffect(() => {
    let ignore = false

    async function loadProfileStats() {
      try {
        setStatsLoading(true)
        const [cart, orders] = await Promise.all([
          getCart(currentUser.id),
          getOrders(currentUser.id),
        ])

        if (!ignore) {
          setStats({
            cartCount: cart.items.reduce(
              (sum, item) => sum + Number(item.quantity ?? 0),
              0,
            ),
            orderCount: orders.length,
            pendingOrderCount: orders.filter(
              (order) => order.status === 'pending',
            ).length,
          })
          setStatsError('')
        }
      } catch (err) {
        if (!ignore) {
          setStatsError(err.message || '个人页统计加载失败')
        }
      } finally {
        if (!ignore) {
          setStatsLoading(false)
        }
      }
    }

    loadProfileStats()
    return () => {
      ignore = true
    }
  }, [currentUser.id])

  const handleEdit = () => {
    form.setFieldsValue(formData)
    setEditing(true)
  }

  const handleCancel = () => {
    form.resetFields()
    setEditing(false)
  }

  const handleSave = async () => {
    try {
      const values = await form.validateFields()
      // 昵称写入后端 users.nickname；历史订单中的 user_nickname 是下单时快照，不会被改写。
      const saved = await updateProfile(currentUser.id, { nickname: values.nickname })
      const nextData = { ...formData, ...values, nickname: saved.nickname }
      setFormData(nextData)
      setCurrentUser({ ...currentUser, ...nextData })
      setEditing(false)
      message.success('个人信息已更新')
    } catch (err) {
      message.error(err?.message || '请检查表单填写是否正确')
    }
  }

  return (
    <>
      <Typography.Title level={4}>个人信息</Typography.Title>

      <Card className="profile-hero">
        <Space size="large" align="start">
          <Avatar size={72} className="profile-avatar">
            {getUserInitial(formData)}
          </Avatar>
          <div>
            <Typography.Title level={3} style={{ marginBottom: 8 }}>
              {formData.nickname}
            </Typography.Title>
            <Space wrap>
              <Tag color="blue">已登录</Tag>
              <Typography.Text type="secondary">
                登录用户资料来自后端用户接口
              </Typography.Text>
            </Space>
          </div>
        </Space>
        <Typography.Paragraph type="secondary" className="profile-bio">
          本页统计通过购物车和订单接口实时读取，后端异常时只显示错误提示，不使用前端静态业务数据。
        </Typography.Paragraph>
      </Card>

      {statsError ? (
        <Alert
          type="error"
          showIcon
          message="个人统计加载失败"
          description={statsError}
          style={{ marginBottom: 20 }}
        />
      ) : null}

      <Row gutter={16} className="profile-stats-row">
        <Col xs={24} md={8}>
          <Card>
            <Statistic
              title="购物车商品"
              value={stats.cartCount}
              loading={statsLoading}
              valueStyle={{ color: '#4263eb' }}
            />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic
              title="历史订单"
              value={stats.orderCount}
              loading={statsLoading}
              valueStyle={{ color: '#4263eb' }}
            />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic
              title="待处理订单"
              value={stats.pendingOrderCount}
              loading={statsLoading}
              valueStyle={{ color: '#4263eb' }}
            />
          </Card>
        </Col>
      </Row>

      <div className="profile-edit-bar">
        {!editing ? (
          <Button type="primary" icon={<EditOutlined />} onClick={handleEdit}>
            编辑资料
          </Button>
        ) : (
          <Space>
            <Button onClick={handleCancel}>取消</Button>
            <Button type="primary" icon={<SaveOutlined />} onClick={handleSave}>
              保存
            </Button>
          </Space>
        )}
      </div>

      {!editing ? (
        <Row gutter={20}>
          <Col xs={24} lg={12}>
            <Card title="账号资料">
              <Descriptions column={1}>
                <Descriptions.Item label="用户名">
                  {formData.username}
                </Descriptions.Item>
                <Descriptions.Item label="昵称">
                  {formData.nickname}
                </Descriptions.Item>
                <Descriptions.Item label="用户 ID">
                  {currentUser.id}
                </Descriptions.Item>
                <Descriptions.Item label="账号状态">
                  <Tag color="green">正常</Tag>
                </Descriptions.Item>
              </Descriptions>
            </Card>
          </Col>
          <Col xs={24} lg={12}>
            <Card title="联系信息">
              <Descriptions column={1}>
                <Descriptions.Item label="邮箱">
                  {formData.email || '未填写'}
                </Descriptions.Item>
                <Descriptions.Item label="手机号">
                  {formData.phone || '未填写'}
                </Descriptions.Item>
                <Descriptions.Item label="收货地址">
                  {formData.address || '未填写'}
                </Descriptions.Item>
              </Descriptions>
            </Card>
          </Col>
        </Row>
      ) : (
        <Form form={form} layout="vertical" initialValues={formData}>
          <Row gutter={20}>
            <Col xs={24} lg={12}>
              <Card title="账号资料">
                <Form.Item label="用户名" name="username" extra="登录名不可修改">
                  <Input disabled />
                </Form.Item>
                <Form.Item
                  label="昵称"
                  name="nickname"
                  extra="修改后新订单使用新昵称，历史订单保留下单时的昵称快照"
                  rules={[{ required: true, whitespace: true, message: '请输入昵称' }, { max: 64, message: '昵称不能超过 64 个字符' }]}
                >
                  <Input />
                </Form.Item>
                <Form.Item label="用户 ID">
                  <Input value={currentUser.id} disabled />
                </Form.Item>
              </Card>
            </Col>
            <Col xs={24} lg={12}>
              <Card title="联系信息">
                <Form.Item
                  label="邮箱"
                  name="email"
                  rules={[{ type: 'email', message: '请输入有效的邮箱地址' }]}
                >
                  <Input />
                </Form.Item>
                <Form.Item label="手机号" name="phone">
                  <Input />
                </Form.Item>
                <Form.Item label="收货地址" name="address">
                  <Input.TextArea rows={2} />
                </Form.Item>
              </Card>
            </Col>
          </Row>
        </Form>
      )}
    </>
  )
}

export default ProfilePage

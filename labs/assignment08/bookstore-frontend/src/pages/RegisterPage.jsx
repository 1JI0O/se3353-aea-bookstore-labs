import { Link, useNavigate } from 'react-router-dom'
import { BookOutlined } from '@ant-design/icons'
import { Button, Card, Form, Input, Typography, message } from 'antd'
import { registerUser } from '../services/userService.js'
import './AuthPage.css'

function RegisterPage() {
  const navigate = useNavigate()

  const handleFinish = async (values) => {
    try {
      await registerUser(values)
      message.success('注册成功')
      navigate('/login')
    } catch (err) {
      message.error(err.message || '注册失败')
    }
  }

  return (
    <main className="auth-page">
      <Card className="auth-card">
        <div className="auth-brand">
          <BookOutlined />
          <span>书香书店</span>
        </div>
        <Typography.Title level={3}>注册</Typography.Title>
        <Form layout="vertical" onFinish={handleFinish}>
          <Form.Item
            label="用户名"
            name="username"
            rules={[{ required: true, message: '请输入用户名' }]}
          >
            <Input placeholder="例如 zhangsan" />
          </Form.Item>
          <Form.Item label="昵称（选填，默认同用户名）" name="nickname" rules={[{ max: 64, message: '昵称不能超过 64 个字符' }]}>
            <Input placeholder="例如：书虫小明" />
          </Form.Item>
          <Form.Item
            label="密码"
            name="password"
            rules={[{ required: true, message: '请输入密码' }]}
          >
            <Input.Password placeholder="请输入密码" />
          </Form.Item>
          <Form.Item
            label="重复密码"
            name="confirmPassword"
            dependencies={['password']}
            rules={[
              { required: true, message: '请再次输入密码' },
              ({ getFieldValue }) => ({
                validator(_, value) {
                  if (!value || getFieldValue('password') === value) {
                    return Promise.resolve()
                  }
                  return Promise.reject(new Error('两次输入的密码不一致'))
                },
              }),
            ]}
          >
            <Input.Password placeholder="请再次输入密码" />
          </Form.Item>
          <Form.Item
            label="邮箱"
            name="email"
            rules={[
              { required: true, message: '请输入邮箱' },
              { type: 'email', message: '请输入有效的邮箱地址' },
            ]}
          >
            <Input placeholder="name@example.com" />
          </Form.Item>
          <Form.Item label="手机号" name="phone">
            <Input placeholder="000-0000-0001" />
          </Form.Item>
          <Form.Item label="地址" name="address">
            <Input placeholder="收货地址" />
          </Form.Item>
          <Button type="primary" htmlType="submit" block size="large">
            注册
          </Button>
        </Form>
        <p className="auth-footer">
          已有账号？<Link to="/login">返回登录</Link>
        </p>
      </Card>
    </main>
  )
}

export default RegisterPage

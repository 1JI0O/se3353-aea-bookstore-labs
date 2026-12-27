import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useState } from 'react'
import { Card, Form, Input, Button, Checkbox, Typography, message } from 'antd'
import { loginUser } from '../services/userService.js'
import { setCurrentUser } from '../services/authService.js'
import './LoginPage.css'

function LoginPage() {
  const navigate = useNavigate()
  const location = useLocation()
  const [submitting, setSubmitting] = useState(false)
  const from = location.state?.from?.pathname || '/books'

  const handleFinish = async (values) => {
    try {
      setSubmitting(true)
      const { user, accessToken, expiresIn } = await loginUser(values)
      setCurrentUser(user, accessToken, expiresIn)
      message.success('登录成功')
      navigate(from, { replace: true })
    } catch (err) {
      message.error(err.message || '登录失败')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="login-page">
      <Card style={{ width: 380, borderRadius: 16 }}>
        <Typography.Title level={3} style={{ marginBottom: 28 }}>
          登录
        </Typography.Title>

        <Form layout="vertical" onFinish={handleFinish}>
          <Form.Item
            label="用户名"
            name="username"
            rules={[{ required: true, message: '请输入用户名' }]}
          >
            <Input placeholder="请输入用户名" />
          </Form.Item>

          <Form.Item
            label="密码"
            name="password"
            rules={[{ required: true, message: '请输入密码' }]}
          >
            <Input.Password placeholder="请输入密码" />
          </Form.Item>

          <Form.Item>
            <div className="login-options">
              <Checkbox>记住我</Checkbox>
              <Typography.Link>忘记密码？</Typography.Link>
            </div>
          </Form.Item>

          <Form.Item>
            <Button
              type="primary"
              htmlType="submit"
              block
              size="large"
              loading={submitting}
            >
              登 录
            </Button>
          </Form.Item>
        </Form>

        <div className="login-footer">
          还没有账号？
          <Link to="/register">
            <Typography.Link strong>立即注册</Typography.Link>
          </Link>
        </div>
      </Card>
    </div>
  )
}

export default LoginPage

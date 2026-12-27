import { useEffect, useState } from 'react'
import { Button, Space, Table, Tag, Typography, message } from 'antd'
import { getUsers, setUserEnabled } from '../services/userService.js'

function AdminUserPage() {
  const [users, setUsers] = useState([])
  const [loading, setLoading] = useState(false)

  const loadUsers = async () => {
    setLoading(true)
    try {
      setUsers(await getUsers())
    } catch (err) {
      message.error(err.message || '用户加载失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadUsers()
  }, [])

  const toggleEnabled = async (user) => {
    try {
      const nextUser = await setUserEnabled(user.id, !user.enabled)
      setUsers((prev) => prev.map((item) => (item.id === nextUser.id ? nextUser : item)))
      message.success(nextUser.enabled ? '用户已解禁' : '用户已禁用')
    } catch (err) {
      message.error(err.message || '操作失败')
    }
  }

  return (
    <>
      <Typography.Title level={4}>用户管理</Typography.Title>
      <Table
        rowKey="id"
        loading={loading}
        dataSource={users}
        columns={[
          { title: 'ID', dataIndex: 'id' },
          { title: '用户名', dataIndex: 'username' },
          { title: '昵称', dataIndex: 'nickname' },
          { title: '邮箱', dataIndex: 'email' },
          { title: '角色', dataIndex: 'role', render: (role) => <Tag color={role === 'ADMIN' ? 'purple' : 'blue'}>{role === 'ADMIN' ? '管理员' : '顾客'}</Tag> },
          { title: '状态', dataIndex: 'enabled', render: (enabled) => <Tag color={enabled ? 'green' : 'red'}>{enabled ? '正常' : '已禁用'}</Tag> },
          {
            title: '操作',
            render: (_, user) => (
              <Space>
                <Button size="small" disabled={user.role === 'ADMIN'} onClick={() => toggleEnabled(user)}>
                  {user.enabled ? '禁用' : '解禁'}
                </Button>
              </Space>
            ),
          },
        ]}
      />
    </>
  )
}

export default AdminUserPage

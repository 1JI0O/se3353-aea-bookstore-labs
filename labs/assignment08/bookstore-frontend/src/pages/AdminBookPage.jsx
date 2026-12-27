import { useEffect, useState } from 'react'
import { Button, Form, Input, InputNumber, Modal, Popconfirm, Space, Table, Typography, message } from 'antd'
import { createBook, deleteBook, getBooks, updateBook } from '../services/bookService.js'
import { formatCurrency } from '../utils/format.js'

function AdminBookPage() {
  const [result, setResult] = useState({ content: [], total: 0 })
  const [query, setQuery] = useState({ keyword: '', page: 1, size: 10 })
  const [loading, setLoading] = useState(false)
  const [editingBook, setEditingBook] = useState(null)
  const [modalOpen, setModalOpen] = useState(false)
  const [form] = Form.useForm()

  // 10 万本书只按页从后端取，不再一次性加载后在前端过滤
  const loadBooks = async (nextQuery = query) => {
    setLoading(true)
    try {
      setResult(await getBooks(nextQuery))
    } catch (err) {
      message.error(err.message || '书籍加载失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadBooks(query)
  }, [query])

  const openEditor = (book = null) => {
    setEditingBook(book)
    setModalOpen(true)
    form.setFieldsValue(book ?? { stock: 0, price: 0 })
  }

  const handleSubmit = async () => {
    const values = await form.validateFields()
    try {
      if (editingBook) {
        await updateBook(editingBook.id, values)
        message.success('书籍已更新')
      } else {
        await createBook(values)
        message.success('书籍已添加')
      }
      setModalOpen(false)
      await loadBooks()
    } catch (err) {
      message.error(err.message || '保存失败')
    }
  }

  const handleDelete = async (id) => {
    try {
      await deleteBook(id)
      message.success('书籍已删除')
      await loadBooks()
    } catch (err) {
      message.error(err.message || '删除失败')
    }
  }

  return (
    <>
      <div className="book-list-header">
        <Typography.Title level={4} style={{ marginBottom: 0 }}>书籍管理</Typography.Title>
        <Space>
          <Input.Search placeholder="按书名搜索" allowClear onSearch={(value) => setQuery((prev) => ({ ...prev, keyword: value.trim(), page: 1 }))} />
          <Button type="primary" onClick={() => openEditor()}>添加图书</Button>
        </Space>
      </div>
      <Table
        rowKey="id"
        loading={loading}
        dataSource={result.content}
        pagination={{
          current: query.page,
          pageSize: query.size,
          total: result.total,
          showTotal: (total) => `共 ${total} 本`,
          onChange: (page, size) => setQuery((prev) => ({ ...prev, page, size })),
        }}
        columns={[
          { title: '封面', dataIndex: 'cover', render: (src, book) => <img src={src || '/images/book-placeholder.svg'} alt={`${book.title}封面`} style={{ width: 42, height: 56, objectFit: 'cover' }} /> },
          { title: '书名', dataIndex: 'title' },
          { title: '作者', dataIndex: 'author' },
          { title: 'ISBN', dataIndex: 'isbn' },
          { title: '分类', dataIndex: 'category' },
          { title: '库存', dataIndex: 'stock' },
          { title: '定价', dataIndex: 'price', render: formatCurrency },
          {
            title: '操作',
            render: (_, book) => (
              <Space>
                <Button size="small" onClick={() => openEditor(book)}>编辑</Button>
                <Popconfirm title="确认删除这本书？" onConfirm={() => handleDelete(book.id)}>
                  <Button size="small" danger>删除</Button>
                </Popconfirm>
              </Space>
            ),
          },
        ]}
      />
      <Modal
        title={editingBook ? '编辑图书' : '添加图书'}
        open={modalOpen}
        onOk={handleSubmit}
        onCancel={() => setModalOpen(false)}
        width={720}
      >
        <Form form={form} layout="vertical">
          <Form.Item label="书名" name="title" rules={[{ required: true, message: '请输入书名' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="作者" name="author" rules={[{ required: true, message: '请输入作者' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="ISBN" name="isbn">
            <Input />
          </Form.Item>
          <Form.Item label="封面 URL" name="cover">
            <Input />
          </Form.Item>
          <Form.Item label="分类" name="category">
            <Input />
          </Form.Item>
          <Form.Item label="出版社" name="publisher">
            <Input />
          </Form.Item>
          <Form.Item label="定价" name="price" rules={[{ required: true, message: '请输入定价' }]}>
            <InputNumber min={0} precision={2} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="库存" name="stock" rules={[{ required: true, message: '请输入库存' }]}>
            <InputNumber min={0} precision={0} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="简介" name="description">
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </>
  )
}

export default AdminBookPage

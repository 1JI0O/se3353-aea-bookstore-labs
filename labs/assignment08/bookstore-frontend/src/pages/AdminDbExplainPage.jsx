import { useEffect, useState } from 'react'
import {
  Alert, Button, Card, Descriptions, Form, InputNumber, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import { explainCategoryPriceQuery, getCategories } from '../services/bookService.js'

const STATEMENTS = {
  business: { title: '① 业务查询：分类 + 价格区间，取整行', expect: '预期 type=range，Extra=Using index condition（索引条件下推后回表）' },
  covering: { title: '② 覆盖索引：只取索引内的列', expect: '预期 type=range，Extra=Using index（无需回表）' },
  ignoreIndex: { title: '③ 对照组：IGNORE INDEX 强制不用索引', expect: '预期 type=ALL，全表扫描约 10 万行' },
  noLeadingColumn: { title: '④ 反例：缺少前导列 category', expect: '违反最左前缀原则，复合索引无法用于定位' },
}

const PLAN_COLUMNS = ['id', 'select_type', 'table', 'partitions', 'type', 'possible_keys', 'key', 'key_len', 'ref', 'rows', 'filtered', 'Extra']
const HIGHLIGHT = new Set(['type', 'key', 'Extra'])

function typeColor(type) {
  if (['const', 'eq_ref', 'ref', 'range'].includes(type)) return 'green'
  if (type === 'index') return 'orange'
  return 'red'
}

function explainRow(row) {
  const usesIndex = Boolean(row.key)
  const notes = [
    `type=${row.type}：${row.type === 'range' ? '在索引上做范围扫描，只读取命中区间' : row.type === 'ALL' ? '全表扫描，逐行读取后再过滤' : '访问类型'}`,
    `key=${row.key ?? 'NULL'}：${usesIndex ? '实际使用的索引' : '没有使用任何索引'}`,
    `key_len=${row.key_len ?? 'NULL'}：${row.key_len === '263' ? 'category(64×4+2=258) + price DECIMAL(10,2)(5) = 263，两列都参与了范围定位' : row.key_len ? '使用的索引前缀长度' : '未使用索引'}`,
    `rows=${row.rows}：优化器估计需要扫描的行数`,
    `Extra=${row.Extra ?? ''}`,
  ]
  return { usesIndex, notes }
}

function AdminDbExplainPage() {
  const [categories, setCategories] = useState([])
  const [plans, setPlans] = useState([])
  const [loading, setLoading] = useState(false)
  const [form] = Form.useForm()

  const run = async (values) => {
    setLoading(true)
    try {
      setPlans(await explainCategoryPriceQuery(values))
    } catch (err) {
      message.error(err.message || '执行计划获取失败')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    getCategories().then(setCategories).catch(() => setCategories([]))
    run({ category: '计算机科学', minPrice: 50, maxPrice: 100 })
  }, [])

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div>
        <Typography.Title level={4}>索引与执行计划</Typography.Title>
        <Typography.Paragraph type="secondary">
          图书表共 10 万余条数据，复合索引 <Typography.Text code>idx_books_category_price (category, price)</Typography.Text>。
          下列 SQL 文本固定，参数以占位符绑定，由库存服务在 MySQL 上实时执行 EXPLAIN / EXPLAIN ANALYZE，并实际运行计时。
        </Typography.Paragraph>
      </div>
      <Card>
        <Form form={form} layout="inline" initialValues={{ category: '计算机科学', minPrice: 50, maxPrice: 100 }} onFinish={run}>
          <Form.Item label="分类" name="category" rules={[{ required: true }]}>
            <Select style={{ width: 160 }} options={categories.map((item) => ({ value: item, label: item }))} />
          </Form.Item>
          <Form.Item label="价格区间" name="minPrice" rules={[{ required: true }]}>
            <InputNumber min={0} precision={2} />
          </Form.Item>
          <Form.Item name="maxPrice" rules={[{ required: true }]}>
            <InputNumber min={0} precision={2} />
          </Form.Item>
          <Form.Item>
            <Button type="primary" htmlType="submit" loading={loading}>执行 EXPLAIN</Button>
          </Form.Item>
        </Form>
      </Card>
      {plans.map((item) => {
        const meta = STATEMENTS[item.name] ?? { title: item.name, expect: '' }
        const row = item.plan[0] ?? {}
        const { usesIndex, notes } = explainRow(row)
        return (
          <Card key={item.name} title={meta.title} extra={<Tag color={usesIndex ? 'green' : 'red'}>{usesIndex ? '索引生效' : '未使用索引'}</Tag>}>
            <Typography.Paragraph>
              <Typography.Text code>{`EXPLAIN ${item.sql}`}</Typography.Text>
              <br />
              <Typography.Text type="secondary">参数：{item.params.join(' , ')}　{meta.expect}</Typography.Text>
            </Typography.Paragraph>
            <Table
              size="small"
              bordered
              pagination={false}
              rowKey={(_, index) => index}
              dataSource={item.plan}
              scroll={{ x: 1100 }}
              columns={PLAN_COLUMNS.map((column) => ({
                title: HIGHLIGHT.has(column) ? <Typography.Text strong type="danger">{column}</Typography.Text> : column,
                dataIndex: column,
                render: (value) => {
                  const text = value === null || value === undefined ? 'NULL' : String(value)
                  if (column === 'type') return <Tag color={typeColor(text)}>{text}</Tag>
                  if (column === 'key' || column === 'Extra') return <Typography.Text strong>{text}</Typography.Text>
                  return text
                },
              }))}
            />
            <Descriptions size="small" column={2} style={{ marginTop: 12 }}>
              <Descriptions.Item label="实际返回行数">{item.rowsReturned}</Descriptions.Item>
              <Descriptions.Item label="JDBC 耗时（预热后 5 次取最快）">{item.elapsedMs} ms</Descriptions.Item>
            </Descriptions>
            <Typography.Text type="secondary">EXPLAIN ANALYZE（MySQL 服务端实际执行）：</Typography.Text>
            <pre style={{ whiteSpace: 'pre-wrap', background: '#f6f8fa', padding: 10, borderRadius: 6, fontSize: 12, margin: '6px 0 12px' }}>{item.analyze}</pre>
            <Alert type={usesIndex ? 'success' : 'warning'} showIcon message={notes.join('；')} />
          </Card>
        )
      })}
    </Space>
  )
}

export default AdminDbExplainPage

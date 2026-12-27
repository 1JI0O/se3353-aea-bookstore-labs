import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Alert, Button, Card, Col, Row, Statistic, Tag, Typography, message } from 'antd'
import { DatabaseOutlined, ReloadOutlined, SyncOutlined } from '@ant-design/icons'
import SemanticSearchPanel from '../components/SemanticSearchPanel.jsx'
import { getCurrentUser } from '../services/authService.js'
import { getSemanticSearchStatus, syncBookVectors } from '../services/semanticSearchService.js'

function SemanticSearchPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const [status, setStatus] = useState(null)
  const [statusError, setStatusError] = useState('')
  const [syncing, setSyncing] = useState(false)
  const currentUser = getCurrentUser()

  const loadStatus = async () => {
    try {
      const data = await getSemanticSearchStatus()
      setStatus(data)
      setStatusError('')
    } catch (err) {
      setStatusError(err.message || '无法连接 Milvus 向量库状态接口')
    }
  }

  useEffect(() => {
    loadStatus()
  }, [])

  const handleSyncVectors = async () => {
    try {
      setSyncing(true)
      const resp = await syncBookVectors()
      message.success(`已重新向量化并同步 ${resp.syncedCount} 本图书至 Milvus（耗时 ${resp.latencyMs} ms）`)
      await loadStatus()
    } catch (err) {
      message.error(err.message || '同步向量失败')
    } finally {
      setSyncing(false)
    }
  }

  const handleSyncUrlParams = ({ query, category, maxPrice }) => {
    const next = new URLSearchParams()
    if (query) next.set('q', query)
    if (category) next.set('category', category)
    if (maxPrice != null && maxPrice !== '') next.set('maxPrice', String(maxPrice))
    setSearchParams(next, { replace: true })
  }

  return (
    <div>
      <Card
        bordered={false}
        style={{ marginBottom: 20, borderRadius: 14, border: '1px solid #e2e8f0' }}
        title={
          <span style={{ display: 'inline-flex', alignItems: 'center', gap: 8 }}>
            <DatabaseOutlined style={{ color: '#4f46e5' }} />
            Milvus 向量库运行状态
          </span>
        }
        extra={
          <div style={{ display: 'flex', gap: 8 }}>
            <Button size="small" icon={<ReloadOutlined />} onClick={loadStatus}>
              刷新状态
            </Button>
            {currentUser?.role === 'ADMIN' && (
              <Button
                size="small"
                type="primary"
                icon={<SyncOutlined spin={syncing} />}
                loading={syncing}
                onClick={handleSyncVectors}
              >
                全量重建向量
              </Button>
            )}
          </div>
        }
      >
        {statusError ? (
          <Alert type="warning" showIcon message={statusError} />
        ) : (
          <Row gutter={[16, 16]}>
            <Col xs={12} sm={6}>
              <Statistic
                title="Collection 集合"
                value={status?.collectionName || 'book_vectors'}
                valueStyle={{ fontSize: '1.1rem', fontWeight: 700 }}
              />
            </Col>
            <Col xs={12} sm={6}>
              <Statistic
                title="向量索引与度量"
                value={`${status?.indexType || 'HNSW'} / ${status?.metricType || 'COSINE'}`}
                valueStyle={{ fontSize: '1.1rem', fontWeight: 700, color: '#4f46e5' }}
              />
            </Col>
            <Col xs={12} sm={6}>
              <Statistic
                title="Embedding 模型"
                value={`${status?.embeddingModel || 'bge-m3'} (${status?.embeddingDimension || 1024}d)`}
                valueStyle={{ fontSize: '1.1rem', fontWeight: 700 }}
              />
            </Col>
            <Col xs={12} sm={6}>
              <Statistic
                title="已入库图书向量"
                value={status?.entityCount ?? 0}
                suffix={
                  <Tag color={status?.loaded ? 'success' : 'warning'} style={{ marginLeft: 6 }}>
                    {status?.loaded ? '已加载' : '未加载'}
                  </Tag>
                }
                valueStyle={{ fontSize: '1.15rem', fontWeight: 700, color: '#059669' }}
              />
            </Col>
          </Row>
        )}
      </Card>

      <SemanticSearchPanel
        initialQuery={searchParams.get('q') || ''}
        initialCategory={searchParams.get('category') || ''}
        initialMaxPrice={searchParams.get('maxPrice') || ''}
        categories={status?.categories}
        onSyncUrlParams={handleSyncUrlParams}
      />

      <Typography.Text type="secondary" style={{ fontSize: '0.82rem' }}>
        提示：点击任意召回图书卡片即可直接跳转至对应图书详情页，支持加入购物车与立即下单。
      </Typography.Text>
    </div>
  )
}

export default SemanticSearchPage

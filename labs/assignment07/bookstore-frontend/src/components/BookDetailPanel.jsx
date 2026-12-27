import { Card, Image, Descriptions, Typography, Button, Space } from 'antd'
import { ShoppingCartOutlined, ThunderboltOutlined } from '@ant-design/icons'
import './BookDetailPanel.css'

function BookDetailPanel({ book, onAddToCart, onBuyNow, buying = false }) {
  return (
    <Card style={{ borderRadius: 12 }}>
      <div className="detail-layout">
        {book.cover ? (
          <Image
            width={200}
            height={270}
            src={book.cover}
            fallback="/images/book-placeholder.svg"
            alt={`${book.title}封面`}
            className="detail-cover"
          />
        ) : (
          <div className="detail-cover detail-cover-placeholder" role="img" aria-label={`${book.title}暂无封面`}>
            暂无封面
          </div>
        )}
        <div className="detail-info">
          <Typography.Title level={2} style={{ marginBottom: 16 }}>
            {book.title}
          </Typography.Title>

          <Descriptions column={1} size="small" style={{ marginBottom: 16 }}>
            <Descriptions.Item label="作者">{book.author}</Descriptions.Item>
            <Descriptions.Item label="ISBN">{book.isbn || '未填写'}</Descriptions.Item>
            <Descriptions.Item label="分类">{book.category}</Descriptions.Item>
            <Descriptions.Item label="出版社">{book.publisher}</Descriptions.Item>
            <Descriptions.Item label="状态">
              {book.stockText ?? book.stock}
            </Descriptions.Item>
          </Descriptions>

          <Typography.Text className="detail-price">
            ¥{book.price.toFixed(2)}
          </Typography.Text>

          <Typography.Paragraph
            type="secondary"
            style={{ lineHeight: 1.8, marginBottom: 28 }}
          >
            {book.description}
          </Typography.Paragraph>

          <Space size="middle">
            <Button
              type="primary"
              danger
              icon={<ShoppingCartOutlined />}
              size="large"
              onClick={onAddToCart}
            >
              加入购物车
            </Button>
            <Button
              icon={<ThunderboltOutlined />}
              size="large"
              loading={buying}
              onClick={onBuyNow}
            >
              立即购买
            </Button>
          </Space>
        </div>
      </div>
    </Card>
  )
}

export default BookDetailPanel

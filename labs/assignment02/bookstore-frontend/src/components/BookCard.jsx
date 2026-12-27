import { Link } from 'react-router-dom'
import { Card, Space, Typography } from 'antd'
import { formatCurrency } from '../utils/format.js'
import './BookCard.css'

function BookCard({ book, to, state, onClick }) {
  const card = (
    <Card
      hoverable
      onClick={onClick}
      cover={
        <img
          alt={`${book.title}封面`}
          src={book.cover}
          className="book-card-cover"
        />
      }
      styles={{ body: { padding: 12 } }}
    >
      <Card.Meta
        title={<span className="book-card-title">{book.title}</span>}
        description={
          <Space direction="vertical" size={2} className="book-card-meta">
            <Typography.Text type="secondary" className="book-card-line">
              作者：{book.author}
            </Typography.Text>
            <Typography.Text type="secondary" className="book-card-line">
              ISBN：{book.isbn || '未填写'}
            </Typography.Text>
            <Typography.Text type="secondary" className="book-card-line">
              库存：{book.stock}
            </Typography.Text>
            <span className="book-card-price">{formatCurrency(book.price)}</span>
          </Space>
        }
      />
    </Card>
  )

  if (to) {
    return (
      <Link to={to} state={state} className="book-card-link">
        {card}
      </Link>
    )
  }

  return card
}

export default BookCard

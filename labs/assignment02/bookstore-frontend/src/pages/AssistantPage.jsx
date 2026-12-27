import { useMemo, useState } from 'react'
import { Alert, Button, Card, Empty, Input, Space, Tag, Typography } from 'antd'
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  CodeOutlined,
  RobotOutlined,
  SendOutlined,
  UserOutlined,
} from '@ant-design/icons'
import { sendAssistantMessage } from '../services/assistantService.js'
import './AssistantPage.css'

const { Text, Title } = Typography
const { TextArea } = Input

const examples = [
  '帮我查一下 ISBN 为 9787536692930 的书还有多少本，顺便看看别家卖多少钱',
  'ISBN 12345 还有库存吗？',
  '查一下 ISBN 9780000000002 的竞争对手价格',
]

function AssistantPage() {
  const [messages, setMessages] = useState([])
  const [input, setInput] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  const history = useMemo(
    () => messages
      .filter((item) => item.role === 'user' || item.role === 'assistant')
      .map(({ role, content }) => ({ role, content })),
    [messages],
  )

  const handleSend = async (preset) => {
    const content = (preset ?? input).trim()
    if (!content || loading) return

    setError('')
    setInput('')
    setMessages((current) => [...current, { role: 'user', content }])
    setLoading(true)
    try {
      const response = await sendAssistantMessage(content, history)
      const answer = response.data
      setMessages((current) => [
        ...current,
        {
          role: 'assistant',
          content: answer.reply,
          model: answer.model,
          toolCalls: answer.toolCalls ?? [],
        },
      ])
    } catch (err) {
      setError(err.message || 'AI 助手暂时不可用')
    } finally {
      setLoading(false)
    }
  }

  const handleKeyDown = (event) => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault()
      handleSend()
    }
  }

  return (
    <div className="assistant-page">
      <div className="assistant-heading">
        <div>
          <Title level={2}><RobotOutlined /> 书城 AI 助手</Title>
        </div>
        <Tag color="blue">DeepSeek Flash · Function Calling</Tag>
      </div>

      <Card className="assistant-chat-card" bodyStyle={{ padding: 0 }}>
        <div className="assistant-messages" aria-live="polite">
          {messages.length === 0 ? (
            <div className="assistant-empty">
              <Empty description="暂无对话记录" />
              <Space wrap className="assistant-examples">
                {examples.map((example, index) => (
                  <Button key={example} onClick={() => handleSend(example)}>
                    {['库存与竞品价', '错误 ISBN', '模拟超时'][index]}
                  </Button>
                ))}
              </Space>
            </div>
          ) : messages.map((message, index) => (
            <MessageBubble key={`${message.role}-${index}`} message={message} />
          ))}
          {loading && (
            <div className="assistant-loading">
              <RobotOutlined /> 正在请求模型并执行函数…
            </div>
          )}
        </div>

        <div className="assistant-composer">
          {error && <Alert type="error" showIcon closable message={error} onClose={() => setError('')} />}
          <div className="assistant-input-row">
            <TextArea
              value={input}
              onChange={(event) => setInput(event.target.value)}
              onKeyDown={handleKeyDown}
              placeholder="例如：帮我查 ISBN 9787536692930 的库存和别家价格"
              autoSize={{ minRows: 2, maxRows: 5 }}
              maxLength={2000}
              disabled={loading}
            />
            <Button
              type="primary"
              icon={<SendOutlined />}
              loading={loading}
              disabled={!input.trim()}
              onClick={() => handleSend()}
            >
              发送
            </Button>
          </div>
        </div>
      </Card>
    </div>
  )
}

function MessageBubble({ message }) {
  const isUser = message.role === 'user'
  return (
    <div className={`assistant-message ${isUser ? 'is-user' : 'is-assistant'}`}>
      <div className="assistant-avatar">
        {isUser ? <UserOutlined /> : <RobotOutlined />}
      </div>
      <div className="assistant-message-content">
        {!isUser && message.toolCalls?.map((trace, index) => (
          <ToolTrace key={trace.callId || `${trace.functionName}-${index}`} trace={trace} index={index} />
        ))}
        <div className="assistant-bubble">{message.content}</div>
        {!isUser && message.model && <Text type="secondary" className="assistant-model">模型：{message.model}</Text>}
      </div>
    </div>
  )
}

function ToolTrace({ trace, index }) {
  const success = trace.status === 'success'
  return (
    <details className={`tool-trace ${success ? 'is-success' : 'is-error'}`} open>
      <summary>
        <CodeOutlined /> Function Call {index + 1}：<Text code>{trace.functionName}</Text>
        <Tag
          color={success ? 'success' : 'error'}
          icon={success ? <CheckCircleOutlined /> : <CloseCircleOutlined />}
        >
          {success ? '执行成功' : '执行异常'}
        </Tag>
      </summary>
      <div className="tool-trace-grid">
        <div>
          <Text strong>拦截参数</Text>
          <pre>{JSON.stringify(trace.arguments, null, 2)}</pre>
        </div>
        <div>
          <Text strong>本地函数结果（已回传模型）</Text>
          <pre>{JSON.stringify(trace.result, null, 2)}</pre>
        </div>
      </div>
    </details>
  )
}

export default AssistantPage

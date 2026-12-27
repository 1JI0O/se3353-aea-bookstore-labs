import { request } from './api.js'

export async function sendAssistantMessage(message, history) {
  return request('/api/v1/assistant/chat', {
    method: 'POST',
    body: JSON.stringify({ message, history }),
  })
}

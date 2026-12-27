import { API_BASE_URL, authHeaders, redirectToLoginIfUnauthorized } from './api.js'

const FINAL_STATUSES = new Set(['SUCCEEDED', 'FAILED'])

/**
 * Follows GET /api/orders/{queueId}/stream until the order succeeds or fails.
 * EventSource cannot send the JWT Authorization header, so the text/event-stream body is
 * read with fetch() and parsed here. If the connection drops before a final status, it
 * reconnects; the server always starts a stream with the current status, so nothing is lost.
 * onEvent receives { name, ticket } for every SSE event; resolves with the final ticket.
 */
export async function watchOrder(queueId, onEvent, { signal, maxAttempts = 5 } = {}) {
  let failures = 0
  for (;;) {
    const { finalTicket, received } = await readStreamOnce(queueId, onEvent, signal)
    if (finalTicket) {
      return finalTicket
    }
    // Only consecutive connections that delivered nothing count towards giving up.
    failures = received ? 1 : failures + 1
    if (failures > maxAttempts) {
      throw new Error('订单状态推送中断，请到“我的订单”查看结果')
    }
    await new Promise((resolve) => setTimeout(resolve, 1000 * failures))
  }
}

async function readStreamOnce(queueId, onEvent, signal) {
  const path = `/api/orders/${encodeURIComponent(queueId)}/stream`
  let response
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      headers: { Accept: 'text/event-stream', ...authHeaders() },
      credentials: 'omit',
      signal,
    })
  } catch (err) {
    if (signal?.aborted) throw err
    return { finalTicket: null, received: false }
  }
  if (response.status >= 500) {
    // Backend restarting or a proxy hiccup: worth another attempt.
    return { finalTicket: null, received: false }
  }
  if (!response.ok) {
    redirectToLoginIfUnauthorized(response, path)
    const body = await response.json().catch(() => ({}))
    throw new Error(body.message || `订阅订单状态失败：${response.status}`)
  }

  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  let eventName = 'message'
  let dataLines = []
  let finalTicket = null
  let received = false

  const dispatch = () => {
    if (dataLines.length > 0) {
      const ticket = JSON.parse(dataLines.join('\n'))
      received = true
      onEvent({ name: eventName, ticket })
      if (FINAL_STATUSES.has(ticket.status)) {
        finalTicket = ticket
      }
    }
    eventName = 'message'
    dataLines = []
  }

  for (;;) {
    let chunk
    try {
      chunk = await reader.read()
    } catch (err) {
      if (signal?.aborted) throw err
      break
    }
    if (chunk.done) break
    buffer += chunk.value
    // Split on \n only and strip a trailing \r, so a \r\n pair split across two chunks still works.
    const lines = buffer.split('\n')
    buffer = lines.pop()
    for (const rawLine of lines) {
      const line = rawLine.endsWith('\r') ? rawLine.slice(0, -1) : rawLine
      if (line === '') {
        dispatch()
      } else if (!line.startsWith(':')) {
        // "field:value", optional single space after the colon; ":..." lines are heartbeats.
        const colon = line.indexOf(':')
        const field = colon < 0 ? line : line.slice(0, colon)
        const value = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '')
        if (field === 'event') eventName = value
        if (field === 'data') dataLines.push(value)
      }
    }
  }
  return { finalTicket, received }
}

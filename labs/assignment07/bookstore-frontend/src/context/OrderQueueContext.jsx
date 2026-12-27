import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react'
import { notification } from 'antd'
import { submitOrder } from '../services/orderService.js'
import { watchOrder } from '../services/orderStream.js'

const OrderQueueContext = createContext(null)

/**
 * Tracks queued orders for the whole logged-in layout, so the user can keep browsing
 * while orders are processed; each ticket keeps a timeline of the HTTP 202 and SSE events.
 */
export function OrderQueueProvider({ children }) {
  const [tickets, setTickets] = useState([])
  const [settledCount, setSettledCount] = useState(0)
  const controllers = useRef(new Map())

  useEffect(() => {
    const active = controllers.current
    return () => active.forEach((controller) => controller.abort())
  }, [])

  const update = useCallback((queueId, change) => {
    setTickets((list) => list.map((item) => (item.queueId === queueId ? change(item) : item)))
  }, [])

  /** Resolves right after the 202 response; `settled` resolves once the final SSE event arrives. */
  const submit = useCallback(
    async (payload, label) => {
      const startedAt = performance.now()
      const { httpStatus, elapsedMs, ticket } = await submitOrder(payload)
      const queueId = ticket.queueId
      setTickets((list) => [
        {
          queueId,
          label,
          status: ticket.status,
          message: ticket.message,
          orderNo: null,
          log: [{ at: elapsedMs, text: `POST /api/orders → ${httpStatus} Accepted`, detail: '已获得排队 ID' }],
        },
        ...list,
      ])

      const controller = new AbortController()
      controllers.current.set(queueId, controller)
      const settled = watchOrder(
        queueId,
        ({ name, ticket: pushed }) =>
          update(queueId, (item) => ({
            ...item,
            status: pushed.status,
            message: pushed.message,
            orderNo: pushed.orderNo ?? item.orderNo,
            log: [...item.log, { at: performance.now() - startedAt, text: `SSE event: ${name}`, detail: pushed.message }],
          })),
        { signal: controller.signal },
      )
        .then((finalTicket) => {
          setSettledCount((count) => count + 1)
          const notify = finalTicket.status === 'SUCCEEDED' ? notification.success : notification.error
          notify({
            message: finalTicket.status === 'SUCCEEDED' ? '订单处理成功' : '订单处理失败',
            description: `${label}：${finalTicket.message}`,
            placement: 'top',
            duration: 3,
          })
          return finalTicket
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            update(queueId, (item) => ({ ...item, status: 'LOST', message: err.message }))
          }
          return null
        })
        .finally(() => controllers.current.delete(queueId))
      return { ticket, settled }
    },
    [update],
  )

  const dismiss = useCallback((queueId) => {
    controllers.current.get(queueId)?.abort()
    setTickets((list) => list.filter((item) => item.queueId !== queueId))
  }, [])

  return (
    <OrderQueueContext.Provider value={{ tickets, submit, dismiss, settledCount }}>
      {children}
    </OrderQueueContext.Provider>
  )
}

export function useOrderQueue() {
  return useContext(OrderQueueContext)
}

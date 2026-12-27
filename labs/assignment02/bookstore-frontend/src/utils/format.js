export function formatCurrency(value) {
  return `¥${Number(value ?? 0).toFixed(2)}`
}

export function formatDateTime(value) {
  if (!value) {
    return ''
  }
  return new Date(value).toLocaleString('zh-CN')
}

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080'

export async function request(path, options = {}) {
  const response = await fetch(`${API_BASE_URL}${path}`, {
    headers: {
      'Content-Type': 'application/json',
      ...(options.headers ?? {}),
    },
    ...options,
  })

  if (!response.ok) {
    const text = await response.text()
    try {
      const data = JSON.parse(text)
      throw new Error(data.message || `请求失败：${response.status}`)
    } catch (err) {
      if (err instanceof SyntaxError) {
        throw new Error(text || `请求失败：${response.status}`)
      }
      throw err
    }
  }

  if (response.status === 204) {
    return null
  }

  return response.json()
}

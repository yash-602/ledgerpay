export class ApiError extends Error {
  constructor(status, problem) {
    super(problem?.detail || problem?.title || `HTTP ${status}`)
    this.status = status
    this.problem = problem
  }
}

async function request(method, path, { body, idempotencyKey, text } = {}) {
  const headers = {}
  if (body !== undefined) headers['Content-Type'] = text ? 'text/plain' : 'application/json'
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey

  const res = await fetch(path, {
    method,
    headers,
    body: body === undefined ? undefined : text ? body : JSON.stringify(body),
  })
  const contentType = res.headers.get('content-type') || ''
  const data = contentType.includes('json') ? await res.json() : await res.text()
  if (!res.ok) {
    throw new ApiError(res.status, typeof data === 'object' ? data : { detail: data })
  }
  return { data, status: res.status, replayed: res.headers.get('Idempotent-Replayed') === 'true' }
}

export const api = {
  get: (path) => request('GET', path).then((r) => r.data),
  post: (path, body, options) => request('POST', path, { body, ...options }),
}

/**
 * Sends a request with "X-Trace: true", so the backend returns what it did step by
 * step: {result, trace}. Never throws for HTTP errors, because a rejected request's
 * trace (rollback, decline, conflict) is exactly what we want to show.
 */
export async function traced(method, path, { body, idempotencyKey } = {}) {
  const headers = { 'X-Trace': 'true' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey

  const started = performance.now()
  const res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  const elapsedMs = Math.round(performance.now() - started)
  const json = await res.json().catch(() => null)
  return {
    ok: res.ok,
    status: res.status,
    replayed: res.headers.get('Idempotent-Replayed') === 'true',
    result: json?.result ?? json,
    trace: json?.trace ?? [],
    elapsedMs,
  }
}

/** A fresh idempotency key. A client keeps the same key when it retries the same request. */
export const newKey = () => crypto.randomUUID()

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

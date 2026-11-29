import { useCallback, useEffect, useMemo, useState } from 'react'
import { api } from './api.js'

const STORAGE_KEY = 'ledgerpay.sandbox.v2'

const SYSTEM_LABELS = {
  EXTERNAL_BANK: 'EXTERNAL_BANK',
  PAYMENT_HOLDS: 'PAYMENT_HOLDS',
  FEES_REVENUE: 'FEES_REVENUE',
}

/**
 * Each visitor gets a private set of accounts (You, a friend, a merchant), created
 * once and remembered in localStorage, so nobody sees anyone else's activity.
 */
export function useSandbox() {
  const [sandbox, setSandbox] = useState(null)
  const [balances, setBalances] = useState({})
  const [error, setError] = useState(null)

  const create = useCallback(async () => {
    const res = await api.post('/api/sandbox')
    localStorage.setItem(STORAGE_KEY, JSON.stringify(res.data))
    setSandbox(res.data)
  }, [])

  useEffect(() => {
    let cancelled = false
    ;(async () => {
      try {
        const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
        if (saved) {
          try {
            await api.get(`/api/accounts/${saved.accounts.customer.account.id}`)
            if (!cancelled) setSandbox(saved)
            return
          } catch {
            // the database was reset since the last visit: make a new sandbox
          }
        }
        if (!cancelled) await create()
      } catch (e) {
        if (!cancelled) setError(e)
      }
    })()
    return () => {
      cancelled = true
    }
  }, [create])

  const refresh = useCallback(async () => {
    if (!sandbox) return
    const entries = await Promise.all(
      Object.values(sandbox.accounts).map(async ({ account }) => {
        const a = await api.get(`/api/accounts/${account.id}`)
        return [a.id, a.balance]
      }),
    )
    setBalances(Object.fromEntries(entries))
  }, [sandbox])

  useEffect(() => {
    refresh()
  }, [refresh])

  const names = useMemo(() => {
    if (!sandbox) return {}
    const map = {}
    Object.values(sandbox.accounts).forEach(({ account }) => (map[account.id] = account.name))
    Object.entries(sandbox.systemAccounts).forEach(([code, id]) => (map[id] = SYSTEM_LABELS[code] ?? code))
    return map
  }, [sandbox])

  const reset = useCallback(async () => {
    localStorage.removeItem(STORAGE_KEY)
    setSandbox(null)
    setBalances({})
    try {
      await create()
    } catch (e) {
      setError(e)
    }
  }, [create])

  return { sandbox, balances, names, refresh, reset, error }
}

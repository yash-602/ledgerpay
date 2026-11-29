const SYMBOLS = { INR: '₹', USD: '$' }

/** Minor units (integer) to display string: 150050 -> "₹1,500.50". */
export function formatMoney(minor, currency = 'INR') {
  if (minor === null || minor === undefined) return '-'
  const sign = minor < 0 ? '-' : ''
  const abs = Math.abs(minor)
  const major = Math.floor(abs / 100).toLocaleString(currency === 'INR' ? 'en-IN' : 'en-US')
  const fraction = String(abs % 100).padStart(2, '0')
  return `${sign}${SYMBOLS[currency] ?? currency + ' '}${major}.${fraction}`
}

/**
 * User input to minor units without ever using floating point:
 * "1,500.5" -> 150050. Returns null if the input is not a valid amount.
 * (parseFloat("0.29") * 100 would give 28.999999999999996.)
 */
export function parseMoney(input) {
  const s = String(input ?? '').trim().replace(/,/g, '')
  if (!/^\d+(\.\d{1,2})?$/.test(s)) return null
  const [whole, fraction = ''] = s.split('.')
  const minor = Number(whole) * 100 + Number(fraction.padEnd(2, '0'))
  return minor > 0 ? minor : null
}

export const shortId = (id) => (id ? String(id).slice(0, 8) : '-')

export const formatTime = (iso) =>
  iso ? new Date(iso).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'medium' }) : '-'

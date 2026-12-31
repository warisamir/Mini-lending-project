const RUPEES = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })
const PAISE = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2 })
const DAY = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'Asia/Kolkata' })
const MOMENT = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit', timeZone: 'Asia/Kolkata',
})

/** Shows paise only when there are any. */
export function rupees(amount: string | number): string {
  const value = Number(amount)
  return Number.isInteger(value) ? RUPEES.format(value) : PAISE.format(value)
}

/** "5 lakh": how the amount is said. Empty below one lakh. */
export function spoken(amount: string | number): string {
  const value = Number(amount)
  if (!Number.isFinite(value) || value < 100_000) return ''
  const [size, word] = value >= 10_000_000 ? [10_000_000, 'crore'] : [100_000, 'lakh']
  return `${Number((value / size).toFixed(2))} ${word}`
}

export const day = (iso: string) => DAY.format(new Date(iso))
export const moment = (iso: string) => MOMENT.format(new Date(iso))

const KEEP_UPPER: Record<string, string> = { gst: 'GST', llp: 'LLP', ai: 'AI' }

/** SOLE_PROPRIETORSHIP becomes "Sole proprietorship". */
export function words(name: string): string {
  const text = name.toLowerCase().split('_').map((word) => KEEP_UPPER[word] ?? word).join(' ')
  return text.charAt(0).toUpperCase() + text.slice(1)
}

export function plural(count: number, one: string, many = `${one}s`): string {
  return `${count} ${count === 1 ? one : many}`
}

import type { Locale } from './i18n/locales'
import type { PriceView, SteamApp } from './types'

export type Currency = 'USD' | 'KRW'

// 한국어 화면은 원화, 그 밖은 달러로 보여 준다, 백엔드는 두 통화 가격을 함께 싣는다
export function currencyFor(locale: Locale): Currency {
  return locale === 'ko' ? 'KRW' : 'USD'
}

// 금액은 통화의 1/100 단위로 온다(달러는 센트, 원은 ₩1 이 100), 정수 달러는 소수점을 뺀다
export function formatMoney(cents: number, currency: Currency): string {
  const amount = cents / 100
  if (currency === 'KRW') {
    return '₩' + Math.round(amount).toLocaleString('ko-KR')
  }
  const whole = Number.isInteger(amount)
  return '$' + amount.toLocaleString('en-US', {
    minimumFractionDigits: whole ? 0 : 2,
    maximumFractionDigits: 2,
  })
}

// 화면 통화의 가격을 고른다, 그 통화 가격을 모르면 null 이라 카드가 가격을 숨긴다
export function pickPrice(game: SteamApp, currency: Currency): PriceView | null {
  const view = currency === 'KRW' ? game.krw : game.usd
  return view && typeof view.finalCents === 'number' ? view : null
}

// 할인 종료 시각을 보는 사람의 시간대로 월/일만 보여 준다, 읽을 수 없으면 null
export function formatSaleEnd(iso: unknown): { month: number; day: number } | null {
  if (typeof iso !== 'string') return null
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return null
  return { month: d.getMonth() + 1, day: d.getDate() }
}

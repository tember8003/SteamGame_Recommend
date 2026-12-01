import { describe, expect, it } from 'vitest'
import { currencyFor, formatMoney, formatSaleEnd, pickPrice } from '../price'
import type { SteamApp } from '../types'

const GAME: SteamApp = {
  appid: 1145360,
  name: 'Hades',
  headerImage: '',
  usd: { finalCents: 624, originalCents: 2499, discountPct: 75 },
  krw: { finalCents: 675000, originalCents: 2700000, discountPct: 75 },
}

describe('price', () => {
  it('한국어는 원화, 영어는 달러를 고른다', () => {
    expect(currencyFor('ko')).toBe('KRW')
    expect(currencyFor('en')).toBe('USD')
  })

  it('달러는 정수면 소수점을 빼고 아니면 두 자리로 보여 준다', () => {
    expect(formatMoney(2000, 'USD')).toBe('$20')
    expect(formatMoney(624, 'USD')).toBe('$6.24')
    expect(formatMoney(1990, 'USD')).toBe('$19.90')
  })

  it('원화는 1/100 단위를 원으로 바꿔 천 단위 쉼표를 붙인다', () => {
    expect(formatMoney(675000, 'KRW')).toBe('₩6,750')
    expect(formatMoney(2700000, 'KRW')).toBe('₩27,000')
  })

  it('화면 통화 가격을 고르고, 그 통화 가격이 없으면 null', () => {
    expect(pickPrice(GAME, 'KRW')?.finalCents).toBe(675000)
    expect(pickPrice(GAME, 'USD')?.finalCents).toBe(624)
    expect(pickPrice({ ...GAME, krw: null }, 'KRW')).toBeNull()
    expect(pickPrice({ appid: 1, name: 'x', headerImage: '' }, 'USD')).toBeNull()
  })

  it('할인 종료 시각을 월/일로 바꾸고 이상한 값은 null', () => {
    expect(formatSaleEnd('2027-01-04T12:00:00Z')).toEqual({ month: 1, day: 4 })
    expect(formatSaleEnd('nope')).toBeNull()
    expect(formatSaleEnd(undefined)).toBeNull()
  })
})

import { describe, expect, it } from 'vitest'
import { describeReason, describeCaveat } from '../explanations'
import { makeT } from '../i18n/useT'
import { en } from '../i18n/messages/en'
import { ko } from '../i18n/messages/ko'

const t = makeT(en)

describe('describeReason', () => {
  it('IS_FREE 를 문구로 옮긴다', () => {
    expect(describeReason({ code: 'IS_FREE', params: {} }, t)).toBe('Free to play')
  })

  it('BECAUSE_YOU_LIKED 는 gameName 을 넣어 문구로 옮긴다', () => {
    expect(describeReason({ code: 'BECAUSE_YOU_LIKED', params: { gameName: 'Hollow Knight' } }, t))
      .toBe('Because you liked Hollow Knight')
  })

  it('BECAUSE_YOU_LIKED 는 gameName 이 없거나 공백이면 null 을 반환한다', () => {
    expect(describeReason({ code: 'BECAUSE_YOU_LIKED', params: {} }, t)).toBeNull()
    expect(describeReason({ code: 'BECAUSE_YOU_LIKED', params: { gameName: '  ' } }, t)).toBeNull()
  })

  it('WITHIN_BUDGET 는 통화가 없으면 달러로 녹인다', () => {
    expect(describeReason({ code: 'WITHIN_BUDGET', params: { priceCents: 1500, budgetCents: 2000 } }, t))
      .toBe('Within your $20 budget')
  })

  it('WITHIN_BUDGET 는 원화 예산이면 원으로 보여 준다', () => {
    expect(describeReason({ code: 'WITHIN_BUDGET', params: { priceCents: 1600000, budgetCents: 2000000, currency: 'KRW' } }, makeT(ko)))
      .toBe('예산 ₩20,000 안')
  })

  it('ON_SALE 는 할인율을, HIDDEN_GEM 은 숨은 명작 문구를 낸다', () => {
    expect(describeReason({ code: 'ON_SALE', params: { discountPct: 75 } }, t)).toBe('75% off right now')
    expect(describeReason({ code: 'ON_SALE', params: {} }, t)).toBeNull()
    expect(describeReason({ code: 'HIDDEN_GEM', params: {} }, makeT(ko))).toBe('숨은 명작: 리뷰는 적지만 평가가 높음')
  })

  it('WELL_REVIEWED 는 pct 와 count 가 모두 있으면 둘 다 보여준다', () => {
    expect(describeReason({ code: 'WELL_REVIEWED', params: { positivePct: 92, reviewCount: 12000 } }, t))
      .toBe('92% positive from 12000 reviews')
  })

  it('WELL_REVIEWED 는 값이 하나도 없으면 짧은 문구로 낮춘다', () => {
    expect(describeReason({ code: 'WELL_REVIEWED', params: {} }, t)).toBe('Well reviewed')
  })

  it('MOOD_MATCH 를 문구로 옮긴다', () => {
    expect(describeReason({ code: 'MOOD_MATCH', params: { rank: 0 } }, t)).toBe('Matches your mood')
  })

  it('TAG_MATCH 는 일치한 태그 목록을 문구로 옮기고, 비면 null 을 반환한다', () => {
    expect(describeReason({ code: 'TAG_MATCH', params: { tags: ['2.5D', 'Puzzle'] } }, t))
      .toBe('Matches requested tags: 2.5D, Puzzle')
    expect(describeReason({ code: 'TAG_MATCH', params: { tags: ['2.5D'] } }, makeT(ko)))
      .toBe('요청한 태그 일치: 2.5D')
    expect(describeReason({ code: 'TAG_MATCH', params: { tags: [] } }, t)).toBeNull()
  })

  it('미지 코드는 null 을 반환한다', () => {
    expect(describeReason({ code: 'NOPE', params: {} }, t)).toBeNull()
  })
})

describe('describeCaveat', () => {
  it('SALE_PRICE_BUDGET 는 종료 날짜를 넣고, 날짜가 없으면 짧은 문구로 낮춘다', () => {
    expect(describeCaveat({ code: 'SALE_PRICE_BUDGET', params: { endsAt: '2027-01-04T12:00:00Z' } }, t))
      .toBe('Fits your budget only at the sale price, which ends 1/4')
    expect(describeCaveat({ code: 'SALE_PRICE_BUDGET', params: {} }, t))
      .toBe('Fits your budget only at the sale price')
  })

  it('없앤 PRICE_NO_DISCOUNT 는 미지 코드처럼 null 을 반환한다', () => {
    expect(describeCaveat({ code: 'PRICE_NO_DISCOUNT', params: {} }, t)).toBeNull()
  })

  it('MOOD_UNAVAILABLE 를 문구로 옮긴다', () => {
    expect(describeCaveat({ code: 'MOOD_UNAVAILABLE', params: {} }, t))
      .toBe('Could not match your mood, showing top-quality picks instead')
  })

  it('TAGS_RELAXED 를 한영 문구로 옮긴다', () => {
    expect(describeCaveat({ code: 'TAGS_RELAXED', params: {} }, t))
      .toBe('Tag filter relaxed to fill results')
    expect(describeCaveat({ code: 'TAGS_RELAXED', params: {} }, makeT(ko)))
      .toBe('결과를 채우려 태그 조건을 완화함')
  })

  it('세션 길이 조건을 없애며 뺀 주의점 코드는 미지 코드처럼 null 을 반환한다', () => {
    expect(describeCaveat({ code: 'LONGER_THAN_REQUESTED', params: { typicalHours: 42.6 } }, t)).toBeNull()
    expect(describeCaveat({ code: 'SHORTER_THAN_REQUESTED', params: { typicalHours: 3 } }, t)).toBeNull()
  })

  it('미지 코드는 null 을 반환한다', () => {
    expect(describeCaveat({ code: 'NOPE', params: {} }, t)).toBeNull()
  })
})

describe('한국어 스모크', () => {
  const tk = makeT(ko)
  it('IS_FREE 를 한국어로 옮긴다', () => {
    expect(describeReason({ code: 'IS_FREE', params: {} }, tk)).toBe(ko.explain.reason.isFree)
  })

  it('BECAUSE_YOU_LIKED 를 한국어로 옮긴다', () => {
    expect(describeReason({ code: 'BECAUSE_YOU_LIKED', params: { gameName: 'Hades' } }, tk))
      .toBe('‘Hades’ 같은 게임을 좋아해서')
  })
})

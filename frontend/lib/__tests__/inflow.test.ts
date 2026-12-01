import { describe, expect, it } from 'vitest'
import { computeInflow } from '../inflow'

const url = (s: string) => new URL(s)

describe('computeInflow', () => {
  it('?ref= 꼬리표가 referrer 보다 먼저고 소문자로 맞춘다', () => {
    expect(computeInflow(url('https://playalike.online/ko/steam/match?ref=Reddit&utm_campaign=r_steam_1202'), 'https://www.google.com/'))
      .toEqual({ source: 'reddit', campaign: 'r_steam_1202', landing: '/steam/match' })
  })

  it('utm_source 도 꼬리표로 받는다', () => {
    expect(computeInflow(url('https://playalike.online/en?utm_source=ruliweb'), '').source).toBe('ruliweb')
  })

  it('꼬리표가 없으면 referrer 도메인을 이름으로 묶는다', () => {
    expect(computeInflow(url('https://playalike.online/en'), 'https://old.reddit.com/r/steam/comments/abc').source).toBe('reddit')
    expect(computeInflow(url('https://playalike.online/en'), 'https://www.google.co.kr/').source).toBe('google')
    expect(computeInflow(url('https://playalike.online/en'), 'https://t.co/xyz').source).toBe('twitter')
    expect(computeInflow(url('https://playalike.online/en'), 'https://gall.dcinside.com/board').source).toBe('dcinside')
  })

  it('모르는 도메인은 www 를 떼고 그대로, 같은 사이트나 빈 referrer 는 direct', () => {
    expect(computeInflow(url('https://playalike.online/en'), 'https://www.example.org/post').source).toBe('example.org')
    expect(computeInflow(url('https://playalike.online/en/steam'), 'https://playalike.online/en').source).toBe('direct')
    expect(computeInflow(url('https://playalike.online/en'), '').source).toBe('direct')
  })

  it('꼬리표에 허용하지 않는 글자가 있으면 무시하고 referrer 로 간다', () => {
    expect(computeInflow(url('https://playalike.online/en?ref=<script>'), '').source).toBe('direct')
  })

  it('첫 페이지는 언어 접두어를 떼고, 규칙에 안 맞으면 / 로 둔다', () => {
    expect(computeInflow(url('https://playalike.online/ko'), '').landing).toBe('/')
    expect(computeInflow(url('https://playalike.online/en/taste/GMHS'), '').landing).toBe('/taste/GMHS')
    expect(computeInflow(url('https://playalike.online/en/' + 'a'.repeat(80)), '').landing).toBe('/')
    expect(computeInflow(url('https://playalike.online/en'), '').campaign).toBeUndefined()
  })
})

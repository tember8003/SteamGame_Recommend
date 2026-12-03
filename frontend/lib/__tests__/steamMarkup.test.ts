import { describe, expect, it } from 'vitest'
import { stripSteamMarkup } from '../steamMarkup'

// Steam 리뷰 본문은 Steam 서식(BBCode)을 그대로 담고 있다, 화면에는 글자만 보여 준다
describe('stripSteamMarkup', () => {
  it('서식 태그를 지우고 안의 글자는 남긴다', () => {
    expect(stripSteamMarkup("Yes, [b]it's good![/b]")).toBe("Yes, it's good!")
    expect(stripSteamMarkup('[i]a[/i] [u]b[/u] [strike]c[/strike] [h1]d[/h1] [h2]e[/h2] [h3]f[/h3]')).toBe('a b c d e f')
    expect(stripSteamMarkup('[spoiler]ending[/spoiler] [noparse]x[/noparse] [code]y[/code]')).toBe('ending x y')
  })

  it('대소문자를 가리지 않는다', () => {
    expect(stripSteamMarkup('[B]loud[/B] [Url=https://a.example]link[/URL]')).toBe('loud link')
  })

  it('링크는 보이는 글자만 남기고, 글자가 없으면 주소를 남긴다', () => {
    expect(stripSteamMarkup('see [url=https://store.steampowered.com]the store[/url]')).toBe('see the store')
    expect(stripSteamMarkup('[url]https://example.com[/url]')).toBe('https://example.com')
  })

  it('인용은 작성자 표기를 지우고 인용한 글자만 남긴다', () => {
    expect(stripSteamMarkup('[quote=Someone]great game[/quote] agreed')).toBe('great game agreed')
  })

  it('목록 항목은 줄을 바꿔 하이픈으로 시작한다', () => {
    expect(stripSteamMarkup('Pros:[list][*]music[*]story[/list]')).toBe('Pros:\n- music\n- story')
    expect(stripSteamMarkup('[olist][*]one[*]two[/olist]')).toBe('- one\n- two')
  })

  it('이미지는 주소까지 통째로 지우고, 가로줄은 줄바꿈으로 바꾼다', () => {
    expect(stripSteamMarkup('before[img]https://a.example/x.png[/img]after')).toBe('beforeafter')
    expect(stripSteamMarkup('top[hr][/hr]bottom')).toBe('top\nbottom')
  })

  it('표 태그를 지운다', () => {
    expect(stripSteamMarkup('[table][tr][th]Score[/th][td]9[/td][/tr][/table]')).toBe('Score9')
  })

  // 리뷰 글에 원래 들어 있는 대괄호(점수, 머리말)는 서식이 아니므로 건드리지 않는다
  it('서식이 아닌 대괄호는 그대로 둔다', () => {
    expect(stripSteamMarkup('[10/10] would play again')).toBe('[10/10] would play again')
    expect(stripSteamMarkup('[spoiler-free] [Early Access Review] [b ] [bold]')).toBe('[spoiler-free] [Early Access Review] [b ] [bold]')
  })

  it('빈 줄이 셋 넘게 이어지면 한 줄만 비우고 앞뒤 공백을 정리한다', () => {
    expect(stripSteamMarkup('  [h1]Title[/h1]\n\n\n\n[hr][/hr]\nbody  ')).toBe('Title\n\nbody')
  })

  it('서식만 있던 글은 빈 문자열이 된다', () => {
    expect(stripSteamMarkup('[b][/b][img]https://a.example/x.png[/img]')).toBe('')
  })
})

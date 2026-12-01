import { describe, expect, it } from 'vitest'
import { buildCsp, securityHeaders } from '../securityHeaders'

describe('securityHeaders', () => {
  it('API 출처만 connect-src 에 더하고 경로는 떼어 낸다', () => {
    const csp = buildCsp('https://api.playalike.online/some/path', false)
    expect(csp).toContain("connect-src 'self' https://api.playalike.online;")
  })

  it('API 주소가 없거나 읽을 수 없으면 자기 출처만 허용한다', () => {
    expect(buildCsp(undefined, false)).toContain("connect-src 'self';")
    expect(buildCsp('not a url', false)).toContain("connect-src 'self';")
  })

  it('다른 사이트의 iframe 삽입과 외부 스크립트를 막고 스팀 이미지는 허용한다', () => {
    const csp = buildCsp('https://api.playalike.online', false)
    expect(csp).toContain("frame-ancestors 'none'")
    expect(csp).toContain("script-src 'self' 'unsafe-inline';")
    expect(csp).toContain('https://*.steamstatic.com')
    expect(csp).toContain('upgrade-insecure-requests')
  })

  it('개발에서만 eval 을 허용하고 https 강제를 뺀다', () => {
    const dev = buildCsp('http://localhost:8888', true)
    expect(dev).toContain("'unsafe-eval'")
    expect(dev).not.toContain('upgrade-insecure-requests')
    expect(dev).toContain('connect-src \'self\' http://localhost:8888')
  })

  it('CSP 와 함께 nosniff, 프레임 금지, 리퍼러, 권한 정책 헤더를 낸다', () => {
    const keys = securityHeaders('https://api.playalike.online', false).map((h) => h.key)
    expect(keys).toEqual([
      'Content-Security-Policy',
      'X-Content-Type-Options',
      'X-Frame-Options',
      'Referrer-Policy',
      'Permissions-Policy',
    ])
  })
})

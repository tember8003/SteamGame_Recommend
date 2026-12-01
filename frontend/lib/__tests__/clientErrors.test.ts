import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { installClientErrorReporting, reportClientError, resetClientErrorsForTest } from '../clientErrors'

function sentBodies(fetcher: ReturnType<typeof vi.fn>) {
  return fetcher.mock.calls.map((c) => JSON.parse(c[1].body))
}

describe('clientErrors', () => {
  let fetcher: ReturnType<typeof vi.fn>

  beforeEach(() => {
    resetClientErrorsForTest()
    fetcher = vi.fn().mockResolvedValue({ ok: true, status: 202 })
    vi.stubGlobal('fetch', fetcher)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('같은 오류는 한 번만, 페이지 한 번에 최대 5건만 보낸다', () => {
    reportClientError('JS', 'TypeError: a')
    reportClientError('JS', 'TypeError: a')
    for (let i = 0; i < 10; i++) reportClientError('JS', `TypeError: ${i}`)
    expect(fetcher).toHaveBeenCalledTimes(5)
    expect(sentBodies(fetcher)[0]).toMatchObject({ kind: 'JS', message: 'TypeError: a' })
    expect(fetcher.mock.calls[0][0]).toContain('/api/client-errors')
  })

  it('빈 문구와 내용이 가려진 다른 출처 오류는 보내지 않는다', () => {
    reportClientError('JS', '   ')
    reportClientError('JS', 'Script error.')
    expect(fetcher).not.toHaveBeenCalled()
  })

  it('스크립트 오류, 처리 안 된 Promise 거부, CSP 위반을 받아 보낸다', () => {
    const uninstall = installClientErrorReporting()
    window.dispatchEvent(new ErrorEvent('error', { message: 'ReferenceError: x is not defined' }))
    const rejection = new Event('unhandledrejection') as Event & { reason?: unknown }
    rejection.reason = new Error('boom')
    window.dispatchEvent(rejection)
    const csp = new Event('securitypolicyviolation') as Event & { effectiveDirective?: string; blockedURI?: string }
    csp.effectiveDirective = 'img-src'
    csp.blockedURI = 'https://cdn.example/a.png?token=secret'
    document.dispatchEvent(csp)
    uninstall()

    expect(sentBodies(fetcher)).toEqual([
      expect.objectContaining({ kind: 'JS', message: 'ReferenceError: x is not defined' }),
      expect.objectContaining({ kind: 'JS', message: 'Unhandled rejection: Error: boom' }),
      expect.objectContaining({ kind: 'CSP', message: 'img-src https://cdn.example' }),
    ])
  })

  it('리스너를 뗀 뒤에는 보내지 않는다', () => {
    installClientErrorReporting()()
    window.dispatchEvent(new ErrorEvent('error', { message: 'late' }))
    expect(fetcher).not.toHaveBeenCalled()
  })
})

import { fireAndForget } from './api'

// 브라우저에서 난 스크립트 오류와 CSP 위반을 운영 대시보드로 보낸다
// 같은 오류를 반복해 보내지 않고, 페이지를 한 번 열 때 최대 5건만 보낸다, 서버에도 요청 제한이 있다

export type ClientErrorKind = 'JS' | 'CSP'

const MAX_PER_LOAD = 5
const MESSAGE_MAX = 500
const sent = new Set<string>()

// 다른 출처 스크립트의 오류는 브라우저가 내용을 가려 "Script error." 만 준다, 고칠 단서가 없어 보내지 않음
const OPAQUE = /^script error\.?$/i

export function reportClientError(kind: ClientErrorKind, message: string): void {
  const text = message.trim().slice(0, MESSAGE_MAX)
  if (!text || OPAQUE.test(text)) return
  const key = `${kind}:${text}`
  if (sent.has(key) || sent.size >= MAX_PER_LOAD) return
  sent.add(key)
  let page = '/'
  try { page = window.location.pathname } catch {}
  fireAndForget('/api/client-errors', { kind, page, message: text })
}

function reasonText(reason: unknown): string {
  if (reason instanceof Error) return `${reason.name}: ${reason.message}`
  if (typeof reason === 'string') return reason
  return 'unknown reason'
}

// 막힌 주소는 출처만 남긴다, 쿼리에 토큰 같은 값이 들어 있을 수 있음
function originOf(uri: string): string {
  try {
    return new URL(uri).origin
  } catch {
    return uri
  }
}

// 리스너를 달고 떼는 함수를 돌려준다, 레이아웃의 effect 에서 부른다
export function installClientErrorReporting(): () => void {
  const onError = (e: ErrorEvent) => reportClientError('JS', e.message || reasonText(e.error))
  const onRejection = (e: PromiseRejectionEvent) => reportClientError('JS', `Unhandled rejection: ${reasonText(e.reason)}`)
  const onCsp = (e: SecurityPolicyViolationEvent) =>
    reportClientError('CSP', `${e.effectiveDirective} ${originOf(e.blockedURI)}`)

  window.addEventListener('error', onError)
  window.addEventListener('unhandledrejection', onRejection)
  document.addEventListener('securitypolicyviolation', onCsp)
  return () => {
    window.removeEventListener('error', onError)
    window.removeEventListener('unhandledrejection', onRejection)
    document.removeEventListener('securitypolicyviolation', onCsp)
  }
}

// 테스트에서 페이지를 새로 연 것처럼 보낸 기록을 비운다
export function resetClientErrorsForTest(): void {
  sent.clear()
}

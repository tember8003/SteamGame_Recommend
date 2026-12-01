// 모든 응답에 붙이는 보안 헤더, next.config.ts 의 headers() 가 쓴다
// 논스 방식은 모든 페이지를 동적 렌더로 바꿔 정적 생성을 잃으므로 Next 문서의 '논스 없는 CSP' 를 따른다
// 그래서 인라인 스크립트는 허용하지만, 외부 스크립트 로드와 외부로의 fetch, 다른 사이트의 iframe 삽입은 막는다
// /metrics 화면이 운영자 토큰을 브라우저 저장소에 두므로, XSS 가 생겨도 토큰을 다른 도메인으로 보내지 못하게 connect-src 를 좁힌다

// 게임 헤더 이미지와 스팀 아바타는 steamstatic 하위 도메인에서 온다, 예전 아바타는 akamaihd 에 남아 있음
const STEAM_IMAGE_ORIGINS = ['https://*.steamstatic.com', 'https://steamcdn-a.akamaihd.net']

// 주소에서 출처(scheme://host:port)만 뽑는다, 비었거나 읽을 수 없으면 null
function originOf(url: string | undefined): string | null {
  if (!url) return null
  try {
    return new URL(url).origin
  } catch {
    return null
  }
}

export function buildCsp(apiBase: string | undefined, isDev: boolean): string {
  const api = originOf(apiBase)
  const connect = ["'self'", ...(api ? [api] : [])]
  const directives = [
    "default-src 'self'",
    // React 개발 서버는 eval 을 써서 개발에서만 허용함
    `script-src 'self' 'unsafe-inline'${isDev ? " 'unsafe-eval'" : ''}`,
    "style-src 'self' 'unsafe-inline'",
    `img-src 'self' blob: data: ${STEAM_IMAGE_ORIGINS.join(' ')}`,
    "font-src 'self'",
    `connect-src ${connect.join(' ')}`,
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
    ...(isDev ? [] : ['upgrade-insecure-requests']),
  ]
  return directives.join('; ')
}

export function securityHeaders(apiBase: string | undefined, isDev: boolean): { key: string; value: string }[] {
  return [
    { key: 'Content-Security-Policy', value: buildCsp(apiBase, isDev) },
    { key: 'X-Content-Type-Options', value: 'nosniff' },
    // CSP 를 모르는 오래된 브라우저를 위한 frame-ancestors 대응
    { key: 'X-Frame-Options', value: 'DENY' },
    { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
    { key: 'Permissions-Policy', value: 'camera=(), microphone=(), geolocation=(), payment=()' },
  ]
}

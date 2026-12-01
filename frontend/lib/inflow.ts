// 첫 방문의 유입원을 정한다, 백엔드 EventRequest 의 글자 규칙과 똑같이 맞춰 400 이 나지 않게 한다
// referrer 는 도메인만 쓰고 원문과 쿼리는 보내지 않는다

export interface Inflow {
  source: string
  campaign?: string
  landing: string
}

const SOURCE_RE = /^[a-z0-9._-]{1,32}$/
const CAMPAIGN_RE = /^[A-Za-z0-9._-]{1,64}$/
const LANDING_RE = /^\/[A-Za-z0-9/._-]{0,63}$/
const LOCALE_PREFIX = /^\/(en|ko)(?=\/|$)/

// 자주 오는 곳은 이름으로 묶는다, 레딧 앱과 단축 주소, 국내 커뮤니티를 포함
const REFERRER_GROUPS: [RegExp, string][] = [
  [/(^|\.)reddit\.com$/, 'reddit'],
  [/(^|\.)redd\.it$/, 'reddit'],
  [/(^|\.)google\.[a-z.]+$/, 'google'],
  [/(^|\.)bing\.com$/, 'bing'],
  [/(^|\.)naver\.com$/, 'naver'],
  [/(^|\.)daum\.net$/, 'daum'],
  [/(^|\.)(twitter\.com|x\.com|t\.co)$/, 'twitter'],
  [/(^|\.)facebook\.com$/, 'facebook'],
  [/(^|\.)youtube\.com$/, 'youtube'],
  [/(^|\.)dcinside\.com$/, 'dcinside'],
  [/(^|\.)ruliweb\.com$/, 'ruliweb'],
  [/(^|\.)discord(app)?\.com$/, 'discord'],
  [/(^|\.)(steamcommunity\.com|steampowered\.com)$/, 'steam'],
]

function hostOf(url: string): string | null {
  try {
    return new URL(url).hostname.toLowerCase()
  } catch {
    return null
  }
}

function fromReferrer(referrer: string, ownHost: string): string {
  const host = hostOf(referrer)
  // 같은 사이트 안 이동은 유입이 아니다, 세션 기록이 지워졌을 때 생길 수 있음
  if (!host || host === ownHost) return 'direct'
  for (const [re, name] of REFERRER_GROUPS) {
    if (re.test(host)) return name
  }
  const bare = host.replace(/^www\./, '').slice(0, 32)
  return SOURCE_RE.test(bare) ? bare : 'other'
}

// ?ref= 나 utm_source 가 있으면 그 값을, 없으면 referrer 도메인을, 그것도 없으면 direct
export function computeInflow(url: URL, referrer: string): Inflow {
  const tag = (url.searchParams.get('ref') ?? url.searchParams.get('utm_source') ?? '').trim().toLowerCase()
  const source = SOURCE_RE.test(tag) ? tag : fromReferrer(referrer, url.hostname.toLowerCase())

  const rawCampaign = (url.searchParams.get('utm_campaign') ?? '').trim()
  const campaign = CAMPAIGN_RE.test(rawCampaign) ? rawCampaign : undefined

  const path = url.pathname.replace(LOCALE_PREFIX, '') || '/'
  const landing = LANDING_RE.test(path) ? path : '/'

  return campaign ? { source, campaign, landing } : { source, landing }
}

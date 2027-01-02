// 대시보드 영역 목록, id 는 주소의 해시(/metrics#collection)로 쓰여 새로고침과 뒤로 가기에도 같은 영역이 열린다
// AI 사용량, 남용 보안, 수집, 서버 영역은 기간과 무관한 지금 상태라 기간 버튼을 숨긴다
export type ChapterId =
  'overview' | 'inflow' | 'visits' | 'results' | 'recommend' | 'explorer' | 'ai' | 'abuse' | 'collection' | 'server';

export interface Chapter { id: ChapterId; label: string; usesRange: boolean }

export const CHAPTERS: Chapter[] = [
  { id: 'overview', label: '개요', usesRange: true },
  // 레딧 글 같은 홍보가 효과가 있었는지 먼저 보려고 방문보다 앞에 둔다
  { id: 'inflow', label: '유입', usesRange: true },
  { id: 'visits', label: '방문', usesRange: true },
  { id: 'results', label: '결과', usesRange: true },
  { id: 'recommend', label: '추천, 공유', usesRange: true },
  { id: 'explorer', label: '게임과 추천 엔진', usesRange: true },
  // AI 사용량은 오늘과 7일을 고정해서 보여 주는 운영 상태라 기간 버튼을 숨긴다
  { id: 'ai', label: 'AI 사용량', usesRange: false },
  { id: 'abuse', label: '남용, 보안', usesRange: false },
  { id: 'collection', label: '수집', usesRange: false },
  { id: 'server', label: '서버, 오류', usesRange: false },
];

// 비었거나 모르는 해시는 개요로 연다, 예전 주소나 잘못 적은 주소로 와도 빈 화면이 되지 않게 함
export const chapterFromHash = (hash: string): Chapter =>
  CHAPTERS.find(c => `#${c.id}` === hash) ?? CHAPTERS[0];

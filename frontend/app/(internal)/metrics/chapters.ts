// 대시보드 영역 목록, id 는 주소의 해시(/metrics#collection)로 쓰여 새로고침과 뒤로 가기에도 같은 영역이 열린다
// 수집과 서버 영역은 기간과 무관한 지금 상태라 기간 버튼을 숨긴다
export type ChapterId = 'overview' | 'visits' | 'results' | 'recommend' | 'collection' | 'server';

export interface Chapter { id: ChapterId; label: string; usesRange: boolean }

export const CHAPTERS: Chapter[] = [
  { id: 'overview', label: '개요', usesRange: true },
  { id: 'visits', label: '방문', usesRange: true },
  { id: 'results', label: '결과', usesRange: true },
  { id: 'recommend', label: '추천, 공유', usesRange: true },
  { id: 'collection', label: '수집', usesRange: false },
  { id: 'server', label: '서버, 오류', usesRange: false },
];

// 비었거나 모르는 해시는 개요로 연다, 예전 주소나 잘못 적은 주소로 와도 빈 화면이 되지 않게 함
export const chapterFromHash = (hash: string): Chapter =>
  CHAPTERS.find(c => `#${c.id}` === hash) ?? CHAPTERS[0];

import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { RANDOM_TAGS } from '../randomTags';

// 백엔드가 운영 DB 에서 뽑아 둔 태그 이름표, 이름이 하나라도 다르면 모든 태그를 가진 게임을 찾는 쿼리가 늘 비어 결과 없음이 된다
const prodTagNames = new Set(
  readFileSync('../backend/src/test/resources/taste/prod-tag-names.txt', 'utf8')
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter(Boolean),
);

// AI 가 고르는 백엔드 목록, 화면과 같은 태그를 쓰게 한다
function backendCatalogTags(): string[] {
  const src = readFileSync(
    '../backend/src/main/java/SteamGame/recommend/infra/api/SteamTagCatalog.java',
    'utf8',
  );
  const body = src.match(/TAGS = List\.of\(([\s\S]*?)\);/);
  if (!body) throw new Error('SteamTagCatalog.TAGS 를 찾지 못함');
  return [...body[1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
}

describe('RANDOM_TAGS', () => {
  it('모든 이름이 운영 태그 이름과 같다', () => {
    expect(RANDOM_TAGS.filter((t) => !prodTagNames.has(t))).toEqual([]);
  });

  it('백엔드 AI 태그 목록과 같은 태그를 쓴다', () => {
    expect([...RANDOM_TAGS].sort()).toEqual(backendCatalogTags().sort());
  });

  it('그래픽과 시점 태그를 고를 수 있다', () => {
    expect(RANDOM_TAGS).toEqual(expect.arrayContaining(['2.5D', 'Isometric', 'Top-Down', 'Hand-drawn']));
  });
});

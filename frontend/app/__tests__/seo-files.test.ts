import { describe, expect, it, vi } from "vitest";
import robots from "../robots";
import sitemap from "../sitemap";
import { tasteTypes } from "@/lib/taste/catalog";
import { metadata as internalMetadata } from "../(internal)/layout";

vi.mock("../fonts", () => ({ gmarketSans: { variable: "" } }));

const SITE = "https://playalike.online";

describe("robots", () => {
  it("모든 수집 프로그램에 전체를 열고 sitemap 주소를 알린다", () => {
    const r = robots();
    expect(r.rules).toEqual([{ userAgent: "*", allow: "/" }]);
    expect(r.sitemap).toBe(`${SITE}/sitemap.xml`);
  });
});

describe("sitemap", () => {
  const entries = sitemap();

  it("기존 화면과 도감 및 16가지 유형을 두 언어로 제공한다", () => {
    expect(entries).toHaveLength(56);
    expect(new Set(entries.map((e) => e.url)).size).toBe(56);
  });

  it("리뷰 맞히기 주소는 넣지 않는다", () => {
    for (const e of entries) {
      expect(e.url).not.toContain("/steam/review-guess");
    }
  });

  it("모든 주소에 언어 접두어가 있고 /metrics 는 없다", () => {
    for (const e of entries) {
      expect(e.url).toMatch(new RegExp(`^${SITE}/(en|ko)(/|$)`));
      expect(e.url).not.toContain("/metrics");
    }
  });

  it("홈과 화면의 언어별 짝을 alternates 로 넣는다", () => {
    const koInput = entries.find((e) => e.url === `${SITE}/ko/steam/input`);
    expect(koInput?.alternates?.languages).toEqual({ ko: `${SITE}/ko/steam/input`, en: `${SITE}/en/steam/input` });
    const enHome = entries.find((e) => e.url === `${SITE}/en`);
    expect(enHome?.alternates?.languages).toEqual({ ko: `${SITE}/ko`, en: `${SITE}/en` });
  });

  it("모든 유형의 한영 주소를 묶고 진행 및 공유 주소는 제외한다", () => {
    for (const path of ["/taste", ...tasteTypes.map(type => `/taste/${type.code}`)]) {
      const languages = { ko: `${SITE}/ko${path}`, en: `${SITE}/en${path}` };
      for (const url of Object.values(languages)) {
        expect(entries.find(entry => entry.url === url)?.alternates?.languages).toEqual(languages);
      }
    }
    expect(entries.some(entry => /\/taste\/test|\/library\/share\//.test(entry.url))).toBe(false);
  });

  it("수정 시각을 넣지 않는다", () => {
    expect(entries.every((e) => e.lastModified === undefined)).toBe(true);
  });
});

describe("/metrics 레이아웃", () => {
  it("검색엔진이 색인하지 않게 한다", () => {
    expect(internalMetadata.robots).toEqual({ index: false, follow: false });
  });
});

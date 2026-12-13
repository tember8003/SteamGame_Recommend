import type { MetadataRoute } from "next";
import { tasteTypes } from "@/lib/taste/catalog";
import { LOCALES } from "@/lib/i18n/locales";
import { HIDDEN_ROUTES, INDEX_ROUTES, SITE_URL, type RouteKey } from "@/lib/seo/routes";

// 색인 대상 화면을 언어별로 하나씩 싣고, 같은 화면의 다른 언어 주소를 alternates 로 묶는다
// 실제 수정 시각을 알 수 없어서 lastModified 는 넣지 않는다, 빌드 시각을 넣으면 거짓 신호가 된다
export default function sitemap(): MetadataRoute.Sitemap {
  const paths = [
    ...Object.entries(INDEX_ROUTES).filter(([route]) => !HIDDEN_ROUTES.has(route as RouteKey)).map(([, path]) => path),
    "/taste",
    ...tasteTypes.map(type => `/taste/${type.code}`),
  ];
  return paths.flatMap(path => {
    const languages = Object.fromEntries(LOCALES.map((l) => [l, `${SITE_URL}/${l}${path}`]));
    return LOCALES.map((locale) => ({
      url: `${SITE_URL}/${locale}${path}`,
      alternates: { languages },
    }));
  });
}

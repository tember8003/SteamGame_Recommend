import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import TasteAtlasLoader from '@/components/taste/TasteAtlasLoader';
import { isLocale } from '@/lib/i18n/locales';
import { SITE_URL } from '@/lib/seo/routes';

type Props = { params: Promise<{ locale: string }> };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { locale } = await params;
  const ko = locale === 'ko';
  const title = ko ? '16가지 게이머 유형 도감 | Playalike' : '16 Gamer Types and Play Styles | Playalike';
  const description = ko ? '탐험과 성장, 서사와 시스템, 여유와 도전, 솔로와 파티 성향으로 나뉜 16가지 게이머 유형을 둘러보세요. 도트 캐릭터와 함께 나와 닮은 플레이 스타일을 찾아봅니다.' : 'Explore 16 gamer types through pixel-art characters. Discover how exploration, progression, story, systems, challenge and social play shape each play style.';
  const url = `${SITE_URL}/${locale}/taste`;
  const image = `${SITE_URL}/images/taste/GMHS.png`;
  return {
    title, description,
    alternates: { canonical: `${SITE_URL}/${locale}/taste`, languages: { ko: `${SITE_URL}/ko/taste`, en: `${SITE_URL}/en/taste` } },
    openGraph: { title, description, url, type: 'website', images: [{ url: image, width: 1254, height: 1254, alt: title }] },
    twitter: { card: 'summary', title, description, images: [image] },
  };
}

export default async function TastePage({ params }: Props) {
  const { locale } = await params;
  if (!isLocale(locale)) notFound();
  return <TasteAtlasLoader key={locale} locale={locale} />;
}

import SimilarView from './SimilarView';
import { firstQueryValue } from '@/lib/searchParams';
export default async function SimilarPage({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const { q } = await searchParams;
  return <SimilarView key={firstQueryValue(q)} initialQuery={firstQueryValue(q)} />;
}

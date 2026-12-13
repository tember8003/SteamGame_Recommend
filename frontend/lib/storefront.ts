import type { SteamApp } from './types';

// 첫 진열은 고정된 게임 소개이며 시시각각 바뀌는 가격과 호환 정보는 만들지 않는다
export const storefrontGames: SteamApp[] = [
  [1145360, 'Hades'], [367520, 'Hollow Knight'], [413150, 'Stardew Valley'],
  [1868140, 'DAVE THE DIVER'], [588650, 'Dead Cells'], [972660, 'Spiritfarer: Farewell Edition'],
].map(([id, name]) => ({
  appid: Number(id), name: String(name),
  headerImage: `https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/${id}/header.jpg`,
  steamStore: `https://store.steampowered.com/app/${id}/`,
}));

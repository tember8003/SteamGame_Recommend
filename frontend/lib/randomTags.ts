// 랜덤 추천 화면에서 고를 수 있는 태그, 백엔드 SteamTagCatalog.TAGS 와 같은 태그이고 이름은 운영 DB 와 같아야 한다
// 이름이 하나라도 다르면 고른 태그를 모두 가진 게임을 찾는 쿼리가 늘 비어 결과 없음이 된다(lib/__tests__/randomTags.test.ts 가 지킨다)
export const RANDOM_TAGS: readonly string[] = [
  "2D", "2.5D", "3D", "RPG", "Action", "Adventure", "Casual", "Indie", "Strategy", "Simulation",
  "Multiplayer", "Singleplayer", "Co-op", "Early Access", "Open World", "Story Rich",
  "Puzzle", "Platformer", "Shooter", "FPS", "Third Person", "VR", "Fantasy", "Sci-fi", "Horror", "Survival",
  "Anime", "Visual Novel", "Pixel Graphics", "Hand-drawn", "Isometric", "Top-Down", "Turn-Based", "Card Game",
  "Sandbox", "Building", "Crafting", "Mystery", "Comedy", "Dark", "Gore", "Violent", "Cute",
  "Psychological Horror", "Detective", "Zombies", "Online Co-Op", "Hack and Slash", "Fighting", "Beat 'em up",
  "Bullet Hell", "Side Scroller", "Roguelike", "Roguelite", "Action RPG", "Action-Adventure",
  "Massively Multiplayer", "JRPG", "Dungeon Crawler", "Match 3", "Sports", "Racing", "First-Person",
  "Third-Person Shooter", "Rhythm", "Music", "Management", "Clicker", "Tactical", "Stealth", "Exploration",
];

import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const source = process.argv[2];
const output = fileURLToPath(new URL('../public/images/library/', import.meta.url));
const transparent = { r: 0, g: 0, b: 0, alpha: 0 };
const backgrounds = {
  traveler: 'base-traveler.png.png', rpg: 'base-rpg.png', strategy: 'base-strategy.png',
  action: 'base-action.png', survival: 'base-survival.png', farming: 'base-farming.png',
  horror: 'base-horror.png', racing: 'base-racing.png', puzzle: 'base-puzzle.jpg', story: 'base-story.png',
};
const objects = {
  'collection-chest': ['레트로 게임 수집 상자-1.png', 384, 24],
  'icon-warehouse': ['열린 픽셀 게임 카트리지 상자-2.png', 128, 8],
  'icon-gallery': ['황금 트로피가 담긴 호박색 액자-3.png', 128, 8],
  'icon-attributes': ['코랄 책갈피 픽셀 노트-4.png', 128, 8],
  'icon-map': ['레트로 픽셀 모험 지도-5.png', 128, 8],
};

async function writeAsset(pipeline, folder, filename) {
  const target = path.join(output, folder, filename);
  await pipeline.webp({ lossless: true, effort: 6 }).toFile(target);
  const meta = await sharp(target).metadata();
  return { file: `${folder}/${filename}`, width: meta.width, height: meta.height, bytes: (await fs.stat(target)).size };
}

async function prepareObject(filename, size, padding) {
  const { data, info } = await sharp(path.join(source, filename)).ensureAlpha().raw().toBuffer({ resolveWithObject: true });
  let left = info.width, top = info.height, right = -1, bottom = -1;
  // 배경 제거 뒤 남은 희미한 점이 자르기 범위를 전체 캔버스로 넓히지 않게 한다.
  for (let offset = 3, pixel = 0; offset < data.length; offset += 4, pixel++) {
    if (data[offset] < 16) data[offset] = 0;
    if (data[offset] < 64) continue;
    const x = pixel % info.width, y = Math.floor(pixel / info.width);
    left = Math.min(left, x); top = Math.min(top, y);
    right = Math.max(right, x); bottom = Math.max(bottom, y);
  }
  if (right < left) throw new Error(`Empty artwork: ${filename}`);
  left = Math.max(0, left - 8); top = Math.max(0, top - 8);
  right = Math.min(info.width - 1, right + 8); bottom = Math.min(info.height - 1, bottom + 8);
  return sharp(data, { raw: info })
    .extract({ left, top, width: right - left + 1, height: bottom - top + 1 })
    .resize(size - padding * 2, size - padding * 2, { fit: 'contain', kernel: 'nearest', background: transparent })
    .extend({ top: padding, bottom: padding, left: padding, right: padding, background: transparent });
}

async function main() {
  if (!source) throw new Error('Usage: node scripts/prepare-library-art.mjs <source-directory>');
  await fs.mkdir(path.join(output, 'places'), { recursive: true });
  await fs.mkdir(path.join(output, 'items'), { recursive: true });
  const results = [];
  for (const [name, filename] of Object.entries(backgrounds)) {
    const input = path.join(source, filename);
    for (const [suffix, width, height] of [['', 1280, 720], ['-mobile', 640, 360]]) {
      results.push(await writeAsset(sharp(input).removeAlpha().resize(width, height, { kernel: 'nearest', fastShrinkOnLoad: false }), 'places', `${name}${suffix}.webp`));
    }
  }
  for (const [name, [filename, size, padding]] of Object.entries(objects)) {
    results.push(await writeAsset(await prepareObject(filename, size, padding), 'items', `${name}.webp`));
  }
  console.log(JSON.stringify({ totalBytes: results.reduce((sum, asset) => sum + asset.bytes, 0), assets: results }, null, 2));
}

main().catch(error => { console.error(error.message); process.exitCode = 1; });

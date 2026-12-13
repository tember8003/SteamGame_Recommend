import { describe, expect, it } from 'vitest';
import { baseTheme } from '../library/base';
import type { GenreProfile } from '../library/api';

const profile = (overrides: Partial<GenreProfile> = {}): GenreProfile => ({ primaryGenre: 'RPG_ADVENTURE', secondaryGenre: null, state: 'READY', coverageRatio: 0.8, distribution: [{ code: 'RPG_ADVENTURE', ratio: 1 }], ...overrides });
describe('library base presentation', () => {
  it.each([
    ['RPG_ADVENTURE', 'rpg'], ['STRATEGY_MANAGEMENT', 'strategy'], ['ACTION_SHOOTER', 'action'],
    ['SURVIVAL_CRAFTING', 'survival'], ['LIFE_FARMING', 'farming'], ['HORROR_MYSTERY', 'horror'],
    ['RACING_SPORTS', 'racing'], ['PUZZLE', 'puzzle'], ['VISUAL_NOVEL', 'story'],
  ])('uses the dedicated desktop and mobile artwork for %s', (primaryGenre, id) => {
    const theme = baseTheme(profile({ primaryGenre }));
    expect(theme.id).toBe(id);
    expect(theme.image).toBe(`/images/library/places/${id}.webp`);
    expect(theme.mobileImage).toBe(`/images/library/places/${id}-mobile.webp`);
    expect(theme.insufficient).toBe(false);
  });
  it('distinguishes old shared snapshots from insufficient analysis', () => {
    expect(baseTheme(null).insufficient).toBe(false);
    expect(baseTheme(null).image).toBe('/images/library/places/traveler.webp');
    expect(baseTheme(profile({ state: 'INSUFFICIENT', primaryGenre: null })).insufficient).toBe(true);
  });
  it('honors server state rather than recomputing rounded thresholds and handles mixed without a secondary', () => {
    expect(baseTheme(profile({ state: 'INSUFFICIENT', coverageRatio: 0.3 })).id).toBe('default');
    const theme = baseTheme(profile({ state: 'MIXED', secondaryGenre: null }));
    expect(theme.id).toBe('rpg'); expect(theme.mixed).toBe(true); expect(theme.secondary).toBeNull();
    expect(baseTheme(profile({ primaryGenre: 'FUTURE_GENRE' })).id).toBe('default');
    expect(baseTheme(profile({ primaryGenre: 'FUTURE_GENRE' })).image).toBe('/images/library/places/traveler.webp');
    expect(baseTheme(profile({ state: 'INSUFFICIENT', primaryGenre: 'PUZZLE' })).mobileImage).toBe('/images/library/places/traveler-mobile.webp');
  });
});

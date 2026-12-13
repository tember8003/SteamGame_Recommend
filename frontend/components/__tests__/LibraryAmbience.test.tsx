import { afterEach, describe, expect, it } from 'vitest';
import { cleanup, fireEvent, render } from '@testing-library/react';
import '@testing-library/jest-dom/vitest';
import LibraryBase from '../library/LibraryBase';
import fixture from './fixtures/library-contract.json';
import type { LibrarySnapshot } from '@/lib/library/api';

const originalHidden = Object.getOwnPropertyDescriptor(document, 'hidden');
afterEach(() => {
  cleanup();
  if (originalHidden) Object.defineProperty(document, 'hidden', originalHidden);
  else Reflect.deleteProperty(document, 'hidden');
});

describe('library background ambience', () => {
  it('pauses decorative light when the tab is hidden and resumes without changing the library', () => {
    let hidden = false;
    Object.defineProperty(document, 'hidden', { configurable: true, get: () => hidden });
    const { container } = render(<LibraryBase data={fixture.shared as LibrarySnapshot} locale="ko" />);
    const scene = container.querySelector('[data-library-ambience]');
    expect(scene).toBeInTheDocument();
    expect(scene).toHaveAttribute('aria-hidden', 'true');
    expect(scene).toHaveAttribute('data-motion', 'running');
    expect(scene).toHaveAttribute('viewBox', '0 0 1280 720');
    expect(scene).toHaveAttribute('preserveAspectRatio', 'xMidYMid slice');
    const selected = container.querySelector('[role="tab"][aria-selected="true"]');
    hidden = true;
    fireEvent(document, new Event('visibilitychange'));
    expect(scene).toHaveAttribute('data-motion', 'paused');
    hidden = false;
    fireEvent(document, new Event('visibilitychange'));
    expect(scene).toHaveAttribute('data-motion', 'running');
    expect(selected).toHaveAttribute('aria-selected', 'true');
  });
});

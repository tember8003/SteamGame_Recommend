import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import type { Core } from "cytoscape";

let core: Core;
vi.mock("cytoscape", async (load) => {
  const { default: cytoscape } = await load<{ default: typeof import("cytoscape") }>();
  return { default: (options: import('cytoscape').CytoscapeOptions) => (core = cytoscape({ ...options, container: undefined, headless: true, styleEnabled: true })) };
});
vi.mock("@/lib/api", () => ({
  graphSearch: vi.fn(async () => [{ appid: 620, name: "Portal 2", image: "" }]),
  graphNeighbors: vi.fn(async () => ({ neighbors: [] })),
}));
import SimilarityGraph from "../SimilarityGraph";
import { graphNeighbors } from '@/lib/api';

afterEach(() => { cleanup(); vi.clearAllMocks(); vi.unstubAllGlobals(); vi.mocked(graphNeighbors).mockReset().mockResolvedValue({ appid: 0, neighbors: [] }); });

describe("graph controls", () => {
  it('서로 다른 바깥 가지를 더 펼쳐도 기존 게임 이미지와 겹치지 않는다', async () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true })));
    vi.mocked(graphNeighbors).mockImplementation(async appid => ({ appid, neighbors: (appid === 1145360 ? [1,2,3,4,5,6,7,8] : [appid * 10 + 1, appid * 10 + 2, appid * 10 + 3]).map(id => ({ appid: id, name: `Game ${id}`, image: '', genres: '', similarity: .8 })) }));
    render(<SimilarityGraph />);
    fireEvent.click(screen.getByRole('button', { name: 'Hades' }));
    await waitFor(() => expect(core.nodes()).toHaveLength(33));
    for (const id of ['11', '83']) {
      fireEvent.change(screen.getByRole('combobox', { name: 'Games on this graph' }), { target: { value: id } });
      fireEvent.click(screen.getByRole('button', { name: 'Explore selected game' }));
      await waitFor(() => expect(core.getElementById(String(Number(id) * 10 + 1))).toHaveLength(1));
    }
    const cards = core.nodes().toArray();
    for (let i = 0; i < cards.length; i++) for (let j = i + 1; j < cards.length; j++) {
      const a = cards[i], b = cards[j];
      expect(Math.abs(a.position('x') - b.position('x')) >= (a.width() + b.width()) / 2 || Math.abs(a.position('y') - b.position('y')) >= (a.height() + b.height()) / 2).toBe(true);
    }
  });
  it('넓어진 이미지 노드가 같은 가지 안에서 서로 겹치지 않는다', async () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true })));
    vi.mocked(graphNeighbors).mockResolvedValueOnce({ appid: 1145360, neighbors: [{ appid: 620, name: 'Portal 2', image: '', genres: '', similarity: .9 }] })
      .mockResolvedValueOnce({ appid: 620, neighbors: [1, 2, 3].map(appid => ({ appid, name: `Game ${appid}`, image: '', genres: '', similarity: .8 })) });
    render(<SimilarityGraph />);
    fireEvent.click(screen.getByRole('button', { name: 'Hades' }));
    await waitFor(() => expect(core.nodes('.outer')).toHaveLength(3));
    const children = core.nodes('.outer').toArray();
    for (let i = 0; i < children.length; i++) for (let j = i + 1; j < children.length; j++) {
      const a = children[i], b = children[j];
      expect(Math.abs(a.position('x') - b.position('x')) >= (a.width() + b.width()) / 2 || Math.abs(a.position('y') - b.position('y')) >= (a.height() + b.height()) / 2).toBe(true);
    }
  });
  it('검색 전 실제 게임을 시작점으로 고를 수 있고 선택하면 기존 이웃 API를 호출한다', async () => {
    render(<SimilarityGraph />);
    expect(screen.getByRole('heading', { name: 'Start with a game you love' })).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Hades' }));
    await waitFor(() => expect(graphNeighbors).toHaveBeenCalledWith(1145360, 8));
    expect(screen.queryByRole('button', { name: 'Hollow Knight' })).not.toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Games on this graph' })).toHaveTextContent('Hades');
  });
  it("supports labelled search, button zoom and expanded view without a wheel", async () => {
    render(<SimilarityGraph />);
    fireEvent.change(screen.getByRole("textbox", { name: "Search and select a game" }), { target: { value: "Portal" } });
    fireEvent.click(await screen.findByRole("button", { name: "Portal 2" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Zoom in" })).toBeEnabled());
    const before = core.zoom();
    fireEvent.click(screen.getByRole("button", { name: "Zoom in" }));
    expect(core.zoom()).toBeGreaterThan(before);
    fireEvent.click(screen.getByRole("button", { name: "Expand view" }));
    expect(screen.getByRole("button", { name: "Close expanded view" })).toHaveAttribute("aria-pressed", "true");
    fireEvent.keyDown(screen.getByRole("region", { name: "Similarity Graph" }), { key: "Escape" });
    expect(screen.getByRole("button", { name: "Expand view" })).toHaveAttribute("aria-pressed", "false");
  });
  it("offers a keyboard alternative to canvas-only nodes", async () => {
    render(<SimilarityGraph />);
    fireEvent.change(screen.getByRole("textbox", { name: "Search and select a game" }), { target: { value: "Portal" } });
    fireEvent.click(await screen.findByRole("button", { name: "Portal 2" }));
    expect(screen.getByRole("combobox", { name: "Games on this graph" })).toHaveTextContent("Portal 2");
    expect(screen.getByRole("button", { name: "Explore selected game" })).toBeEnabled();
  });
});

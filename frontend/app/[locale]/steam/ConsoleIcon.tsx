const sprites = {
  similar: ["#d79376", "M2 6h12v3H5v9H2z M7 11h15v12H7z", "M9 13h11v5H9z M11 20h6v1h-6z"],
  input: ["#e4bc75", "M2 4h20v14H11v2H8v2H5v-4H2z", "M5 8h14v2H5z M5 12h9v2H5z"],
  match: ["#a4c5a9", "M2 5h20v2H2z M2 11h20v2H2z M2 17h20v2H2z", "M5 3h4v6H5z M15 9h4v6h-4z M8 15h4v6H8z"],
  random: ["#cc9299", "M4 3h16v2h2v14h-2v2H4v-2H2V5h2z", "M6 6h3v3H6z M15 6h3v3h-3z M11 11h3v3h-3z M6 16h3v3H6z M15 16h3v3h-3z"],
  graph: ["#b4a4c6", "M4 16h2v-3h2v-3h2V6h2v4h2v2h3v2h3v2h-4v-2h-3v-2h-3v2H8v3H6v2H4z", "M8 2h7v6H8z M1 16h6v6H1z M17 14h6v6h-6z"],
  library: ["#d3ad78", "M2 5h5v13H2z M9 3h5v15H9z M15 6h4v3h1v4h1v5h-5v-5h-1z M1 19h22v3H1z", "M3 7h3v2H3z M10 6h3v2h-3z M16 8h2v2h-2z"],
  profile: ["#a3bfc4", "M5 2h14v2h2v18H3V4h2z", "M6 5h12v8H6z M8 16h8v4H8z"],
  recent: ["#adc4a3", "M7 2h10v2h3v3h2v10h-2v3h-3v2H7v-2H4v-3H2V7h2V4h3z", "M11 5h2v7h5v2h-7z"],
  choice: ["#e0ad69", "M6 3h12v2h5v7h-2v2h-5v2h-3v4h5v2H6v-2h5v-4H8v-2H3v-2H1V5h5z", "M3 7h3v5H4v-2H3z M18 7h3v3h-1v2h-2z M9 5h2v5H9z"],
  reviewGuess: ["#d1a6b5", "M3 3h18v15h-7l-5 5v-5H3z", "M9 6h7v2h1v3h-2v1h-2v2h-2v-4h3V8H9z M11 15h2v2h-2z"],
} as const;

export type ConsoleIconName = keyof typeof sprites;

export default function ConsoleIcon({ name }: { name: ConsoleIconName }) {
  const [color, silhouette, detail] = sprites[name];
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" shapeRendering="crispEdges">
      <path d={silhouette} fill="#101819" transform="translate(0 1)" />
      <path d={silhouette} fill={color} />
      <path d={detail} fill={name === "graph" ? color : "#414342"} />
    </svg>
  );
}

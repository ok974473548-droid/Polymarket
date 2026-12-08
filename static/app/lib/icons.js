// Line icons of the Android app (24 × 24, round ends) — the same paths as android/…/Ic.kt.
const P = {
  eyeOff: ["M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M10.5 5.2a11.8 11.8 0 0 1 1.5-.1c6 0 10 7 10 7a17.8 17.8 0 0 1-3.2 3.8M6.3 6.3C3.6 8.1 2 12 2 12s4 7 10 7c1.9 0 3.5-.6 4.9-1.4", 1.8],
  eye: ["M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z", 1.8],
  share: ["M18 3a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM6 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM18 15a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM8.6 13.5l6.8 4M15.4 6.5l-6.8 4", 1.8],
  wave: ["M2 12h4l3-8 6 16 3-8h4", 1.8],
  bell: ["M5 17c2-2 2-4 2-8a5 5 0 0 1 10 0c0 4 0 6 2 8zM10 20a2 2 0 0 0 4 0", 2],
  sliders: ["M3 6h7M14 6h7M3 12h11M18 12h3M3 18h3M10 18h11M10 4v4M14 10v4M6 16v4", 2],
  home: ["M3 10l9-7 9 7v10H15v-7H9v7H3z", 2],
  chart: ["M3 3v18h18M6 15l5-5 4 3 6-8", 2],
  alert: ["M12 3 2 21h20L12 3zM12 10v4M12 17h.01", 2],
  menu: ["M3 6h18M3 12h18M3 18h18", 2],
  search: ["M10 3a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM15 15l6 6", 2],
  wallet: ["M3 7h15a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7zM3 7l12-3v3M16 13.5h2", 2],
  pilot: ["M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 12l4-4M12 6.5v1M6.5 12h1M16.5 12h1", 2],
  grid: ["M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z", 2],
  people: ["M9 11a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM2 21v-1a6 6 0 0 1 12 0v1M16 3.5a4 4 0 0 1 0 7.5M22 21v-1a6 6 0 0 0-4-5.6", 2],
  more: ["M5 12h.01M12 12h.01M19 12h.01", 3.2],
  next: ["M9 18l6-6-6-6", 2],
  back: ["M15 18l-6-6l6-6", 2],
  bank: ["M3 10 12 4l9 6M5 10v8M9 10v8M15 10v8M19 10v8M3 20h18", 1.8],
  plus: ["M12 5v14M5 12h14", 1.8],
  bolt: ["M13 3 5 14h6l-1 7 8-11h-6z", 1.8],
  clock: ["M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 7v5l3 2", 1.8],
  trend: ["m3 17 6-6 4 4 8-8M15 7h6v6", 1.8],
  arrow: ["M5 12h14m-6-6 6 6-6 6", 1.8],
  swap: ["M7 4 3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7", 1.8],
  trophy: ["M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0zM17 6h3a3 3 0 0 1-3 4M7 6H4a3 3 0 0 0 3 4", 1.8],
  pause: ["M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zm8 0h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z", 1.8],
  trash: ["M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7", 1.8],
  star: ["m12 2.5 3 6 6.6 1-4.8 4.7 1.1 6.6-5.9-3.1-5.9 3.1 1.1-6.6L2.4 9.5l6.6-1z", 2],
  shield: ["M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z", 1.8],
  play: ["M7 5v14l12-7z", 1.8],
  check: ["m5 12 5 5 9-10", 1.8],
  helm: ["M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5M12 3v6.5M4.5 15.5l5.3-2.2M19.5 15.5l-5.3-2.2", 1.8],
  // для веба (нет в Ic.kt): крестик, минус, обновить, вниз, ссылка, загрузка, телефон, «поделиться» iOS
  close: ["M6 6l12 12M18 6 6 18", 2],
  warning: ["M12 3 2 21h20L12 3zM12 10v4M12 17h.01", 2],
  minus: ["M5 12h14", 2],
  refresh: ["M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7", 2],
  down: ["m6 9 6 6 6-6", 2],
  up: ["m6 15 6-6 6 6", 2],
  link: ["M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1", 1.8],
  download: ["M12 3v12M7 10l5 5 5-5M4 20h16", 2],
  phone: ["M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM11 18h2", 1.8],
  iosShare: ["M12 3v12M8 7l4-4 4 4M6 11H5a1 1 0 0 0-1 1v8a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-8a1 1 0 0 0-1-1h-1", 1.8],
  addBox: ["M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 8v8M8 12h8", 1.8],
  logout: ["M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3M10 16l-4-4 4-4M6 12h11", 1.8],
  user: ["M12 3a4 4 0 1 0 0 8a4 4 0 1 0 0-8zM4 21c1.5-4 4.5-6 8-6s6.5 2 8 6", 1.8],
  key: ["M15 3a6 6 0 1 0 0 12a6 6 0 1 0 0-12zM10.8 13.2 3 21M6 18l2 2M8 16l2 2", 1.8],
};

/** An inline SVG icon by name; size in px. Decorative unless a label is given. */
export function icon(name, size = 20, label = "") {
  const [d, w] = P[name] || P.more;
  const aria = label ? `role="img" aria-label="${label.replace(/"/g, "&quot;")}"` : `aria-hidden="true"`;
  return `<svg class="ic" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" ${aria}><path d="${d}"/></svg>`;
}
export const ICONS = Object.keys(P);

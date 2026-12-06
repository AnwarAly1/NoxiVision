// ── Noxi Vision console theme ───────────────────────────────────────
// Graphite, the Noxi Vision app's theme (android/core/ui/.../theme/Color.kt), in 24-bit
// terminal colour: one ink at three strengths, the pale steel accent, and the status colours.

const rgb = (r: number, g: number, b: number) => `\x1b[38;2;${r};${g};${b}m`;

const INK = rgb(233, 233, 235);
const LABEL_2 = rgb(172, 173, 175); // the ink at .70 on the Graphite ground
const LABEL_3 = rgb(144, 145, 147); // the ink at .56
const ACCENT = rgb(210, 218, 229);
const ACCENT_TEXT = rgb(194, 207, 224);
const SUCCESS = rgb(84, 183, 128);
const WARNING = rgb(217, 164, 65);
const DANGER = rgb(242, 120, 124);
const DIM = "\x1b[2m";
const BOLD = "\x1b[1m";
const RESET = "\x1b[0m";

const paint = (colour: string) => (text: string) => `${colour}${text}${RESET}`;

export const c = {
  accent: paint(ACCENT),
  ink: paint(INK),
  gray: paint(LABEL_3),
  dim: paint(DIM),
  bold: paint(BOLD),
  cyan: paint(ACCENT_TEXT),

  // Semantic helpers
  success: paint(SUCCESS),
  error: paint(DANGER),
  warn: paint(WARNING),
  info: paint(ACCENT_TEXT),
  label: paint(ACCENT),
  value: paint(INK),
  url: paint(ACCENT_TEXT),
};

// "NOXI ✦ VISION" in ANSI Shadow block letters; the sparkle is the wordmark's, over the i.
const NOXI = [
  "███╗   ██╗ ██████╗ ██╗  ██╗██╗",
  "████╗  ██║██╔═══██╗╚██╗██╔╝██║",
  "██╔██╗ ██║██║   ██║ ╚███╔╝ ██║",
  "██║╚██╗██║██║   ██║ ██╔██╗ ██║",
  "██║ ╚████║╚██████╔╝██╔╝ ██╗██║",
  "╚═╝  ╚═══╝ ╚═════╝ ╚═╝  ╚═╝╚═╝",
];
const VISION = [
  "██╗   ██╗██╗███████╗██╗ ██████╗ ███╗   ██╗",
  "██║   ██║██║██╔════╝██║██╔═══██╗████╗  ██║",
  "██║   ██║██║███████╗██║██║   ██║██╔██╗ ██║",
  "╚██╗ ██╔╝██║╚════██║██║██║   ██║██║╚██╗██║",
  " ╚████╔╝ ██║███████║██║╚██████╔╝██║ ╚████║",
  "  ╚═══╝  ╚═╝╚══════╝╚═╝ ╚═════╝ ╚═╝  ╚═══╝",
];

const INDENT = "   ";
const RULE = "─".repeat(45);

export function showBanner(): void {
  const lines = [
    "",
    ...NOXI.map((row, i) => `${INDENT}${INK}${row}${RESET}${i === 0 ? ` ${ACCENT}✦${RESET}` : ""}`),
    ...VISION.map((row) => `${INDENT}${LABEL_2}${row}${RESET}`),
    "",
    `${INDENT}${LABEL_3}${RULE}${RESET}`,
    `${INDENT}${INK} Let Claude see the world through your eyes${RESET}`,
    `${INDENT}${LABEL_3}${RULE}${RESET}`,
    `${INDENT}${DIM} Gateway · based on VisionClaude by MR Dula Solutions (MIT)${RESET}`,
    "",
  ];

  for (const line of lines) {
    console.log(line);
  }
}

// ── The server box ──
const WIDTH = 45; // inside the borders
const visible = (text: string) => text.replace(/\x1b\[[0-9;]*m/g, "").length;
const border = (left: string, right: string) => `${INDENT}${LABEL_3}${left}${"─".repeat(WIDTH)}${right}${RESET}`;
const row = (content: string) =>
  `${INDENT}${LABEL_3}│${RESET}  ${content}${" ".repeat(Math.max(0, WIDTH - 2 - visible(content)))}${LABEL_3}│${RESET}`;

export function showServerInfo(
  port: number,
  mcpCount: number,
  toolCount: number,
  skillCount: number
): void {
  const field = (name: string, value: string) => `${LABEL_3}${name.padEnd(9)}${RESET}${value}`;
  const route = (path: string, what: string) => `${ACCENT_TEXT}${path.padEnd(11)}${RESET}${LABEL_3}${what}${RESET}`;
  const lines = [
    "",
    border("┌", "┐"),
    row(`${SUCCESS}●${RESET} ${INK}Noxi Vision Gateway${RESET}`),
    border("├", "┤"),
    row(field("Port", `${INK}${port}${RESET}`)),
    row(field("MCP", `${INK}${mcpCount} server(s)${RESET} ${LABEL_3}→${RESET} ${ACCENT}${toolCount} tool(s)${RESET}`)),
    row(field("Skills", `${INK}${skillCount} loaded${RESET}`)),
    border("├", "┤"),
    row(route("/health", "Server status")),
    row(route("/tools", "List MCP tools")),
    row(route("/skills", "List loaded skills")),
    row(route("POST /chat", "Send message + image")),
    border("└", "┘"),
    "",
  ];

  for (const line of lines) {
    console.log(line);
  }
}

// Stored in the existing Markdown CMS: no schema or production API change.
export const HOME_PLACEMENTS = [
  { value: "introduction", label: "일하는 방식 / 자기소개" },
  { value: "highlights", label: "홈 상단 성과" },
  { value: "troubleshooting", label: "대표 트러블슈팅" },
  { value: "llm", label: "LLM 연동" },
  { value: "cache", label: "캐시 성능" },
] as const;
export type HomePlacement = typeof HOME_PLACEMENTS[number]["value"];

export function readHomeEditorial(content: string): { placement: HomePlacement; markdown: string } {
  const match = /^<!-- home-section:([a-z]+) -->\r?\n/.exec(content);
  if (!match || !HOME_PLACEMENTS.some((item) => item.value === match[1])) {
    return { placement: "introduction", markdown: content };
  }
  return { placement: match[1] as HomePlacement, markdown: content.slice(match[0].length) };
}

export function writeHomeEditorial(placement: HomePlacement, markdown: string) {
  return placement === "introduction" ? markdown : `<!-- home-section:${placement} -->\n${markdown}`;
}

export function getHomeEditorialEntries<T extends { id: number; title?: string; content: string; sortOrder: number }>(items: readonly T[], placement: HomePlacement): T[] {
  return items.filter((item) => {
    const parsed = readHomeEditorial(item.content);
    return parsed.placement === placement && parsed.markdown.trim() && item.title?.trim();
  }).sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id);
}

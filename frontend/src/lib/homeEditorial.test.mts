import { test } from "node:test";
import assert from "node:assert/strict";
import { getHomeEditorialEntries, readHomeEditorial, writeHomeEditorial, HOME_PLACEMENTS } from "./homeEditorial.ts";

test("기존 소개와 알 수 없는 메타데이터의 본문을 보존한다", () => {
  for (const content of ["# 자기소개\n본문", "<!-- home-section:future -->\n본문", "본문\n<!-- home-section:llm -->\n내용"]) {
    assert.deepEqual(readHomeEditorial(content), { placement: "introduction", markdown: content });
  }
});

test("등록 전·빈 제목·빈 본문은 노출하지 않고 정상 CMS 글을 정렬한다", () => {
  const entries = [
    { id: 3, title: "후순위", content: writeHomeEditorial("llm", "본문"), sortOrder: 2 },
    { id: 1, title: "선순위", content: writeHomeEditorial("llm", "본문"), sortOrder: 1 },
    { id: 2, title: "빈 본문", content: writeHomeEditorial("llm", "  "), sortOrder: 1 },
    { id: 4, title: "  ", content: writeHomeEditorial("llm", "본문"), sortOrder: 1 },
    { id: 5, title: "기존 소개", content: "본문", sortOrder: 1 },
  ];
  assert.deepEqual(getHomeEditorialEntries(entries, "llm").map((x) => x.id), [1, 3]);
  assert.equal(entries[0].id, 3);
  assert.deepEqual(getHomeEditorialEntries(entries, "cache"), []);
});

test("CMS placement round trip keeps Markdown and strips only the leading directive", () => {
  const markdown = "본문\n\n## 측정\n| a | b |\n|---|---|\n|1|2|";
  for (const { value } of HOME_PLACEMENTS) {
    assert.deepEqual(readHomeEditorial(writeHomeEditorial(value, markdown)), { placement: value, markdown });
  }
  assert.equal(readHomeEditorial("<!-- home-section:llm -->\r\nbody").markdown, "body");
});

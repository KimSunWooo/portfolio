import MarkdownContent from "../common/MarkdownContent";
import { getHomeEditorialEntries, readHomeEditorial, type HomePlacement } from "../../lib/homeEditorial";
import type { ResumeIntroduction } from "../../lib/api";
import { splitIntroductionSections } from "./introductionSections";
import styles from "./HomeEditorial.module.css";
import shell from "./homeShell.module.css";

export default function HomeEditorial({ items, placement }: {
  items: ResumeIntroduction[]; placement: Exclude<HomePlacement, "introduction">;
}) {
  const entries = getHomeEditorialEntries(items, placement);
  if (!entries.length) return null;
  return (
    <section id={placement === "cache" ? "redis-cache" : placement} className={`${styles.section} ${styles[placement]}`}>
      <div className={shell.inset}>
        {entries.map((item) => {
          const markdown = readHomeEditorial(item.content).markdown;
          const parts = splitIntroductionSections(markdown);
          const hasSections = parts.sections[0]?.id !== "full";
          return <div key={item.id} className={styles.entry}>
            <p className={styles.kicker}>{placement === "highlights" ? "SELECTED RESULTS" : placement === "llm" ? "LLM INTEGRATION" : placement === "cache" ? "REDIS CACHE" : "TROUBLESHOOTING"}</p>
            <h2 className={styles.title}>{item.title}</h2>
            {hasSections ? <>
              {parts.lead && <div className={styles.lead}><MarkdownContent content={parts.lead} variant={placement === "llm" ? "dark" : "light"} /></div>}
              <div className={styles.grid}>
                {parts.sections.map((part) => <article key={part.id} className={styles.card}>
                  <h3>{part.title}</h3>
                  <MarkdownContent content={part.body} variant={placement === "llm" ? "dark" : "light"} />
                </article>)}
              </div>
            </> : <MarkdownContent content={markdown} variant={placement === "llm" ? "dark" : "light"} />}
          </div>;
        })}
      </div>
    </section>
  );
}

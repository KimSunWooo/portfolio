import Link from "next/link";
import Header from "../components/header/Header";
import Footer from "../components/layout/Footer";
import MarkdownContent from "../components/common/MarkdownContent";
import IntroductionCarousel from "../components/home/IntroductionCarousel";
import HomeSceneBanner from "../components/home/HomeSceneBanner";
import bannerStyles from "../components/home/HomeSceneBanner.module.css";
import { splitIntroductionSections } from "../components/home/introductionSections";
import SkillStackSlider from "../components/home/SkillStackSlider";
import HomeEditorial from "../components/home/HomeEditorial";
import { getHomeEditorialEntries, readHomeEditorial } from "../lib/homeEditorial";
import ribbonStyles from "../components/home/homeRibbon.module.css";
import shell from "../components/home/homeShell.module.css";
import {
  fetchProjects,
  fetchResume,
  type PortfolioProject,
  type ResumeData,
} from "../lib/api";
import {
  PUBLIC_FEATURED_PROJECT_FALLBACK,
  loadHomeContent,
} from "../lib/homeData.mts";
export const dynamic = "force-dynamic";

const demoCards = [
  {
    href: "/community",
    title: "Trouble Shooting",
    techStack: "Spring Boot · JPA · MySQL",
    action: "VIEW POSTS",
  },
  {
    href: "/shop",
    title: "E-Commerce Demo",
    techStack: "Next.js · React · Responsive UI",
    action: "OPEN SHOP",
  },
];

const projectCardClassName =
  "group min-h-[280px] border-b border-r border-black/15 p-7 text-[#171713] no-underline transition-colors hover:bg-black/[0.035] focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-black max-md:border-r-0 max-sm:min-h-[220px] max-sm:p-5";

const fallback: ResumeData = {
  profile: {
    name: "김선우",
    jobTitle: "Backend / Full-stack Developer",
    githubUrl: "https://github.com/KimSunWooo",
    profileImage: "/uploads/profile/87c022a8-51c9-42f6-8eed-217884d03cf8.png",
    shortIntro:
      "Java를 중심으로 웹 서비스를 개발하고, 데이터베이스부터 화면까지 서비스의 전체 흐름을 이해하며 구현하는 개발자 김선우입니다.",
  },

  skills: [
    { id: 1, name: "Java", category: "Backend", level: "Intermediate", sortOrder: 1 },
    { id: 2, name: "Spring Boot", category: "Backend", level: "Intermediate", sortOrder: 2 },
    { id: 3, name: "MySQL", category: "Database", level: "Intermediate", sortOrder: 3 },
    { id: 4, name: "JavaScript", category: "Frontend", level: "Intermediate", sortOrder: 4 },
    { id: 5, name: "React", category: "Frontend", level: "Intermediate", sortOrder: 5 },
    { id: 6, name: "Next.js", category: "Frontend", level: "Intermediate", sortOrder: 6 },
    { id: 7, name: "Git", category: "Tools", level: "Intermediate", sortOrder: 7 },
    { id: 8, name: "Python", category: "Tools", level: "Intermediate", sortOrder: 8 },
    { id: 9, name: "Aws EC2 Cloud", category: "Infra", level: "Intermediate", sortOrder: 9 },
    { id: 10, name: "Docker", category: "Infra", level: "Intermediate", sortOrder: 10 },
    { id: 11, name: "Git action", category: "Infra", level: "Intermediate", sortOrder: 11 },
    { id: 12, name: "Aws S3 Storage", category: "Infra", level: "Intermediate", sortOrder: 12 },
    { id: 13, name: "Linux", category: "OS", level: "Intermediate", sortOrder: 13 },
  ],

  experiences: [
    {
      id: 1,
      companyName: "Career",
      position: "웹 서비스 개발 및 유지보수",
      startDate: "2023-01-01",
      endDate: "2025-01-01",
      description: `
Java 기반 웹 서비스 개발 및 유지보수를 담당했습니다.

### 주요 업무

- Java 기반 서버 기능 구현
- 데이터베이스 조회 및 데이터 처리
- 프론트엔드 화면과 서버 API 연동
- 기존 서비스 유지보수 및 기능 개선

### 문제 해결

서비스 개발 과정에서 발생하는 오류를 분석하고,
서버와 데이터베이스의 흐름을 확인하여 문제를 해결했습니다.
`,
      sortOrder: 1,
    },
  ],

  educations: [
    {
      id: 1,
      schoolName: "경기대학교",
      major: "학사 과정",
      description: "4년제",
      sortOrder: 1,
    },
  ],

  introductions: [
    {
      id: 1,
      title: "서비스의 전체 흐름을 이해하고 문제를 해결합니다.",
      content: `
Java와 Spring Boot를 중심으로 백엔드 개발 역량을 쌓으며,
프론트엔드와 데이터베이스까지 직접 연결해 웹 서비스의 전체 흐름을 경험하고 있습니다.

### 개발 방식

- 새로운 기술을 사용할 때 **왜 필요한지** 먼저 이해합니다.
- 문제가 발생하면 특정 코드에만 집중하지 않고 전체 흐름을 따라가며 원인을 분석합니다.
- AI 도구를 활용해 개발 생산성을 높이되, 생성된 결과는 직접 검증한 뒤 적용합니다.

### 지향하는 개발자

기능을 만드는 것에 그치지 않고,
**실제 서비스가 어떻게 동작하는지 이해하고 끝까지 문제를 해결하는 개발자**를 지향합니다.
`,
      sortOrder: 1,
    },
  ],
};

function formatPeriod(start?: string | null, end?: string | null) {
  const fmt = (value?: string | null) =>
    value ? value.slice(0, 7).replace("-", ".") : "";

  const left = fmt(start);
  const right = end ? fmt(end) : "PRESENT";

  return left || right ? `${left} — ${right}` : "";
}

export default async function Home() {
  /**
   * Resume + featured projects load in parallel with a per-request timeout.
   * One slow/failed API must not blank the other; verified public fallbacks keep
   * the first viewport readable. Admin edits still win on the next successful fetch
   * because this page is force-dynamic with no-store project requests.
   */
  const { resume, projects } = await loadHomeContent({
    fetchResume,
    fetchProjects: () => fetchProjects(true),
    fallbackResume: fallback,
    fallbackProjects: PUBLIC_FEATURED_PROJECT_FALLBACK as PortfolioProject[],
  });

  const profile = resume.profile ?? fallback.profile!;

  const displayName = profile.name || "김선우";
  const englishName = displayName === "김선우" ? "KIM SUN WOO" : "";

  /**
   * --------------------------------------------------------------------------
   * Backend / Profile Image
   * --------------------------------------------------------------------------
   */

  const BACKEND_BASE_URL =
    process.env.NEXT_PUBLIC_BACKEND_URL ?? "http://localhost:8080";

  const profileImageUrl = profile.profileImage
    ? profile.profileImage.startsWith("http")
      ? profile.profileImage
      : `${BACKEND_BASE_URL}${profile.profileImage}`
    : null;

  /**
   * --------------------------------------------------------------------------
   * Render
   * --------------------------------------------------------------------------
   */

  const introductions = resume.introductions.filter((item) => readHomeEditorial(item.content).placement === "introduction");
  const firstIntroduction = introductions[0];
  const introductionParts = firstIntroduction
    ? splitIntroductionSections(firstIntroduction.content)
    : { heading: undefined, lead: "", sections: [] };
  const introductionHeading =
    introductionParts.heading || firstIntroduction?.title || "자기소개";
  const introductionLead = introductionParts.lead;

  return (
    <div className={`${shell.page} [--portfolio-surface:#f4f1ef]`}>
      <Header contentClassName={shell.headerContent} />

      <main className="overflow-x-hidden">
        <section id="about" className={`${ribbonStyles.hero} border-b border-black/10`}>
          <svg
            className={ribbonStyles.ribbon}
            viewBox="0 0 1440 320"
            preserveAspectRatio="none"
            aria-hidden="true"
          >
            <path fill="#a16e72" fillOpacity="0.22" d="M0 180 C180 120 260 240 420 190 C580 140 640 90 820 150 C1000 210 1120 250 1440 170 L1440 320 L0 320 Z" />
            <path fill="#c4989b" fillOpacity="0.35" d="M0 210 C200 160 300 250 460 210 C640 160 760 120 940 180 C1100 230 1240 250 1440 200 L1440 320 L0 320 Z" />
            <path fill="#e9dddc" fillOpacity="0.85" d="M0 240 C220 200 340 270 520 230 C700 190 860 160 1040 210 C1200 250 1320 270 1440 230 L1440 320 L0 320 Z" />
          </svg>

          <div className={`${shell.inset} ${ribbonStyles.inner}`}>
            <div className={`${ribbonStyles.heroGrid} ${profileImageUrl ? ribbonStyles.withPortrait : ""}`}>
              <div className={ribbonStyles.heroCopy}>
                <p className={ribbonStyles.role}>
                  {(profile.jobTitle || "Backend / Full-stack Developer").toUpperCase()}
                </p>
                <h1 className={ribbonStyles.name}>{displayName}</h1>
                {englishName ? <p className={ribbonStyles.english}>{englishName}</p> : null}
                {profile.shortIntro?.trim() ? (
                  <div className={ribbonStyles.copy}>
                    <MarkdownContent content={profile.shortIntro} />
                  </div>
                ) : null}
                <nav aria-label="대표 성과 바로가기" className="mt-7 flex flex-wrap gap-3 text-sm font-medium">
                  {getHomeEditorialEntries(resume.introductions, "troubleshooting").length > 0 && <Link href="#troubleshooting" className="border border-black/30 px-4 py-3 hover:bg-black hover:text-white">대표 문제 해결</Link>}
                  {getHomeEditorialEntries(resume.introductions, "llm").length > 0 && <Link href="#llm" className="border border-black/30 px-4 py-3 hover:bg-black hover:text-white">LLM 연동과 검색 검증</Link>}
                </nav>
              </div>

              {profileImageUrl ? (
                <div className={ribbonStyles.profileFrame}>
                  <img src={profileImageUrl} alt={`${displayName} 프로필 사진`} width={280} height={373} />
                </div>
              ) : null}
            </div>
          </div>
        </section>

        <HomeEditorial items={resume.introductions} placement="highlights" />
        <HomeEditorial items={resume.introductions} placement="troubleshooting" />
        <HomeEditorial items={resume.introductions} placement="llm" />
        <HomeEditorial items={resume.introductions} placement="cache" />
        <section id="projects" className={shell.section}>
          <div className={shell.inset}>
            <div className="border-b border-black pb-6">
              <p className={shell.kicker}>PORTFOLIO DEMO</p>
              <h2 className={shell.sectionTitle}>Selected Work</h2>
            </div>

            <nav aria-label="서비스 데모" className="grid grid-cols-2 max-md:grid-cols-1">
              {demoCards.map(({ href, title, techStack, action }) => (
                <Link key={href} href={href} className={`${projectCardClassName} flex flex-col justify-between gap-6`}>
                  <div className="flex flex-col gap-4">
                    <h3 className={shell.slideTitle}>{title}</h3>
                    <p className={shell.meta}>{techStack}</p>
                  </div>
                  <span className={`${shell.meta} transition-transform group-hover:translate-x-2`}>
                    {action} <span aria-hidden="true">→</span>
                  </span>
                </Link>
              ))}
            </nav>
            <div className="grid grid-cols-2 max-md:grid-cols-1">
              {projects.map((project, index) => {
                const href =
                  project.id > 0 ? `/projects/${project.id}` : project.projectUrl || "#";
                const isExternal = href.startsWith("http");
                const isHighlight = project.isFeatured;

                return (
                  <a
                    key={project.id}
                    href={href}
                    target={isExternal ? "_blank" : undefined}
                    rel={isExternal ? "noreferrer" : undefined}
                    className={projectCardClassName}
                  >
                    <div className={`flex items-center justify-between gap-4 ${shell.meta}`}>
                      <span>
                        {String(index + 1).padStart(2, "0")} ·{" "}
                        {project.subtitle?.toUpperCase() || "PROJECT"}
                      </span>
                      <span>{project.status.replace("_", " ")}</span>
                    </div>
                    <h3 className={`${shell.slideTitle} mt-16 flex flex-wrap items-center gap-3 max-sm:mt-10`}>
                      {project.title}
                      {isHighlight ? (
                        <span className="rounded-full border border-black/30 px-2 py-1 text-[10px] font-bold tracking-[0.1em]">
                          MAIN FOCUS
                        </span>
                      ) : null}
                    </h3>
                    <p className={`${shell.meta} mt-4`}>
                      {project.techStack || project.description}
                    </p>
                    <div className={`${shell.meta} mt-8 transition-transform group-hover:translate-x-2`}>
                      OPEN PROJECT →
                    </div>
                  </a>
                );
              })}
            </div>
          </div>
        </section>

        <section id="skills" className={`${shell.section} bg-[#f4f1ef]`}>
          <div className={shell.inset}>
            <p className={shell.kicker}>SKILLS</p>
            <h2 className={shell.sectionTitle}>
              기술은 목적이 아니라, 문제를 해결하기 위한 도구라고 생각합니다.
            </h2>
            <div className="mt-10">
              <SkillStackSlider skills={resume.skills} />
            </div>
          </div>
        </section>

        <section id="experience" className={`${shell.section} border-t border-black/10`}>
          <div className={shell.inset}>
            <p className={shell.kicker}>EXPERIENCE</p>
            <h2 className={shell.sectionTitle}>Career</h2>
            <div className="mt-10 border-t border-black">
              {resume.experiences.map((item) => (
                <div
                  key={item.id}
                  className="grid grid-cols-[minmax(8rem,12rem)_minmax(0,1fr)] gap-8 border-b border-black/15 py-8 max-md:grid-cols-1 max-md:gap-3"
                >
                  <div className={shell.meta}>{formatPeriod(item.startDate, item.endDate)}</div>
                  <div>
                    <p className={`${shell.meta} mb-2 tracking-[0.12em]`}>{item.companyName}</p>
                    <h3 className={shell.slideTitle}>{item.position}</h3>
                    {item.description ? (
                      <div className={`${shell.body} mt-5`}>
                        <MarkdownContent content={item.description} variant="light" />
                      </div>
                    ) : null}
                  </div>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section id="education" className={shell.section}>
          <div className={shell.inset}>
            <p className={shell.kicker}>EDUCATION</p>
            <div className="mt-6 border-t border-black">
              {resume.educations.map((item) => (
                <div
                  key={item.id}
                  className="grid grid-cols-[1fr_auto] gap-8 border-b border-black/15 py-8 max-sm:grid-cols-1 max-sm:gap-3"
                >
                  <div>
                    <h2 className={shell.sectionTitle}>{item.schoolName}</h2>
                    <p className={`${shell.meta} mt-3`}>
                      {[item.major, item.description, formatPeriod(item.startDate, item.endDate)]
                        .filter(Boolean)
                        .join(" · ")}
                    </p>
                  </div>
                  <span className={shell.meta}>EDUCATION</span>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section id="introduction" className="scroll-mt-20 border-y border-black/10 bg-[#f4f1ef]">
          <HomeSceneBanner
            src="/home/intro-desk.jpg"
            alt="책상 위 노트북과 모니터가 보이는 작업 공간"
            label="WORKSPACE"
            title="일하는 방식"
            imageClassName="object-[68%_42%]"
          >
            <p className={`${bannerStyles.lead} mt-4 font-medium`}>{introductionHeading}</p>
            {introductionLead ? (
              <div className={bannerStyles.lead}>
                <MarkdownContent content={introductionLead} variant="dark" />
              </div>
            ) : null}
          </HomeSceneBanner>

          <div className={`${shell.inset} ${shell.sectionCompact}`}>
            <p className={shell.kicker} style={{ color: "var(--home-accent)" }}>
              INTRODUCTION
            </p>
            <IntroductionCarousel introductions={introductions} showHeader={false} />
          </div>
        </section>

        <section id="contact" className="border-t border-black/20 py-10 md:py-14">
          <div className={shell.inset}>
            <p className={shell.kicker}>CONTACT</p>
            <div className="flex flex-wrap items-center gap-x-16 gap-y-5">
              <h2 className={`${shell.sectionTitle} ${shell.contactTitle} max-sm:max-w-[14ch]`}>
                LET&apos;S WORK TOGETHER.
              </h2>
              <div className="flex min-w-0 flex-wrap items-center gap-x-6 gap-y-2 text-[15px] font-medium">
                {profile.email ? (
                  <a href={`mailto:${profile.email}`} className="min-w-0 [overflow-wrap:anywhere] underline underline-offset-4 hover:text-[#5e5759]">
                    {profile.email}
                  </a>
                ) : null}
                {profile.githubUrl ? (
                  <a
                    href={profile.githubUrl}
                    target="_blank"
                    rel="noreferrer"
                    className="underline underline-offset-4 hover:text-[#5e5759]"
                  >
                    GitHub ↗
                  </a>
                ) : null}
              </div>
            </div>
          </div>
        </section>
      </main>

      <Footer home />
    </div>
  );
}

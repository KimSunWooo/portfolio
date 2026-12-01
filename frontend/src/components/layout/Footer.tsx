import Link from "next/link";
import shell from "../home/homeShell.module.css";

export default function Footer({ home = false }: { home?: boolean }) {
  const label = home ? "mb-3 text-xs font-medium tracking-[0.1em] text-[#5e5759]" : "mb-[15px] text-[9px] tracking-[0.14em] text-[#777]";
  const detail = home ? "text-sm leading-relaxed" : "mb-1.5 text-[10px]";
  const link = home ? "block w-fit py-1 text-sm underline-offset-4 hover:underline" : "mb-1.5 block text-[10px] no-underline";

  return (
    <footer className={`bg-[var(--portfolio-surface,#f4f3f1)] text-[#191919] ${home ? "border-t border-black/10 py-8 md:py-10" : "mt-[100px] px-7 pb-7 pt-[72px] max-sm:mt-[70px] max-sm:px-4 max-sm:pb-5 max-sm:pt-[50px]"}`}>
      <div className={home ? shell.inset : undefined}>
        <div className="text-[22px] font-semibold tracking-[-0.05em]">KIM SUN WOO</div>
        <div className={home ? "mt-5 grid grid-cols-2 gap-x-6 gap-y-5 sm:grid-cols-[minmax(0,24rem)_minmax(7rem,12rem)_minmax(5rem,10rem)]" : "mt-[70px] grid grid-cols-[2fr_1fr_1fr] gap-[30px] max-sm:mt-[50px] max-sm:grid-cols-2"}>
          <div className="max-sm:col-span-2">
            <h3 className={label}>PROFILE</h3>
            <p className={detail}>BACKEND / FULL-STACK DEVELOPER</p>
            <p className={detail}>JAVA · MYSQL · REACT</p>
          </div>
          <nav aria-label="푸터 메뉴">
            <h3 className={label}>NAVIGATION</h3>
            <Link href="/#experience" className={link}>EXPERIENCE</Link>
            <Link href="/#skills" className={link}>SKILLS</Link>
            <Link href="/#projects" className={link}>PROJECTS</Link>
          </nav>
          <div>
            <h3 className={label}>LINK</h3>
            <a href="https://github.com/KimSunWooo" target="_blank" rel="noreferrer" className={link}>GITHUB ↗</a>
            <Link href="/#contact" className={link}>CONTACT</Link>
          </div>
        </div>
        <div className={`border-t border-[#d4d1ce] pt-4 ${home ? "mt-6 text-xs text-[#5e5759]" : "mt-20 text-[8px] text-[#888]"}`}>© 2026 KIM SUN WOO. PORTFOLIO.</div>
      </div>
    </footer>
  );
}

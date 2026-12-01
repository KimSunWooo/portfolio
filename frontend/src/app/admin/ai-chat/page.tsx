"use client";

import { useEffect, useRef, useState, type KeyboardEvent, type SyntheticEvent } from "react";
import Link from "next/link";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import { clearAdminAiChatHistory, fetchAdminAiChatHistory, sendAdminAiChat, type AiChatMessage, type AiChatResponse } from "@/lib/api";

export default function AdminAiChatPage() {
  const [messages, setMessages] = useState<AiChatMessage[]>([]);
  const [draft, setDraft] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [lastCall, setLastCall] = useState<AiChatResponse | null>(null);
  const [loadingHistory, setLoadingHistory] = useState(true);
  const bottomRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let active = true;
    void fetchAdminAiChatHistory().then((history) => {
      if (active) { setMessages(history.messages); setLastCall(history.lastCall); }
    }).catch((caught: unknown) => {
      if (active) setError(caught instanceof Error ? caught.message : "대화 기록을 불러오지 못했습니다.");
    }).finally(() => { if (active) setLoadingHistory(false); });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth", block: "end" });
  }, [messages, pending]);

  async function submit(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault();
    const question = draft.trim();
    if (!question || pending || loadingHistory) return;
    setMessages((current) => [...current, { role: "user", content: question }]);
    setDraft("");
    setError("");
    setLastCall(null);
    setPending(true);
    try {
      const result = await sendAdminAiChat([{ role: "user", content: question }], true);
      setMessages((current) => [...current, { role: "assistant" as const, content: result.answer }].slice(-40));
      setLastCall(result);
    } catch (caught) {
      setMessages(messages);
      setDraft(question);
      setError(caught instanceof Error ? caught.message : "요청에 실패했습니다.");
    } finally {
      setPending(false);
    }
  }

  function onInputKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === "Enter" && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault();
      event.currentTarget.form?.requestSubmit();
    }
  }

  return (
    <div className="min-h-[calc(100vh-60px)] bg-[#f5f4ef] px-4 py-6 md:px-8 md:py-8">
      <div className="mx-auto max-w-5xl">
        <div className="flex flex-wrap items-end justify-between gap-4 border-b border-[#202020] pb-6">
          <div>
            <p className="mb-3 text-[10px] font-bold tracking-[0.2em] text-[#888]">ADMIN WORKSPACE / API LAB</p>
            <h1 className="text-[clamp(30px,5vw,58px)] font-bold tracking-[-0.05em]">AI Chat</h1>
            <p className="mt-2 text-sm leading-6 text-[#666]">OpenAI Responses API에 관리자 서버를 통해 질문을 보냅니다.</p>
          </div>
          <button
            type="button"
            onClick={() => { void clearAdminAiChatHistory().then(() => { setMessages([]); setDraft(""); setError(""); setLastCall(null); })
              .catch((caught: unknown) => setError(caught instanceof Error ? caught.message : "대화 삭제에 실패했습니다.")); }}
            disabled={pending || loadingHistory || messages.length === 0}
            className="whitespace-nowrap border border-[#ccc] bg-white px-4 py-2 text-xs font-semibold hover:border-[#111] disabled:cursor-not-allowed disabled:opacity-40"
          >
            대화 지우기
          </button>
        </div>

        <div className="mt-6 grid gap-5 lg:grid-cols-[minmax(0,1fr)_250px]">
          <section className="flex min-h-[570px] flex-col border border-[#deddd7] bg-white shadow-sm" aria-label="AI 대화">
            <div className="flex items-center justify-between border-b border-[#eee] px-5 py-4">
              <div>
                <p className="text-xs font-bold">관리자 테스트 대화</p>
                <p className="mt-1 text-[11px] text-[#888]">서버가 재시작되기 전까지 관리자 계정별로 대화가 유지됩니다.</p>
              </div>
              <span className="rounded-full bg-[#e9f6ec] px-3 py-1 text-[10px] font-semibold text-[#286d3e]">
                API LIVE
              </span>
            </div>

            <div className="max-h-[60vh] min-h-[360px] flex-1 space-y-5 overflow-y-auto p-4 md:p-6" role="log" aria-live="polite">
              {loadingHistory && <p className="text-sm text-[#777]">이전 대화를 불러오는 중…</p>}
              {!loadingHistory && messages.length === 0 && (
                <div className="mx-auto max-w-md pt-16 text-center">
                  <div className="mx-auto grid h-12 w-12 place-items-center rounded-full bg-[#111] text-xl text-white">✦</div>
                  <h2 className="mt-5 text-lg font-semibold">첫 질문을 보내보세요</h2>
                  <p className="mt-2 text-sm leading-6 text-[#777]">
                    API 연결을 시험하거나 장애 증상과 로그를 직접 붙여넣어 분석할 수 있습니다.
                  </p>
                  <button
                    type="button"
                    onClick={() => setDraft("API 연결을 확인합니다. 한 문장으로 답해줘.")}
                    className="mt-6 border border-[#ddd] px-4 py-2 text-xs hover:border-[#111]"
                  >
                    연결 확인 질문 입력
                  </button>
                </div>
              )}
              {messages.map((message, index) => (
                <div key={index} className={message.role === "user" ? "flex justify-end" : "flex justify-start"}>
                  <div className={message.role === "user"
                    ? "max-w-[88%] rounded-2xl rounded-br-sm bg-[#202020] px-4 py-3 text-sm leading-6 text-white"
                    : "max-w-[88%] rounded-2xl rounded-bl-sm bg-[#f4f3ef] px-4 py-3 text-sm leading-6 text-[#242424]"}>
                    <p className="mb-1 text-[10px] font-bold tracking-widest opacity-60">
                      {message.role === "user" ? "YOU" : "AI"}
                    </p>
                    {message.role === "assistant" ? (
                      <div className="min-w-0 break-words text-sm leading-7 [&_p]:mb-3 [&_p:last-child]:mb-0 [&_ul]:mb-3 [&_ul]:list-disc [&_ul]:pl-5 [&_ol]:mb-3 [&_ol]:list-decimal [&_ol]:pl-5 [&_li]:my-1 [&_h2]:my-3 [&_h2]:font-bold [&_h3]:my-2 [&_h3]:font-bold [&_blockquote]:border-l-2 [&_blockquote]:pl-3">
                        <ReactMarkdown skipHtml disallowedElements={["img"]} remarkPlugins={[remarkGfm]} components={{
                          pre: ({ children }) => <pre className="my-3 max-w-full overflow-x-auto rounded-lg bg-[#1b1d22] p-4 text-xs leading-6 text-[#e9edf3]">{children}</pre>,
                          code: ({ children, className }) => <code className={className ? `${className} font-mono` : "rounded bg-black/10 px-1 py-0.5 font-mono text-[0.9em]"}>{children}</code>,
                          a: ({ children, href }) => <a href={href} target="_blank" rel="noopener noreferrer" className="text-[#235f9a] underline">{children}</a>,
                        }}>{message.content}</ReactMarkdown>
                      </div>
                    ) : <p className="whitespace-pre-wrap break-words">{message.content}</p>}
                  </div>
                </div>
              ))}
              {pending && <p className="text-xs text-[#777]">AI 응답을 기다리는 중...</p>}
              <div ref={bottomRef} />
            </div>

            <form onSubmit={submit} className="border-t border-[#eee] p-4 md:p-5">
              {error && <p role="alert" className="mb-3 border-l-2 border-red-600 bg-red-50 p-3 text-xs text-red-700">{error}</p>}
              <div className="flex items-end gap-3">
                <textarea
                  aria-label="AI에게 보낼 메시지"
                  value={draft}
                  onChange={(event) => setDraft(event.target.value)}
                  onKeyDown={onInputKeyDown}
                  rows={3}
                  maxLength={4000}
                  disabled={pending || loadingHistory}
                  placeholder="질문 또는 비밀정보를 제거한 장애 로그를 입력하세요. Enter 전송 · Shift+Enter 줄바꿈"
                  className="min-h-[86px] min-w-0 flex-1 resize-y border border-[#ddd] bg-white p-3 text-sm outline-none focus:border-[#111] disabled:bg-[#fafafa]"
                />
                <button
                  type="submit"
                  disabled={pending || loadingHistory || !draft.trim()}
                  className="shrink-0 bg-[#111] px-5 py-3 text-xs font-bold text-white hover:bg-[#333] disabled:cursor-not-allowed disabled:opacity-40"
                >
                  {pending ? "요청 중" : "전송"}
                </button>
              </div>
              <p className="mt-2 text-[11px] text-[#999]">{draft.length}/4000자 · 한 번에 최근 대화 10개까지 전송</p>
            </form>
          </section>

          <aside className="space-y-4">
            <div className="border border-[#deddd7] bg-white p-5">
              <p className="text-[10px] font-bold tracking-[0.16em] text-[#888]">LAST REQUEST</p>
              {lastCall ? (
                <dl className="mt-5 space-y-3 text-xs">
                  <div><dt className="text-[#888]">모델</dt><dd className="mt-1 font-semibold">{lastCall.model}</dd></div>
                  <div><dt className="text-[#888]">입력 토큰</dt><dd className="mt-1 font-semibold">{lastCall.inputTokens.toLocaleString()}</dd></div>
                  <div><dt className="text-[#888]">출력 토큰</dt><dd className="mt-1 font-semibold">{lastCall.outputTokens.toLocaleString()}</dd></div>
                  <div><dt className="text-[#888]">응답 ID</dt><dd className="mt-1 break-all font-mono text-[10px]">{lastCall.responseId}</dd></div>
                  <div>
                    <dt className="text-[#888]">답변에 인용된 TECH 기록</dt>
                    <dd className="mt-2 space-y-2">
                      {lastCall.sources?.length > 0 ? lastCall.sources.map((source) => (
                        <Link key={source.id} href={source.url} className="block break-words text-[#235f9a] underline underline-offset-2 hover:text-[#123b63]">
                          [TECH:{source.id}] {source.title} ↗
                        </Link>
                      )) : <span className="text-[#888]">인용된 게시글 없음</span>}
                    </dd>
                  </div>
                  <div>
                    <dt className="text-[#888]">참고한 프로젝트 코드</dt>
                    <dd className="mt-2 space-y-2">
                      {lastCall.codeSources?.length > 0 ? lastCall.codeSources.map((source) => (
                        <a key={source.path} href={source.url} target="_blank" rel="noopener noreferrer" className="block break-all text-[#235f9a] underline underline-offset-2">
                          {source.path} ↗
                        </a>
                      )) : <span className="text-[#888]">검색된 코드 없음</span>}
                    </dd>
                  </div>
                </dl>
              ) : <p className="mt-4 text-xs leading-5 text-[#777]">요청이 성공하면 모델과 사용량을 표시합니다.</p>}
            </div>
            <div className="border border-[#deddd7] bg-white p-5 text-xs leading-6 text-[#666]">
              <p className="mb-2 font-bold text-[#111]">현재 연결 범위</p>
              <p>TECH 기록과 구매·결제·재고·회원·게시글·프로젝트 정보를 조회 전용으로 참고합니다. 프로젝트 코드 질문은 공개 GitHub 저장소의 관련 파일을 찾아 출처를 표시합니다.</p>
              <p className="mt-3">구매·회원 목록은 일부만 제공하며 시연 구매가 포함될 수 있습니다. 비밀번호·주민등록번호·토큰은 모델에 전달하지 않습니다. API 사용량에 따라 비용이 발생합니다.</p>
            </div>
          </aside>
        </div>
      </div>
    </div>
  );
}

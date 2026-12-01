"use client";

import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import Link from "next/link";
import { sendAdminAiChat, type AiChatMessage, type AiChatResponse } from "@/lib/api";

export default function AdminAiChatPage() {
  const [messages, setMessages] = useState<AiChatMessage[]>([]);
  const [draft, setDraft] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const [lastCall, setLastCall] = useState<AiChatResponse | null>(null);
  const bottomRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth", block: "end" });
  }, [messages, pending]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const question = draft.trim();
    if (!question || pending) return;

    const history: AiChatMessage[] = [];
    let remaining = 12000 - question.length;
    for (const message of [...messages].reverse()) {
      if (history.length >= 9 || message.content.length > remaining) break;
      history.unshift(message);
      remaining -= message.content.length;
    }
    const next: AiChatMessage[] = [...history, { role: "user", content: question }];
    setMessages((current) => [...current, { role: "user", content: question }]);
    setDraft("");
    setError("");
    setLastCall(null);
    setPending(true);
    try {
      const result = await sendAdminAiChat(next);
      setMessages((current) => [...current, { role: "assistant", content: result.answer }]);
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
            onClick={() => { setMessages([]); setDraft(""); setError(""); setLastCall(null); }}
            disabled={pending || messages.length === 0}
            className="border border-[#ccc] bg-white px-4 py-2 text-xs font-semibold hover:border-[#111] disabled:cursor-not-allowed disabled:opacity-40"
          >
            대화 지우기
          </button>
        </div>

        <div className="mt-6 grid gap-5 lg:grid-cols-[minmax(0,1fr)_250px]">
          <section className="flex min-h-[570px] flex-col border border-[#deddd7] bg-white shadow-sm" aria-label="AI 대화">
            <div className="flex items-center justify-between border-b border-[#eee] px-5 py-4">
              <div>
                <p className="text-xs font-bold">관리자 테스트 대화</p>
                <p className="mt-1 text-[11px] text-[#888]">대화 내용은 이 화면에서만 유지됩니다.</p>
              </div>
              <span className="rounded-full bg-[#e9f6ec] px-3 py-1 text-[10px] font-semibold text-[#286d3e]">
                API LIVE
              </span>
            </div>

            <div className="max-h-[60vh] min-h-[360px] flex-1 space-y-5 overflow-y-auto p-4 md:p-6" role="log" aria-live="polite">
              {messages.length === 0 && (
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
                    <p className="whitespace-pre-wrap break-words">{message.content}</p>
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
                  disabled={pending}
                  placeholder="질문 또는 비밀정보를 제거한 장애 로그를 입력하세요. Enter 전송 · Shift+Enter 줄바꿈"
                  className="min-h-[86px] min-w-0 flex-1 resize-y border border-[#ddd] bg-white p-3 text-sm outline-none focus:border-[#111] disabled:bg-[#fafafa]"
                />
                <button
                  type="submit"
                  disabled={pending || !draft.trim()}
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
                </dl>
              ) : <p className="mt-4 text-xs leading-5 text-[#777]">요청이 성공하면 모델과 사용량을 표시합니다.</p>}
            </div>
            <div className="border border-[#deddd7] bg-white p-5 text-xs leading-6 text-[#666]">
              <p className="mb-2 font-bold text-[#111]">현재 연결 범위</p>
              <p>입력한 증상과 관련된 TECH 게시글을 검색해 참고 자료로 전달합니다. 답변에서 인용한 게시글은 위에서 열 수 있습니다. 운영문서 검색은 아직 연결되지 않았습니다.</p>
              <p className="mt-3">API 사용량에 따라 비용이 발생합니다. 로그에 비밀번호, 토큰, 개인정보가 없는지 확인하세요.</p>
            </div>
          </aside>
        </div>
      </div>
    </div>
  );
}

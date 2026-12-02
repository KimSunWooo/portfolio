"""Exercise real application containers and Redis with an isolated Responses API fixture."""
import json
import re
from datetime import date, datetime, timedelta
import subprocess
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[2]
PROJECT = f"portfolio-ai-verify-{uuid.uuid4().hex[:8]}"
BLUE = "http://127.0.0.1:18081"
GREEN = "http://127.0.0.1:18082"
CHAT = "/api/admin/ai-chat"
ORIGIN = "http://localhost:3000"


def compose(*args, capture=False):
    command = ["docker", "compose", "-p", PROJECT, "-f",
               str(ROOT / "ops/tests/fixtures/ai-verification.compose.yml"), *args]
    return subprocess.run(command, check=True, text=True, capture_output=capture).stdout


def request(base, path, method="GET", payload=None, token=None):
    headers = {"Origin": ORIGIN}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
    data = None if payload is None else json.dumps(payload).encode()
    with urlopen(Request(base + path, data=data, headers=headers, method=method), timeout=12) as response:
        content = response.read()
        return json.loads(content) if content else None


def wait_get(base, path, *, token=None, retryable_statuses=(404, 503), timeout=120):
    deadline = time.monotonic() + timeout
    last_error = None
    while time.monotonic() < deadline:
        try:
            return request(base, path, token=token)
        except HTTPError as failure:
            if failure.code not in retryable_statuses:
                raise
            last_error = failure
        except OSError as failure:
            last_error = failure
        time.sleep(2)
    raise RuntimeError(f"Verify endpoint not ready at {base}{path}") from last_error


def wait_ready(base):
    wait_get(base, "/api/products/1")


def ask(base, token, question, remember=True):
    return request(base, CHAT, "POST", {"remember": remember, "messages": [
        {"role": "user", "content": question},
    ]}, token)


def container(service):
    return compose("ps", "-q", service, capture=True).strip()


def main():
    compose("up", "-d", "--build", "blue")
    wait_ready(BLUE)
    credentials = dict(line.split("=", 1) for line in compose(
        "exec", "-T", "blue", "cat", "/app/build/verify-accounts.properties", capture=True).splitlines())
    token = request(BLUE, "/api/users/login", "POST", {
        "email": credentials["adminEmail"], "password": credentials["adminPassword"],
    })["accessToken"]
    empty = {"messages": [], "lastCall": None}
    assert request(BLUE, CHAT, token=token) == empty

    product_id = credentials["productId"]
    first_question = f"상품 #{product_id} 재고와 최근 구매 현황"
    first = ask(BLUE, token, first_question)
    assert "구매·재고 근거 확인" in first["answer"]
    assert first["model"] == "verify-model" and first["inputTokens"] == 17 and first["outputTokens"] == 8
    expected = {"messages": [
        {"role": "user", "content": first_question},
        {"role": "assistant", "content": first["answer"]},
    ], "lastCall": first}
    assert request(BLUE, CHAT, token=token) == expected
    print("PASS login, saved response, commerce DB context, usage metadata", flush=True)

    blue_id = container("blue")
    compose("restart", "blue")
    wait_ready(BLUE)
    assert container("blue") == blue_id
    assert request(BLUE, CHAT, token=token) == expected
    compose("up", "-d", "--no-deps", "--force-recreate", "blue")
    wait_ready(BLUE)
    assert container("blue") != blue_id
    assert request(BLUE, CHAT, token=token) == expected
    print("PASS backend restart and container recreation", flush=True)

    compose("up", "-d", "--no-deps", "green")
    wait_ready(GREEN)
    assert request(GREEN, CHAT, token=token) == expected
    second_question = "이전 질문을 알려 주세요."
    second = ask(GREEN, token, second_question)
    assert f"이전 질문: {first_question}" in second["answer"]
    expected["messages"].extend([
        {"role": "user", "content": second_question},
        {"role": "assistant", "content": second["answer"]},
    ])
    expected["lastCall"] = second
    assert request(BLUE, CHAT, token=token) == expected
    compose("stop", "blue")
    assert request(GREEN, CHAT, token=token) == expected
    print("PASS Blue to Green continuation, Green to Blue visibility, Blue shutdown", flush=True)

    redis_id = container("redis")
    compose("restart", "redis")
    assert container("redis") == redis_id
    compose("up", "-d", "--wait", "--no-deps", "redis")
    assert wait_get(GREEN, CHAT, token=token, retryable_statuses=(503,)) == expected
    compose("up", "-d", "--wait", "--no-deps", "--force-recreate", "redis")
    assert container("redis") != redis_id
    assert wait_get(GREEN, CHAT, token=token, retryable_statuses=(503,)) == expected
    print("PASS Redis restart and recreation with the same AOF volume", flush=True)

    compose("up", "-d", "--no-deps", "blue")
    wait_ready(BLUE)
    tech = request(BLUE, "/api/admin/community/posts", "POST", {
        "category": "TECH", "title": "FictionalQuartz 오류",
        "content": "### 문제 발생\n" + "격리 테스트 원인 기록 " * 160
        + "\n### 검토\n검토만 한 전역 변경\n### 적용 내용\nguestCart 통일 및 silentRefresh 성공 시 서버 호출."
        + "\n### 검증 결과\n문서 확인",
        "errorMessage": "FictionalQuartz", "techStack": "Java", "status": "RESOLVED",
    }, token)
    rag = ask(GREEN, token, "FictionalQuartz 오류를 찾아줘", remember=False)
    assert rag["sources"][0]["id"] == tech["id"]
    assert f"[TECH:{tech['id']}]" in rag["answer"]
    assert "실제 적용 구간 확인" in rag["answer"]
    source = ask(GREEN, token, "데모 주문 동시 취소 시 재고 중복 복구를 막는 구현을 코드 파일 경로와 함께 알려줘.", remember=False)
    assert "취소 처리 코드 근거 확인" in source["answer"]
    assert len(source["codeSources"]) == 1
    assert source["codeSources"][0]["path"].endswith("/order/DemoOrderService.java")
    assert "#L" in source["codeSources"][0]["url"]
    correction = ask(GREEN, token, "최근 30일 구매 집계 기간 검증", remember=False)["answer"]
    assert "2020-01-01" not in correction
    assert "주문 수:" in correction
    dates = re.search(r"구매 집계 기간\*\* (\d{4}-\d{2}-\d{2}) ~ (\d{4}-\d{2}-\d{2}) \(Asia/Seoul\)", correction)
    assert dates
    start, end = map(date.fromisoformat, dates.groups())
    assert end == datetime.now(ZoneInfo("Asia/Seoul")).date()
    assert (end - start) == timedelta(days=29)
    report = request(GREEN, f"/api/admin/purchase-analytics?from={start}&to={end}", token=token)
    assert report["rangeStartInclusive"] == start.isoformat()
    assert report["rangeEndExclusive"] == (end + timedelta(days=1)).isoformat()
    summary = report["summary"]
    assert (f'주문 수: {summary["orderCount"]}, 판매 수량: {summary["quantity"]}, '
            f'판매금액(원): {summary["salesAmount"]}') in correction
    assert request(BLUE, CHAT, token=token) == expected
    request(GREEN, CHAT, "DELETE", token=token)
    assert request(BLUE, CHAT, token=token) == empty
    assert request(GREEN, CHAT, token=token) == empty
    print("PASS purchase period, TECH source section, GitHub code anchor and cross-instance clear", flush=True)


if __name__ == "__main__":
    try:
        main()
    except Exception:
        try:
            compose("logs", "--tail", "80")
        except subprocess.CalledProcessError:
            pass
        raise
    finally:
        compose("down", "-v", "--remove-orphans")

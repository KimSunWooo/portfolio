"""Deterministic Responses API fixture for the isolated AI checks."""
import argparse
import json
import re
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class ResponsesHandler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/v1/responses" or self.headers.get("Authorization") != "Bearer verify-placeholder":
            self.send_error(404)
            return
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        messages = body["input"]
        if body.get("store") is not False or messages[-1]["role"] != "user":
            self.send_error(400, "Unexpected Responses API payload")
            return
        question = messages[-1]["content"]
        answer = "검증 응답: " + question.splitlines()[0]
        if len(messages) >= 3:
            answer += " | 이전 질문: " + messages[-3]["content"].splitlines()[0]
        if "<paid_purchases " in question and "Verify Shade" in question:
            answer += " | 구매·재고 근거 확인"
        citation = re.search(r"\[TECH:\d+\]", question)
        if citation:
            answer += " " + citation.group()
        content = json.dumps({
            "id": f"verify-{uuid.uuid4()}",
            "status": "completed",
            "usage": {"input_tokens": 17, "output_tokens": 8},
            "output": [{"type": "message", "content": [{"type": "output_text", "text": answer}]}],
        }).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(content)))
        self.end_headers()
        self.wfile.write(content)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--bind", default="127.0.0.1")
    args = parser.parse_args()
    ThreadingHTTPServer((args.bind, 8079), ResponsesHandler).serve_forever()

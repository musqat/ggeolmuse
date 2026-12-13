"""E2E 스택의 가짜 OpenAI(chat 의 라우터 · 추천 설정 추출 · 답변 호출에 정해진 답)"""
from __future__ import annotations

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# 라우터: 개요 스킬(고정 시세의 주가 흐름)
ROUTER = {"skill": "overview"}
# 추천 설정: 고정 시세 기간 안의 FQA 적립식
RECOMMEND = {"mode": "DCA", "symbols": ["FQA"], "start_date": "2024-01-02", "end_date": "2024-06-28",
             "amount": 1000000, "note": None, "beyond": None}
ANSWER = "가짜 모델 답변입니다. FQA 는 고정 시세로 움직인 종목입니다."


def content_for(request: dict) -> str:
    """JSON 응답 요청은 max_tokens 로 라우터(30) · 추천 설정 추출을 가르고, 나머지는 답변"""
    if request.get("response_format", {}).get("type") == "json_object":
        return json.dumps(ROUTER if request.get("max_tokens") == 30 else RECOMMEND)
    return ANSWER


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/v1/chat/completions":
            self.send_error(404)
            return
        request = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}")
        body = json.dumps({
            "id": "chatcmpl-e2e",
            "object": "chat.completion",
            "created": 0,
            "model": request.get("model", "e2e"),
            "choices": [{"index": 0, "finish_reason": "stop",
                         "message": {"role": "assistant", "content": content_for(request)}}],
            "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
        }).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.send_response(200 if self.path == "/health" else 404)
        self.end_headers()


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()

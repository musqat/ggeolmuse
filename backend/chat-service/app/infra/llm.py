"""OpenAI 호출(비동기 클라이언트, 실패 · 빈 답은 AiUnavailable, 호출마다 결과 · 걸린 시간 지표)"""
from __future__ import annotations

import logging
import time

import openai
from openai import AsyncOpenAI, OpenAIError
from prometheus_client import CollectorRegistry, Counter, Histogram

from app.core.models import AiUnavailable, Completion

log = logging.getLogger(__name__)

CALLS = ("router", "extract", "answer")
OUTCOMES = ("ok", "timeout", "rate_limited", "quota", "empty", "error")
# 걸린 시간 구간(작은 모델 몇 초 · 큰 모델 시간 제한까지)
BUCKETS = (0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 20.0, 30.0)


class LlmMetrics:
    """호출 종류 · 결과별 수와 걸린 시간(레이블 조합은 0 부터 보임)"""

    def __init__(self, registry: CollectorRegistry):
        self.registry = registry
        self._calls = Counter("chat_llm_calls", "OpenAI 호출 수", ("call", "outcome"), registry=registry)
        self._seconds = Histogram("chat_llm_call_seconds", "OpenAI 호출 시간", ("call",), registry=registry,
                                  buckets=BUCKETS)
        for call in CALLS:
            self._seconds.labels(call)
            for outcome in OUTCOMES:
                self._calls.labels(call, outcome)

    def observe(self, call: str, outcome: str, seconds: float) -> None:
        self._calls.labels(call, outcome).inc()
        self._seconds.labels(call).observe(seconds)


def outcome_of(error: OpenAIError) -> str:
    """시간 초과 · 속도 제한 · 한도 소진(insufficient_quota) · 그 밖의 오류"""
    if isinstance(error, openai.APITimeoutError):
        return "timeout"
    if isinstance(error, openai.RateLimitError):
        return "quota" if _code(error) == "insufficient_quota" else "rate_limited"
    return "error"


def _code(error: openai.APIStatusError) -> str | None:
    if error.code:
        return str(error.code)
    body = error.body
    if isinstance(body, dict) and isinstance(body.get("error"), dict):
        return body["error"].get("code")
    return None


class ChatModel:
    def __init__(self, client: AsyncOpenAI, *, router_model: str, main_model: str,
                 router_timeout: float, answer_timeout: float, max_answer_tokens: int,
                 metrics: LlmMetrics | None = None):
        self._client = client
        self._router_model = router_model
        self._main_model = main_model
        self._router_timeout = router_timeout
        self._answer_timeout = answer_timeout
        self._max_answer_tokens = max_answer_tokens
        self._metrics = metrics

    async def choose(self, messages: list[dict]) -> Completion:
        """작은 모델(JSON 한 덩어리로 답함)"""
        return await self._call(
            "router",
            model=self._router_model,
            messages=messages,
            temperature=0,
            response_format={"type": "json_object"},
            max_tokens=30,
            timeout=self._router_timeout,
        )

    async def extract(self, messages: list[dict]) -> Completion:
        """작은 모델(백테스트 설정 JSON 한 덩어리)"""
        return await self._call(
            "extract",
            model=self._router_model,
            messages=messages,
            temperature=0,
            response_format={"type": "json_object"},
            max_tokens=300,
            timeout=self._router_timeout,
        )

    async def answer(self, messages: list[dict]) -> Completion:
        """큰 모델"""
        return await self._call(
            "answer",
            model=self._main_model,
            messages=messages,
            temperature=0.4,
            max_tokens=self._max_answer_tokens,
            timeout=self._answer_timeout,
        )

    async def _call(self, call: str, **kwargs) -> Completion:
        started = time.monotonic()
        try:
            resp = await self._client.chat.completions.create(**kwargs)
        except OpenAIError as e:
            self._observe(call, outcome_of(e), started)
            raise AiUnavailable(type(e).__name__) from e
        choice = resp.choices[0]
        text = choice.message.content or ""
        if not text.strip():
            self._observe(call, "empty", started)
            raise AiUnavailable("빈 답")
        self._observe(call, "ok", started)
        if choice.finish_reason == "length":
            log.warning("토큰 상한에서 잘린 답: call=%s", call)
        usage = getattr(resp, "usage", None)
        return Completion(
            text=text,
            tokens=getattr(usage, "total_tokens", 0) or 0,
        )

    def _observe(self, call: str, outcome: str, started: float) -> None:
        if self._metrics is not None:
            self._metrics.observe(call, outcome, time.monotonic() - started)

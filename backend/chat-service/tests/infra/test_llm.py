import asyncio
from types import SimpleNamespace

import httpx
import openai
import pytest
from prometheus_client import CollectorRegistry

from app.core.models import AiUnavailable
from app.infra.llm import ChatModel, LlmMetrics


class _FakeCompletions:
    """AsyncOpenAI 의 chat.completions(gate 가 있으면 열릴 때까지 기다렸다 답함)"""

    def __init__(self, content="답", error=None):
        self.content = content
        self.error = error
        self.calls = []
        self.gate: asyncio.Event | None = None
        self.finish_reason = "stop"

    async def create(self, **kwargs):
        self.calls.append(kwargs)
        if self.gate is not None:
            await self.gate.wait()
        if self.error:
            raise self.error
        message = SimpleNamespace(content=self.content)
        return SimpleNamespace(choices=[SimpleNamespace(message=message, finish_reason=self.finish_reason)],
                               usage=SimpleNamespace(total_tokens=42))


def _model(completions):
    client = SimpleNamespace(chat=SimpleNamespace(completions=completions))
    return ChatModel(client, router_model="mini", main_model="main", router_timeout=5.0,
                     answer_timeout=15.0, max_answer_tokens=700)


async def test_choose_uses_router_model_json_and_timeout():
    completions = _FakeCompletions('{"skill": "trend"}')
    completion = await _model(completions).choose([{"role": "user", "content": "q"}])

    assert (completion.text, completion.tokens) == ('{"skill": "trend"}', 42)
    call = completions.calls[0]
    assert (call["model"], call["timeout"], call["max_tokens"]) == ("mini", 5.0, 30)
    assert call["response_format"] == {"type": "json_object"}


async def test_answer_uses_main_model_and_timeout():
    completions = _FakeCompletions()
    await _model(completions).answer([{"role": "user", "content": "q"}])
    call = completions.calls[0]
    assert (call["model"], call["timeout"], call["max_tokens"]) == ("main", 15.0, 700)


@pytest.mark.parametrize("content", [None, "", " \n"])
async def test_empty_content_is_ai_unavailable(content):
    with pytest.raises(AiUnavailable):
        await _model(_FakeCompletions(content)).answer([])


async def test_answer_cut_at_token_limit_is_logged(caplog):
    completions = _FakeCompletions("상승 경향으로")
    completions.finish_reason = "length"
    completion = await _model(completions).answer([])

    assert completion.text == "상승 경향으로"
    assert "call=answer" in caplog.text


async def test_openai_error_becomes_ai_unavailable():
    request = httpx.Request("POST", "https://api.openai.com/v1/chat/completions")
    completions = _FakeCompletions(error=openai.APITimeoutError(request=request))
    with pytest.raises(AiUnavailable):
        await _model(completions).choose([])


async def test_waiting_for_answer_does_not_block_other_requests():
    # 답을 기다리는 동안 이벤트 루프가 다른 요청 · /health 를 받음
    completions = _FakeCompletions()
    completions.gate = asyncio.Event()
    model = _model(completions)
    waiting = asyncio.create_task(model.answer([]))
    await asyncio.sleep(0)

    assert completions.calls and not waiting.done()
    completions.gate.set()
    assert (await asyncio.wait_for(waiting, timeout=1)).text == "답"


async def test_extract_uses_router_model_json_and_room_for_settings():
    completions = _FakeCompletions('{"mode": "DCA"}')
    await _model(completions).extract([{"role": "user", "content": "q"}])
    call = completions.calls[0]
    assert (call["model"], call["timeout"], call["max_tokens"], call["temperature"]) == ("mini", 5.0, 300, 0)
    assert call["response_format"] == {"type": "json_object"}


def _status_error(kind, status, body=None):
    request = httpx.Request("POST", "https://api.openai.com/v1/chat/completions")
    response = httpx.Response(status, request=request)
    return kind("오류", response=response, body=body)


def _metered(completions):
    metrics = LlmMetrics(CollectorRegistry())
    client = SimpleNamespace(chat=SimpleNamespace(completions=completions))
    model = ChatModel(client, router_model="mini", main_model="main", router_timeout=5.0,
                      answer_timeout=15.0, max_answer_tokens=700, metrics=metrics)
    return model, metrics


def _calls(metrics, call, outcome):
    return metrics.registry.get_sample_value("chat_llm_calls_total", {"call": call, "outcome": outcome})


async def test_calls_are_counted_by_kind_and_outcome_from_zero():
    model, metrics = _metered(_FakeCompletions())
    assert _calls(metrics, "answer", "timeout") == 0.0

    await model.choose([])
    await model.answer([])

    assert (_calls(metrics, "router", "ok"), _calls(metrics, "answer", "ok"), _calls(metrics, "extract", "ok")) == (
        1.0, 1.0, 0.0)
    assert metrics.registry.get_sample_value("chat_llm_call_seconds_count", {"call": "answer"}) == 1.0


@pytest.mark.parametrize("error, outcome", [
    (openai.APITimeoutError(request=httpx.Request("POST", "https://api.openai.com")), "timeout"),
    (_status_error(openai.RateLimitError, 429, {"error": {"code": "rate_limit_exceeded"}}), "rate_limited"),
    (_status_error(openai.RateLimitError, 429, {"code": "insufficient_quota"}), "quota"),
    (_status_error(openai.InternalServerError, 500), "error"),
    (openai.APIConnectionError(request=httpx.Request("POST", "https://api.openai.com")), "error"),
])
async def test_failed_calls_are_counted_by_outcome(error, outcome):
    model, metrics = _metered(_FakeCompletions(error=error))
    with pytest.raises(AiUnavailable):
        await model.answer([])
    assert _calls(metrics, "answer", outcome) == 1.0
    assert metrics.registry.get_sample_value("chat_llm_call_seconds_count", {"call": "answer"}) == 1.0

import asyncio
from types import SimpleNamespace

import httpx
import openai
import pytest

from app.core.models import AiUnavailable
from app.infra.llm import ChatModel


class _FakeCompletions:
    """AsyncOpenAI 의 chat.completions(gate 가 있으면 열릴 때까지 기다렸다 답함)"""

    def __init__(self, content="답", error=None):
        self.content = content
        self.error = error
        self.calls = []
        self.gate: asyncio.Event | None = None

    async def create(self, **kwargs):
        self.calls.append(kwargs)
        if self.gate is not None:
            await self.gate.wait()
        if self.error:
            raise self.error
        message = SimpleNamespace(content=self.content)
        return SimpleNamespace(choices=[SimpleNamespace(message=message)],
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


async def test_empty_content_is_empty_text():
    completion = await _model(_FakeCompletions(None)).answer([])
    assert completion.text == ""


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

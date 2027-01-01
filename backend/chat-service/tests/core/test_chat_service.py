import asyncio
import logging
from datetime import date, timedelta

import pytest

from app.core.analysis.trend import compute_trend
from app.core.answerer import Answerer
from app.core.chat_service import Answered, ChatService, Rejected
from app.core.messages import DISCLAIMER
from app.core.models import (
    AiUnavailable,
    Bar,
    CallLimitExceeded,
    ConversationNotFound,
    Dividend,
    MarketUnavailable,
    QuotaExceeded,
    Quote,
    StartLimitExceeded,
    StockCard,
    SymbolNotFound,
)
from app.core.router import Router
from app.core.tools.market import MarketTools
from tests.core.fakes import TODAY, FakeMarket, FakeModel, MemoryQuota, MemoryStats, MemoryStore, StubSkill


class Env:
    def __init__(self, choose='{"skill": "indicators"}', skill=None, reject_limit=20, start_limit=30, call_limit=150,
                 answer_seconds=25.0):
        self.market = FakeMarket()
        self.model = FakeModel(choose=choose)
        self.store = MemoryStore()
        self.quota = MemoryQuota(limit=5, reject_limit=reject_limit, start_limit=start_limit, call_limit=call_limit)
        self.skill = skill or StubSkill("indicators")
        self.stats = MemoryStats()
        self.service = ChatService(
            tools=MarketTools(self.market, today=lambda: TODAY),
            store=self.store,
            quota=self.quota,
            router=Router(self.model, [self.skill]),
            answerer=Answerer(self.model, history_turns=3),
            stats=self.stats,
            total_seconds=answer_seconds,
        )

    async def conversation_id(self, user_id="u1"):
        return (await self.service.start(user_id, "AAPL")).conversation.id


async def test_start_creates_conversation_without_using_quota():
    env = Env()
    result = await env.service.start("u1", " aapl ")

    assert result.conversation.symbol == "AAPL"
    assert result.conversation.name == "Apple Inc."
    assert result.remaining == 5
    assert env.model.chosen == [] and env.model.answered == []


async def test_start_counts_asked_symbol_once_per_conversation():
    env = Env()
    await env.service.start("u1", " aapl ")
    await env.service.start("u2", "AAPL")
    with pytest.raises(SymbolNotFound):
        await env.service.start("u1", "BRK/B")

    assert env.stats.counts == {("symbol", "AAPL"): 2}


async def test_start_still_works_when_counting_fails():
    env = Env()
    env.stats.error = RuntimeError("db down")
    result = await env.service.start("u1", "AAPL")

    assert result.conversation.symbol == "AAPL"


async def test_start_over_daily_cap_is_quota_exceeded_without_market_call():
    env = Env(start_limit=1)
    await env.service.start("u1", "AAPL")
    env.market.calls.clear()

    with pytest.raises(StartLimitExceeded):
        await env.service.start("u1", "AAPL")
    assert env.market.calls == []
    assert len(env.store.rows) == 1


@pytest.mark.parametrize("raw", ["애플", "BRK/B", "", "A" * 17])
async def test_start_rejects_bad_format_without_market_call(raw):
    env = Env()
    with pytest.raises(SymbolNotFound):
        await env.service.start("u1", raw)
    assert env.market.calls == []


@pytest.mark.parametrize("raw, symbol", [("brk-b", "BRK-B"), ("brk.b", "BRK-B"), ("^gspc", "^GSPC")])
async def test_start_accepts_dot_hyphen_caret_symbols(raw, symbol):
    env = Env()
    env.market.quotes[symbol] = Quote(name="Listed", price=1.0, as_of=TODAY, active=True)

    result = await env.service.start("u1", raw)

    assert result.conversation.symbol == symbol
    assert env.market.calls[0] == ("quote", symbol)


async def test_start_rejects_unknown_and_delisted():
    env = Env()
    env.market.quotes["OLD"] = Quote(name="Old Co.", price=1.0, as_of=TODAY, active=False)
    for symbol in ("ZZZZ", "OLD"):
        with pytest.raises(SymbolNotFound):
            await env.service.start("u1", symbol)


async def test_start_lets_unknown_listing_through_with_warning(caplog):
    env = Env()
    env.market.quotes["NEW"] = Quote(name=None, price=1.0, as_of=TODAY, active=None)
    with caplog.at_level(logging.WARNING):
        result = await env.service.start("u1", "NEW")
    assert result.conversation.symbol == "NEW"
    assert "symbol=NEW" in caplog.text


async def test_remaining_reads_quota_without_using_it():
    env = Env()
    env.quota.used["u1"] = 2
    assert await env.service.remaining("u1") == 3
    assert env.quota.used == {"u1": 2}


async def test_ask_answers_and_uses_one_slot():
    env = Env()
    conversation_id = await env.conversation_id()
    result = await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert result.outcome == Answered(text=f"상승 경향으로 해석될 수 있습니다.\n\n{DISCLAIMER}")
    assert result.remaining == 4
    assert (result.skill, result.llm_calls, result.tokens) == ("indicators", 2, 110)
    stored = (await env.store.load("u1", conversation_id)).turns
    assert [(t.question, t.answer, t.skill) for t in stored] == [
        ("RSI 어때?", "상승 경향으로 해석될 수 있습니다.", "indicators")]


async def test_follow_up_sees_previous_turn():
    env = Env()
    conversation_id = await env.conversation_id()
    await env.service.ask("u1", conversation_id, "RSI 어때?")
    await env.service.ask("u1", conversation_id, "왜?")

    assert env.model.chosen[1][1] == {"role": "user", "content": "RSI 어때?"}
    assert [m["content"] for m in env.model.answered[1][1:3]] == [
        "RSI 어때?", "상승 경향으로 해석될 수 있습니다."]


async def test_ask_unknown_or_other_users_conversation():
    env = Env()
    conversation_id = await env.conversation_id("u1")
    for user_id, cid in (("u1", "no-such-id"), ("u2", conversation_id)):
        with pytest.raises(ConversationNotFound):
            await env.service.ask(user_id, cid, "RSI 어때?")
    assert env.quota.used == {}


async def test_ask_without_quota_does_not_route():
    env = Env()
    conversation_id = await env.conversation_id()
    env.quota.used["u1"] = 5
    with pytest.raises(QuotaExceeded):
        await env.service.ask("u1", conversation_id, "RSI 어때?")
    assert env.model.chosen == []


async def test_ask_over_daily_model_calls_is_call_limit():
    env = Env()
    conversation_id = await env.conversation_id()
    env.quota.call_limit = 0
    with pytest.raises(CallLimitExceeded):
        await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert await env.quota.remaining("u1") == 5


async def test_rejection_returns_slot():
    env = Env(choose='{"skill": null, "reason": "other_symbol"}')
    conversation_id = await env.conversation_id()
    result = await env.service.ask("u1", conversation_id, "MSFT 는?")

    assert result.outcome == Rejected(
        reason="other_symbol",
        text="이 대화는 AAPL 전용입니다. 다른 종목은 '종목 바꾸기'로 새로 시작해 주세요.")
    assert result.remaining == 5
    assert (result.skill, result.llm_calls) == (None, 1)
    assert (await env.store.load("u1", conversation_id)).turns == ()


async def test_rejections_over_cap_use_quota():
    env = Env(choose='{"skill": null, "reason": "off_topic"}', reject_limit=1)
    conversation_id = await env.conversation_id()
    first = await env.service.ask("u1", conversation_id, "날씨?")
    second = await env.service.ask("u1", conversation_id, "날씨?")
    assert (first.remaining, second.remaining) == (5, 4)


async def test_insufficient_data_is_rejection():
    env = Env(skill=StubSkill("indicators", evidence=None))
    conversation_id = await env.conversation_id()
    result = await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert result.outcome.reason == "insufficient_data"
    assert "AAPL" not in result.outcome.text
    assert result.skill == "indicators"
    assert result.remaining == 5


async def test_insufficient_data_is_not_counted_as_rejection():
    env = Env(skill=StubSkill("indicators", evidence=None), reject_limit=1)
    conversation_id = await env.conversation_id()
    for _ in range(3):
        result = await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert result.remaining == 5
    assert env.quota.rejects == {}


async def test_daily_model_call_cap_stops_before_router_and_returns_slot():
    env = Env(skill=StubSkill("indicators", evidence=None), call_limit=2)
    conversation_id = await env.conversation_id()
    for _ in range(2):
        await env.service.ask("u1", conversation_id, "RSI 어때?")
    with pytest.raises(QuotaExceeded):
        await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert len(env.model.chosen) == 2
    assert await env.quota.remaining("u1") == 5


@pytest.mark.parametrize("fail", ["router", "market", "answer", "store"])
async def test_failures_return_slot_and_store_nothing(fail):
    env = Env()
    conversation_id = await env.conversation_id()
    if fail == "router":
        env.model.choose_error = AiUnavailable("timeout")
    elif fail == "market":
        env.skill.gather = _raise(MarketUnavailable("down"))
    elif fail == "answer":
        env.model.answer_error = AiUnavailable("timeout")
    else:
        env.store.append_error = RuntimeError("redis down")

    with pytest.raises((AiUnavailable, MarketUnavailable, RuntimeError)):
        await env.service.ask("u1", conversation_id, "RSI 어때?")
    assert await env.quota.remaining("u1") == 5
    assert (await env.store.load("u1", conversation_id)).turns == ()


async def test_remaining_lookup_failure_after_answer_still_gives_answer():
    env = Env()
    conversation_id = await env.conversation_id()
    env.quota.remaining_error = ConnectionError("redis down")
    result = await env.service.ask("u1", conversation_id, "RSI 어때?")

    assert isinstance(result.outcome, Answered) and result.remaining == 0
    assert env.quota.used["u1"] == 1


async def test_cancelled_answer_returns_slot():
    env = Env()
    conversation_id = await env.conversation_id()
    env.model.answer_error = asyncio.CancelledError()

    with pytest.raises(asyncio.CancelledError):
        await env.service.ask("u1", conversation_id, "RSI 어때?")
    assert await env.quota.remaining("u1") == 5


async def test_slow_answer_over_total_time_returns_slot():
    env = Env(answer_seconds=0.02)
    conversation_id = await env.conversation_id()

    async def slow(symbol, tools):
        await asyncio.sleep(5)

    env.skill.gather = slow

    with pytest.raises(AiUnavailable):
        await env.service.ask("u1", conversation_id, "RSI 어때?")
    assert await env.quota.remaining("u1") == 5
    assert env.model.answered == []


async def test_reject_count_failure_returns_slot():
    env = Env(choose='{"skill": null, "reason": "other_symbol"}')
    conversation_id = await env.conversation_id()
    env.quota.reject_error = RuntimeError("redis down")

    with pytest.raises(RuntimeError):
        await env.service.ask("u1", conversation_id, "MSFT 는?")
    assert await env.quota.remaining("u1") == 5


def _raise(error):
    async def gather(symbol, tools):
        raise error
    return gather


def test_rejections_cover_advice_and_prediction():
    from app.core.messages import REJECTIONS

    assert {"advice", "prediction", "off_topic", "other_symbol", "insufficient_data"} <= set(REJECTIONS)
    assert "금리" in REJECTIONS["off_topic"]


def _bar(day, low, high, close):
    return Bar(date=day, open=close, high=high, low=low, close=close, adj_close=None, volume=1.0)


def _year_bars(first, last):
    """오늘까지 253개 일봉(마지막만 last, 나머지는 first)"""
    days = [TODAY - timedelta(days=round(i * 365 / 252)) for i in range(252, -1, -1)]
    return [_bar(day, 99, 121, last if day == TODAY else first) for day in days]


async def test_start_returns_card_without_quota():
    env = Env()
    env.market.quotes["AAPL"] = Quote(name="Apple Inc.", price=120.0, as_of=TODAY, active=True)
    env.market.bar_rows["AAPL"] = _year_bars(first=100, last=120)
    env.market.dividend_rows["AAPL"] = [Dividend(ex_date=date(2026, 2, 9), amount=1.2, currency="USD"),
                                        Dividend(ex_date=date(2026, 8, 10), amount=1.2, currency="USD")]

    result = await env.service.start("u1", "AAPL")

    assert result.card == StockCard(price=120.0, change_1y=20.0, low_52w=99.0, high_52w=121.0, dividend_yield=2.0)
    assert result.remaining == 5 and env.model.chosen == []


async def test_card_year_values_are_the_same_as_trend_answer():
    env = Env()
    # 252거래일 앞 일봉보다 이른 날에 더 낮은 종가 · 더 넓은 범위가 있음
    earlier = [_bar(TODAY - timedelta(days=366 + i), 10, 500, 50) for i in range(20, 0, -1)]
    env.market.bar_rows["AAPL"] = earlier + _year_bars(first=100, last=120)
    trend = compute_trend(env.market.bar_rows["AAPL"])
    result = await env.service.start("u1", "AAPL")

    assert result.card.change_1y == round(trend.returns[-1].price, 2) == 20.0
    assert (result.card.low_52w, result.card.high_52w) == (trend.year_range.low, trend.year_range.high) == (99, 121)


async def test_card_of_recent_listing_has_no_year_change():
    env = Env()
    env.market.bar_rows["AAPL"] = [_bar(date(2026, 8, 17), 95, 105, 100), _bar(date(2026, 10, 15), 110, 121, 119)]
    result = await env.service.start("u1", "AAPL")

    assert result.card.change_1y is None
    assert (result.card.low_52w, result.card.high_52w) == (95, 121)


async def test_card_yield_is_the_same_as_dividend_answer():
    env = Env()
    env.market.quotes["AAPL"] = Quote(name="Apple Inc.", price=100.0, as_of=TODAY, active=True)
    # 분기 배당인데 최근 365일에 배당락일이 다섯 번
    days = [date(2025, 1, 20), date(2025, 4, 20), date(2025, 7, 20), date(2025, 10, 18), date(2026, 1, 18),
            date(2026, 4, 18), date(2026, 7, 18), date(2026, 10, 15)]
    env.market.dividend_rows["AAPL"] = [Dividend(ex_date=day, amount=0.5, currency="USD") for day in days]
    result = await env.service.start("u1", "AAPL")

    assert result.card.dividend_yield == 2.0


async def test_card_without_dividends_has_no_yield():
    env = Env()
    result = await env.service.start("u1", "AAPL")

    assert result.card.dividend_yield is None and result.card.change_1y is not None


async def test_card_parts_are_empty_when_bars_and_dividends_fail():
    env = Env()

    async def failing(symbol, start, end):
        raise MarketUnavailable(symbol)

    env.market.bars = failing
    env.market.dividends = failing
    result = await env.service.start("u1", "AAPL")

    assert result.card == StockCard(price=109.43, change_1y=None, low_52w=None, high_52w=None, dividend_yield=None)
    assert result.conversation.symbol == "AAPL"

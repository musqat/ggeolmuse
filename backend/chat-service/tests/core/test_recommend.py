import asyncio
import json
from datetime import date

import pytest

from app.core.models import AiUnavailable, DialogNotFound, QuotaExceeded, Quote, RecommendDialog, StartLimitExceeded
from app.core.recommend import (
    ASK_MODE,
    ASK_MORE_SYMBOL,
    ASK_START,
    ASK_SYMBOL,
    BEYOND,
    MAX_CALLS,
    MAX_SYMBOLS,
    NO_SYMBOL,
    REJECTED,
    Recommendation,
    Recommender,
    RecommendService,
)
from app.core.tools.market import MarketTools
from tests.core.fakes import TODAY, FakeMarket, FakeModel, MemoryDialogs, MemoryQuota, MemoryStats

EMPTY = RecommendDialog(id="d", user_id="u1")


def _model(**fields) -> FakeModel:
    model = FakeModel()
    model.extract_text = json.dumps(fields, ensure_ascii=False)
    return model


async def _recommend(**fields) -> Recommendation | None:
    recommendation, _ = await Recommender(_model(**fields), today=lambda: TODAY).recommend("요청", EMPTY)
    return recommendation


async def test_reads_mode_symbols_period_amount_and_note():
    recommendation = await _recommend(mode="DCA", symbols=["aapl"], start_date="2021-10-16", end_date="2026-10-16",
                                      amount=1_000_000, note="분기마다 비중 조절은 없어 적립식으로")

    assert recommendation == Recommendation(
        mode="DCA", symbols=("AAPL",), start=date(2021, 10, 16), end=date(2026, 10, 16), amount=1_000_000.0,
        note="분기마다 비중 조절은 없어 적립식으로", beyond="OTHER")


async def test_values_without_mode_are_kept_for_the_dialog():
    recommendation = await _recommend(mode=None, symbols=["tsla"])

    assert recommendation == Recommendation(mode=None, symbols=("TSLA",), start=None, end=None, amount=None, note=None)


@pytest.mark.parametrize("fields, expected", [
    ({"symbols": ["AAPL", "BRK/B", "애플", "msft"]}, ("AAPL", "MSFT")),
    ({"symbols": ["^GSPC", "SPY"]}, ("SPY",)),
    ({"symbols": ["brk.b", "BRK-B"]}, ("BRK-B",)),
    ({"amount": -5}, None),
    ({"amount": "백만"}, None),
    ({"start_date": "2026-10-10", "end_date": "2025-01-01"}, (None, None)),
    ({"start_date": "2025-01-01", "end_date": "2030-01-01"}, (date(2025, 1, 1), TODAY)),
    ({"start_date": "01/02/2025"}, (None, None)),
])
async def test_bad_values_are_dropped_or_bounded(fields, expected):
    recommendation = await _recommend(mode="SIMPLE", **fields)

    if "symbols" in fields:
        assert recommendation.symbols == expected
    elif "amount" in fields:
        assert recommendation.amount == expected
    else:
        assert (recommendation.start, recommendation.end) == expected


@pytest.mark.parametrize("text", ['{"mode": null}', '{"mode": "LEVERAGE"}', '{"mode": ["DCA"]}',
                                  '{"mode": {"name": "DCA"}}', "모르겠어요", "[]"])
async def test_nothing_usable_is_none(text):
    model = FakeModel()
    model.extract_text = text
    recommendation, tokens = await Recommender(model, today=lambda: TODAY).recommend("날씨 어때?", EMPTY)

    assert recommendation is None
    assert tokens == 10


@pytest.mark.parametrize("note, beyond, expected", [
    ("RSI 30 아래 조건은 없어", "INDICATOR", "INDICATOR"),
    ("손절 조건은 없어", "stop", "OTHER"),
    ("뭔가 안 됨", None, "OTHER"),
    (None, "INDICATOR", None),
])
async def test_beyond_is_one_of_fixed_kinds_only_with_note(note, beyond, expected):
    recommendation = await _recommend(mode="CONDITIONAL_PURCHASE", note=note, beyond=beyond)

    assert recommendation.beyond == expected


async def test_note_is_one_short_line():
    recommendation = await _recommend(mode="SIMPLE", note="안 되는 것\n더")

    assert recommendation.note == "안 되는 것 더"


async def test_prompt_has_today_modes_filled_values_and_last_ask():
    model = _model(mode="SIMPLE")
    dialog = RecommendDialog(id="d", user_id="u1", mode="CONDITIONAL_PURCHASE", symbols=("TSLA",), last_ask=ASK_SYMBOL)
    await Recommender(model, today=lambda: TODAY).recommend("테슬라", dialog)

    system, user = model.extracted[0]
    assert system["role"] == "system" and "2026-10-16" in system["content"]
    assert all(mode in system["content"] for mode in ("SIMPLE", "DCA", "PORTFOLIO", "STRATEGY_COMPARISON"))
    assert "CONDITIONAL_PURCHASE" in system["content"] and "TSLA" in system["content"] and ASK_SYMBOL in system["content"]
    assert user == {"role": "user", "content": "테슬라"}
    assert "summary" not in system["content"]
    assert all(kind in system["content"] for kind in BEYOND)


class Env:
    def __init__(self, limit: int = 5, call_limit: int = 150):
        self.model = FakeModel()
        self.quota = MemoryQuota(limit=limit, call_limit=call_limit)
        self.stats = MemoryStats()
        self.dialogs = MemoryDialogs()
        self.market = FakeMarket()
        for code in ("AAPL", "TSLA", "MSFT", "NVDA", "KO"):
            self.market.quotes[code] = Quote(name=code, price=100.0, as_of=TODAY, active=True)
        self.service = RecommendService(Recommender(self.model, today=lambda: TODAY), self.quota, self.stats,
                                        self.dialogs, MarketTools(self.market, today=lambda: TODAY))

    async def reply(self, dialog_id: str, **fields):
        self.model.extract_text = json.dumps(fields, ensure_ascii=False)
        return await self.service.reply("u1", dialog_id, "말")


async def test_start_with_symbol_asks_strategy():
    env = Env()
    step = await env.service.start("u1", "tsla")

    assert step.ask == ASK_START and step.remaining == 5
    assert env.dialogs.rows[("u1", step.dialog_id)].symbols == ("TSLA",)


async def test_start_ignores_bad_symbol_and_counts_start():
    env = Env()
    step = await env.service.start("u1", "BRK/B")

    assert env.dialogs.rows[("u1", step.dialog_id)].symbols == ()
    assert env.quota.starts["u1"] == 1


async def test_start_leaves_index_symbol_empty():
    env = Env()
    step = await env.service.start("u1", "^GSPC")

    assert env.dialogs.rows[("u1", step.dialog_id)].symbols == ()


@pytest.mark.parametrize("quote", [None, Quote(name="상장폐지", price=1.0, as_of=TODAY, active=False)])
async def test_unknown_symbol_is_asked_again_without_quota(quote):
    env = Env()
    if quote:
        env.market.quotes["ZZZZ"] = quote
    start = await env.service.start("u1", None)
    asked = await env.reply(start.dialog_id, mode="DCA", symbols=["ZZZZ"])
    done = await env.reply(start.dialog_id, symbols=["TSLA"])

    assert asked.recommendation is None and "ZZZZ" in asked.ask and asked.remaining == 5
    assert done.recommendation.symbols == ("TSLA",) and done.remaining == 4


async def test_unknown_symbol_among_many_leaves_the_known_ones():
    env = Env()
    start = await env.service.start("u1", None)
    asked = await env.reply(start.dialog_id, mode="PORTFOLIO", symbols=["AAPL", "ZZZZ", "MSFT"])
    done = await env.reply(start.dialog_id)

    assert "ZZZZ" in asked.ask and "AAPL" not in asked.ask.split("종목")[0]
    assert done.recommendation.symbols == ("AAPL", "MSFT")


async def test_market_failure_does_not_stop_recommendation():
    env = Env()
    env.market.failing = {"TSLA"}
    start = await env.service.start("u1", "TSLA")

    assert (await env.reply(start.dialog_id, mode="SIMPLE")).recommendation.symbols == ("TSLA",)


@pytest.mark.parametrize("second, expected", [
    ({"end_date": "2020-01-01"}, (None, date(2020, 1, 1))),
    ({"end_date": "2025-01-01"}, (date(2023, 1, 1), date(2025, 1, 1))),
])
async def test_period_said_later_replaces_the_one_it_contradicts(second, expected):
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, mode="DCA", start_date="2023-01-01")
    step = await env.reply(start.dialog_id, symbols=["AAPL"], **second)

    assert (step.recommendation.start, step.recommendation.end) == expected


async def test_start_over_daily_cap_is_quota_exceeded():
    env = Env()
    env.quota.start_limit = 0
    with pytest.raises(StartLimitExceeded):
        await env.service.start("u1", None)


async def test_missing_symbol_is_asked_without_quota():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="CONDITIONAL_PURCHASE")

    assert step.ask == ASK_SYMBOL and step.recommendation is None and step.remaining == 5


async def test_symbol_answer_completes_with_one_slot():
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, mode="CONDITIONAL_PURCHASE")
    step = await env.reply(start.dialog_id, symbols=["TSLA"])

    assert step.ask is None and step.recommendation.mode == "CONDITIONAL_PURCHASE"
    assert step.recommendation.symbols == ("TSLA",) and step.remaining == 4
    assert env.stats.counts == {("mode", "CONDITIONAL_PURCHASE"): 1}
    assert env.dialogs.rows == {}


async def test_beyond_kind_is_kept_across_turns():
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, mode="CONDITIONAL_PURCHASE", note="RSI 조건은 없어", beyond="INDICATOR")
    step = await env.reply(start.dialog_id, symbols=["TSLA"])

    assert step.recommendation.beyond == "INDICATOR"
    assert env.stats.counts == {("mode", "CONDITIONAL_PURCHASE"): 1, ("beyond", "INDICATOR"): 1}


async def test_full_request_completes_at_once():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="DCA", symbols=["AAPL"], amount=1_000_000)

    assert step.recommendation.amount == 1_000_000.0 and step.remaining == 4


async def test_many_symbol_mode_asks_for_second():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="PORTFOLIO", symbols=["AAPL"])

    assert step.ask == ASK_MORE_SYMBOL


async def test_many_symbol_mode_adds_new_symbols_up_to_cap():
    env = Env()
    start = await env.service.start("u1", None)
    for i in range(MAX_SYMBOLS + 3):
        env.market.quotes[f"S{i}"] = Quote(name=None, price=1.0, as_of=TODAY, active=True)
    await env.reply(start.dialog_id, mode="SYMBOL_COMPARISON", symbols=["AAPL"])
    step = await env.reply(start.dialog_id, symbols=["aapl"] + [f"S{i}" for i in range(MAX_SYMBOLS + 3)])

    assert step.recommendation.symbols == ("AAPL",) + tuple(f"S{i}" for i in range(MAX_SYMBOLS - 1))


async def test_single_symbol_mode_keeps_first_and_does_not_ask():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="SIMPLE", symbols=["AAPL", "TSLA"])

    assert step.recommendation.symbols == ("AAPL",)


async def test_mode_change_keeps_filled_values():
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, mode="SIMPLE", start_date="2020-01-01")
    step = await env.reply(start.dialog_id, mode="DCA")

    assert step.ask == ASK_SYMBOL
    dialog = env.dialogs.rows[("u1", start.dialog_id)]
    assert (dialog.mode, dialog.start) == ("DCA", date(2020, 1, 1))


async def test_no_mode_asks_mode():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, symbols=["AAPL"])

    assert step.ask == ASK_MODE


async def test_unrelated_four_times_ends_rejected_without_quota():
    env = Env()
    start = await env.service.start("u1", None)
    asks = [await env.reply(start.dialog_id, mode=None) for _ in range(3)]
    last = await env.reply(start.dialog_id, mode=None)

    assert [step.ask for step in asks] == [ASK_MODE] * 3
    assert last.rejected == REJECTED and last.ask is None and last.remaining == 5
    assert env.dialogs.rows == {} and env.stats.counts == {}


async def test_no_symbol_after_three_asks_ends_without_quota():
    env = Env()
    start = await env.service.start("u1", None)
    steps = [await env.reply(start.dialog_id, mode="DCA") for _ in range(4)]

    assert [step.ask for step in steps[:3]] == [ASK_SYMBOL] * 3
    assert steps[3].recommendation is None and steps[3].rejected == NO_SYMBOL
    assert steps[3].remaining == 5
    assert env.dialogs.rows == {} and env.stats.counts == {}


async def test_one_symbol_in_many_symbol_mode_after_three_asks_ends_without_quota():
    env = Env()
    start = await env.service.start("u1", None)
    steps = [await env.reply(start.dialog_id, mode="PORTFOLIO", symbols=["AAPL"]) for _ in range(4)]

    assert steps[3].recommendation is None and steps[3].rejected == NO_SYMBOL and steps[3].remaining == 5


async def test_completion_without_quota_keeps_dialog():
    env = Env()
    env.quota.used["u1"] = 5
    start = await env.service.start("u1", None)
    with pytest.raises(QuotaExceeded):
        await env.reply(start.dialog_id, mode="DCA", symbols=["AAPL"])

    assert ("u1", start.dialog_id) in env.dialogs.rows


async def test_unknown_dialog_is_not_found():
    with pytest.raises(DialogNotFound):
        await Env().service.reply("u1", "00000000-0000-4000-8000-000000000000", "말")


async def test_model_failure_keeps_dialog_and_quota():
    env = Env()
    start = await env.service.start("u1", None)
    env.model.extract_error = AiUnavailable("timeout")
    with pytest.raises(AiUnavailable):
        await env.service.reply("u1", start.dialog_id, "말")

    assert await env.quota.remaining("u1") == 5 and ("u1", start.dialog_id) in env.dialogs.rows


async def test_model_failures_do_not_use_up_dialog_calls():
    env = Env()
    start = await env.service.start("u1", None)
    env.model.extract_error = AiUnavailable("timeout")
    for _ in range(MAX_CALLS + 1):
        with pytest.raises(AiUnavailable):
            await env.service.reply("u1", start.dialog_id, "말")
    env.model.extract_error = None

    assert (await env.reply(start.dialog_id, mode="SIMPLE", symbols=["AAPL"])).recommendation.mode == "SIMPLE"


async def test_recording_failure_still_completes():
    env = Env()
    env.stats.error = RuntimeError("db down")
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="SIMPLE", symbols=["AAPL"])

    assert step.recommendation.mode == "SIMPLE"


async def test_full_dialog_without_quota_stops_calling_model_at_cap():
    env = Env()
    env.quota.used["u1"] = 5
    start = await env.service.start("u1", None)
    for _ in range(MAX_CALLS + 1):
        with pytest.raises(QuotaExceeded):
            await env.reply(start.dialog_id, mode="DCA", symbols=["AAPL"])
    with pytest.raises(DialogNotFound):
        await env.reply(start.dialog_id, mode="DCA", symbols=["AAPL"])

    assert len(env.model.extracted) == MAX_CALLS
    assert env.dialogs.rows == {}


async def test_concurrent_replies_stay_under_dialog_cap():
    env = Env()
    start = await env.service.start("u1", None)
    env.model.extract_text = json.dumps({"mode": "DCA"})
    await asyncio.gather(*(env.service.reply("u1", start.dialog_id, "말") for _ in range(8)),
                         return_exceptions=True)

    assert len(env.model.extracted) <= MAX_CALLS


async def test_daily_model_call_cap_stops_before_model():
    env = Env(call_limit=1)
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, mode="DCA")
    with pytest.raises(QuotaExceeded):
        await env.reply(start.dialog_id, symbols=["AAPL"])

    assert len(env.model.extracted) == 1


async def test_remaining_lookup_failure_still_gives_recommendation():
    env = Env()
    start = await env.service.start("u1", None)
    env.quota.remaining_error = ConnectionError("redis down")
    step = await env.reply(start.dialog_id, mode="SIMPLE", symbols=["AAPL"])

    assert step.recommendation.mode == "SIMPLE" and step.remaining == 0


@pytest.mark.parametrize("options, expected", [
    ({"shortWindow": 20, "longWindow": 60, "stopLossRate": 0.1}, {"shortWindow": 20, "longWindow": 60, "stopLossRate": 0.1}),
    ({"shortWindow": 60, "longWindow": 20}, {}),
    ({"shortWindow": 1, "longWindow": 300}, {}),
    ({"shortWindow": 20.5, "longWindow": 60}, {}),
    ({"stopLossRate": 1.0, "takeProfitRate": 0.3, "dropPercentage": 0}, {"takeProfitRate": 0.3}),
    ({"takeProfitRate": 11, "dropPercentage": 0.05, "leverage": 3}, {"dropPercentage": 0.05}),
    ("손절 10%", {}),
])
async def test_options_keep_only_known_keys_within_engine_bounds(options, expected):
    recommendation = await _recommend(mode="MA_CROSS", symbols=["AAPL"], options=options)

    assert dict(recommendation.options) == expected


async def test_options_are_kept_across_turns_and_filtered_by_final_mode():
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, options={"shortWindow": 20, "longWindow": 60, "stopLossRate": 0.1, "dropPercentage": 0.1})
    step = await env.reply(start.dialog_id, mode="MA_CROSS", symbols=["AAPL"])

    assert dict(step.recommendation.options) == {"shortWindow": 20, "longWindow": 60}
    assert dict(step.recommendation.dropped) == {"stopLossRate": 0.1, "dropPercentage": 0.1}


@pytest.mark.parametrize("direction, expected", [("RISE", "RISE"), ("DROP", "DROP"), ("UP", None), (None, None)])
async def test_reads_condition_direction_only_drop_or_rise(direction, expected):
    recommendation = await _recommend(mode="CONDITIONAL_PURCHASE", symbols=["AAPL"], direction=direction)

    assert recommendation.direction == expected


async def test_direction_is_kept_across_turns_for_conditional_purchase_only():
    env = Env()
    start = await env.service.start("u1", None)
    await env.reply(start.dialog_id, direction="RISE", options={"dropPercentage": 0.05})
    rise = await env.reply(start.dialog_id, mode="CONDITIONAL_PURCHASE", symbols=["AAPL"])
    other = await env.service.start("u1", None)
    dca = await env.reply(other.dialog_id, mode="DCA", symbols=["AAPL"], direction="RISE")

    assert rise.recommendation.direction == "RISE"
    assert dict(rise.recommendation.options) == {"dropPercentage": 0.05}
    assert dca.recommendation.direction is None


@pytest.mark.parametrize("mode, kept", [("MA_CROSS", {"shortWindow": 20, "longWindow": 60}), ("MA_BAND", {"bandWindow": 20})])
async def test_moving_average_modes_return_stop_and_take_profit_as_dropped(mode, kept):
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode=mode, symbols=["AAPL"],
                           options={**kept, "stopLossRate": 0.1, "takeProfitRate": 0.2})

    assert dict(step.recommendation.options) == kept
    assert dict(step.recommendation.dropped) == {"stopLossRate": 0.1, "takeProfitRate": 0.2}


async def test_options_the_mode_lacks_are_returned_as_dropped():
    env = Env()
    start = await env.service.start("u1", None)
    step = await env.reply(start.dialog_id, mode="SIMPLE", symbols=["AAPL"],
                           options={"stopLossRate": 0.1, "takeProfitRate": 0.2})

    assert step.recommendation.options == ()
    assert dict(step.recommendation.dropped) == {"stopLossRate": 0.1, "takeProfitRate": 0.2}


async def test_prompt_lists_option_keys():
    model = _model(mode=None)
    messages = Recommender(model, today=lambda: TODAY).messages("요청", EMPTY)

    for key in ("shortWindow", "longWindow", "bandWindow", "stopLossRate", "takeProfitRate", "dropPercentage",
                "direction"):
        assert key in messages[0]["content"]

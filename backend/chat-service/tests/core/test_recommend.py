import json
from datetime import date

import pytest

from app.core.models import AiUnavailable, QuotaExceeded
from app.core.recommend import MAX_SYMBOLS, MODES, Recommendation, Recommender, RecommendService
from tests.core.fakes import TODAY, FakeModel, MemoryQuota, MemoryWishes


def _model(**fields) -> FakeModel:
    model = FakeModel()
    model.extract_text = json.dumps(fields, ensure_ascii=False)
    return model


async def _recommend(**fields) -> Recommendation | None:
    recommendation, _ = await Recommender(_model(**fields), today=lambda: TODAY).recommend("요청")
    return recommendation


async def test_reads_mode_symbols_period_amount_note_and_summary():
    recommendation = await _recommend(mode="DCA", symbols=["aapl"], start_date="2021-10-16", end_date="2026-10-16",
                                      amount=1_000_000, note="분기마다 비중 조절은 없어 적립식으로")

    assert recommendation == Recommendation(
        mode="DCA", symbols=("AAPL",), start=date(2021, 10, 16), end=date(2026, 10, 16), amount=1_000_000.0,
        note="분기마다 비중 조절은 없어 적립식으로", summary=MODES["DCA"] + " · 지금 모드로 안 되는 요청")


async def test_missing_values_stay_empty_for_screen_defaults():
    recommendation = await _recommend(mode="SIMPLE", symbols=[], start_date=None, end_date=None, amount=None,
                                      note=None, summary="한 번에 사서 들고 있기")

    assert (recommendation.symbols, recommendation.start, recommendation.end, recommendation.amount,
            recommendation.note) == ((), None, None, None, None)


@pytest.mark.parametrize("fields, expected", [
    ({"symbols": ["AAPL", "BRK/B", "애플", "msft"]}, ("AAPL",)),
    ({"amount": -5}, None),
    ({"amount": "백만"}, None),
    ({"start_date": "2026-10-10", "end_date": "2025-01-01"}, (None, None)),
    ({"start_date": "2025-01-01", "end_date": "2030-01-01"}, (date(2025, 1, 1), TODAY)),
    ({"start_date": "01/02/2025"}, (None, None)),
])
async def test_bad_values_are_dropped_or_bounded(fields, expected):
    recommendation = await _recommend(mode="SIMPLE", summary="요약", **fields)

    if "symbols" in fields:
        assert recommendation.symbols == expected
    elif "amount" in fields:
        assert recommendation.amount == expected
    else:
        assert (recommendation.start, recommendation.end) == expected


async def test_single_symbol_mode_keeps_first_and_many_symbol_mode_keeps_up_to_cap():
    many = [f"S{i}" for i in range(MAX_SYMBOLS + 3)]

    single = await _recommend(mode="MA_CROSS", symbols=many, summary="교차")
    portfolio = await _recommend(mode="PORTFOLIO", symbols=many, summary="여러 종목")

    assert single.symbols == ("S0",)
    assert portfolio.symbols == tuple(many[:MAX_SYMBOLS])


@pytest.mark.parametrize("text", ['{"mode": null}', '{"mode": "LEVERAGE"}', "모르겠어요", "[]"])
async def test_not_a_backtest_request_is_none(text):
    model = FakeModel()
    model.extract_text = text
    recommendation, tokens = await Recommender(model, today=lambda: TODAY).recommend("날씨 어때?")

    assert recommendation is None
    assert tokens == 10


async def test_note_is_one_short_line():
    recommendation = await _recommend(mode="SIMPLE", note="안 되는 것\n더")

    assert recommendation.note == "안 되는 것 더"


async def test_summary_is_mode_shape_without_model_words():
    named = await _recommend(mode="DCA", symbols=["AAPL"], summary="애플 적립식 투자 성과")
    beyond = await _recommend(mode="CONDITIONAL_PURCHASE", note="RSI 조건은 없어 하락 매수로", summary="김철수의 RSI 전략")

    assert named.summary == MODES["DCA"]
    assert beyond.summary == MODES["CONDITIONAL_PURCHASE"] + " · 지금 모드로 안 되는 요청"


async def test_prompt_has_today_modes_and_question_as_user_message():
    model = _model(mode="SIMPLE", summary="요약")
    await Recommender(model, today=lambda: TODAY).recommend("애플 5년 적립식")

    system, user = model.extracted[0]
    assert system["role"] == "system" and "2026-10-16" in system["content"]
    assert all(mode in system["content"] for mode in ("SIMPLE", "DCA", "PORTFOLIO", "STRATEGY_COMPARISON"))
    assert user == {"role": "user", "content": "애플 5년 적립식"}
    assert "summary" not in system["content"]


def _service(model, quota=None, wishes=None):
    return RecommendService(Recommender(model, today=lambda: TODAY), quota or MemoryQuota(limit=5),
                            wishes if wishes is not None else MemoryWishes())


async def test_recommendation_uses_one_slot():
    result = await _service(_model(mode="SIMPLE", summary="요약")).recommend("u1", "애플 한 번에")

    assert result.recommendation.mode == "SIMPLE"
    assert (result.rejected, result.remaining) == (None, 4)


async def test_not_a_backtest_request_is_rejected_and_returns_slot():
    model = FakeModel()
    model.extract_text = '{"mode": null}'
    result = await _service(model).recommend("u1", "날씨 어때?")

    assert result.recommendation is None
    assert "전략" in result.rejected
    assert result.remaining == 5


async def test_failure_returns_slot():
    model = FakeModel()
    model.extract_error = AiUnavailable("timeout")
    quota = MemoryQuota(limit=5)
    with pytest.raises(AiUnavailable):
        await _service(model, quota).recommend("u1", "애플")
    assert await quota.remaining("u1") == 5


async def test_without_quota_is_quota_exceeded():
    quota = MemoryQuota(limit=5)
    quota.used["u1"] = 5
    with pytest.raises(QuotaExceeded):
        await _service(_model(mode="SIMPLE", summary="요약"), quota).recommend("u1", "애플")


async def test_recommendation_records_summary_only():
    wishes = MemoryWishes()
    await _service(_model(mode="DCA", symbols=["AAPL"], amount=1_000_000, summary="매달 적립식"),
                   wishes=wishes).recommend("u1", "애플 매달 100만 원")
    rejecting = FakeModel()
    rejecting.extract_text = '{"mode": null}'
    await _service(rejecting, wishes=wishes).recommend("u1", "날씨 어때?")

    assert wishes.counts == {MODES["DCA"]: 1}


async def test_recording_failure_still_answers():
    wishes = MemoryWishes()
    wishes.error = RuntimeError("redis down")
    result = await _service(_model(mode="SIMPLE", summary="요약"), wishes=wishes).recommend("u1", "애플")

    assert result.recommendation.mode == "SIMPLE"

import asyncio
from dataclasses import replace
from datetime import date, timedelta

import pytest

from app.core.models import Dividend, MarketUnavailable, Quote
from app.core.skills import build_skills
from app.core.skills.dividend import DividendSkill
from app.core.skills.indicators import IndicatorsSkill
from app.core.skills.market import MarketSkill
from app.core.skills.overview import OverviewSkill
from app.core.skills.trend import TrendSkill
from app.core.tools.market import MarketTools
from tests.core.fakes import TODAY, FakeMarket, line_bars, make_bars


def _tools(market):
    return MarketTools(market, today=lambda: TODAY)


async def test_indicators_skill_reads_lookback_days():
    market = FakeMarket()
    evidence = await IndicatorsSkill(lookback_days=400).gather("AAPL", _tools(market))

    assert market.calls == [("bars", "AAPL", TODAY - timedelta(days=400), TODAY)]
    assert evidence.as_of == make_bars()[-1].date
    assert evidence.lines[0].startswith("기준일 ")


async def test_indicators_skill_without_bars_is_none():
    market = FakeMarket()
    market.bar_rows["AAPL"] = []
    assert await IndicatorsSkill(lookback_days=400).gather("AAPL", _tools(market)) is None


async def test_trend_skill_lists_returns():
    market = FakeMarket()
    market.bar_rows["AAPL"] = line_bars([100.0] * 253 + [110.0])
    evidence = await TrendSkill(lookback_days=400).gather("AAPL", _tools(market))

    text = "\n".join(evidence.lines)
    assert "1년 +10.0% / +10.0%" in text
    assert "52주 최고 111.00" in text
    assert "변동성" in text


async def test_trend_skill_marks_values_it_cannot_compute():
    market = FakeMarket()
    bars = line_bars([100.0] * 253 + [110.0])
    bars = [replace(b, adj_close=None) for b in bars[:-1]] + bars[-1:]
    bars[-100] = replace(bars[-100], low=0.0)  # 워런트처럼 저가 0
    market.bar_rows["AAPL"] = bars
    evidence = await TrendSkill(lookback_days=400).gather("AAPL", _tools(market))

    text = "\n".join(evidence.lines)
    assert "1년 +10.0% / —" in text
    assert "최저 0.00(지금 —)" in text


async def test_trend_skill_names_missing_values():
    market = FakeMarket()
    market.bar_rows["AAPL"] = line_bars([100.0] * 30)
    evidence = await TrendSkill(lookback_days=400).gather("AAPL", _tools(market))
    assert evidence.lines[-1] == (
        "계산 못 한 값: 3달 수익률, 6달 수익률, 1년 수익률, 52주 범위, 1년 최대 낙폭, 변동성 (데이터 30거래일)")


async def test_dividend_skill_without_quote_is_none():
    market = FakeMarket()
    market.quotes.clear()
    assert await DividendSkill(lookback_years=3).gather("AAPL", _tools(market)) is None


async def test_dividend_skill_without_dividends():
    evidence = await DividendSkill(lookback_years=3).gather("AAPL", _tools(FakeMarket()))
    assert evidence.lines[-1] == "최근 3년 배당 기록 없음"


async def test_dividend_skill_lists_year_total_and_yield():
    market = FakeMarket()
    market.quotes["AAPL"] = Quote(name="Apple Inc.", price=104.0, as_of=TODAY, active=True)
    market.dividend_rows["AAPL"] = [
        Dividend(ex_date=date(2025, 11, 10), amount=0.26, currency="USD"),
        Dividend(ex_date=date(2026, 2, 9), amount=0.26, currency="USD"),
        Dividend(ex_date=date(2026, 5, 11), amount=0.26, currency="USD"),
        Dividend(ex_date=date(2026, 8, 10), amount=0.26, currency="USD"),
    ]
    evidence = await DividendSkill(lookback_years=3).gather("AAPL", _tools(market))

    assert "배당 주기: 분기" in evidence.lines
    assert "최근 1년 치 합계 1.04, 배당 수익률 1.00%" in evidence.lines
    assert ("dividends", "AAPL", TODAY - timedelta(days=365 * 3), TODAY) in market.calls


async def test_dividend_skill_marks_special_dividend_left_out_of_total():
    market = FakeMarket()
    market.quotes["AAPL"] = Quote(name="Apple Inc.", price=104.0, as_of=TODAY, active=True)
    market.dividend_rows["AAPL"] = [
        Dividend(ex_date=TODAY - timedelta(days=20 + 91 * i), amount=0.26, currency="USD") for i in range(4)
    ] + [Dividend(ex_date=TODAY - timedelta(days=10), amount=24.0, currency="USD")]

    evidence = await DividendSkill(lookback_years=3).gather("AAPL", _tools(market))

    recent = next(line for line in evidence.lines if line.startswith("최근 배당락일"))
    assert "24(특별 배당, 1년 치 합계에서 뺌)" in recent
    assert recent.count("특별 배당") == 1
    assert any(line.startswith("최근 1년 치 합계 1.04") for line in evidence.lines)


async def test_dividend_skill_notes_changed_base():
    market = FakeMarket()
    market.dividend_rows["AAPL"] = [
        Dividend(ex_date=date(2025, 11, 10), amount=0.88, currency="USD"),
        Dividend(ex_date=date(2026, 2, 9), amount=0.88, currency="USD"),
        Dividend(ex_date=date(2026, 5, 11), amount=0.22, currency="USD"),
        Dividend(ex_date=date(2026, 8, 10), amount=0.22, currency="USD"),
    ]
    evidence = await DividendSkill(lookback_years=3).gather("AAPL", _tools(market))
    assert any(line.startswith("최근 1년 치 합계 2.2, 배당 수익률") for line in evidence.lines)
    assert evidence.lines[-1] == "주당 금액이 두 배 넘게 달라진 때가 있어 증감은 계산하지 않음"



def test_dividend_guide_forbids_payment_wording_with_example():
    guide = DividendSkill.guide
    assert "'지급' 이라는 말은 쓰지 않는다" in guide
    assert "최근 배당락일은 2026-08-10, 주당 0.27 USD입니다" in guide
    assert "지급일" not in guide


async def test_market_skill_lists_rate_indexes_and_fx():
    market = FakeMarket()
    market.bar_rows["^TNX"] = line_bars([4.0] * 399 + [4.4])
    market.bar_rows["^GSPC"] = line_bars([5000.0] * 253 + [5500.0])
    market.fx_rows = {TODAY: 1400.0, TODAY - timedelta(days=365): 1300.0}
    evidence = await MarketSkill(lookback_days=400).gather("AAPL", _tools(market))

    text = "\n".join(evidence.lines)
    assert "미국 국채 10년물 금리 4.40%" in text
    assert "1년 전 4.00%" in text
    assert "S&P 500" in text and "1년 +10.0%" in text
    assert "원/달러 환율 1400.00원" in text and "1년 전 1300.00원" in text
    assert "자료 없음: 나스닥 100" in text


async def test_market_skill_without_any_data_is_none():
    assert await MarketSkill(lookback_days=400).gather("AAPL", _tools(FakeMarket())) is None


async def test_market_skill_answers_with_other_sources_when_one_fails():
    market = FakeMarket()
    market.bar_rows["^TNX"] = line_bars([4.0] * 399 + [4.4])
    market.bar_rows["^NDX"] = line_bars([20000.0] * 253 + [22000.0])
    market.failing = {"^GSPC", "fx"}
    evidence = await MarketSkill(lookback_days=400).gather("AAPL", _tools(market))

    text = "\n".join(evidence.lines)
    assert "미국 국채 10년물 금리 4.40%" in text and "나스닥 100 22000.00" in text
    assert "자료 없음: S&P 500, 원/달러 환율" in text


async def test_market_skill_raises_when_every_source_fails():
    market = FakeMarket()
    market.failing = {"^TNX", "^GSPC", "^NDX", "fx"}

    with pytest.raises(MarketUnavailable):
        await MarketSkill(lookback_days=400).gather("AAPL", _tools(market))


async def test_market_skill_calls_sources_at_the_same_time():
    """네 출처가 모두 불린 뒤에야 답하는 가짜(차례로 부르면 시간 초과)"""
    market = FakeMarket()
    market.bar_rows["^TNX"] = line_bars([4.0, 4.4])
    all_called = asyncio.Event()
    called = 0
    bars, fx = market.bars, market.fx

    async def wait_for_others():
        nonlocal called
        called += 1
        if called == 4:
            all_called.set()
        await all_called.wait()

    async def gated_bars(symbol, start, end):
        await wait_for_others()
        return await bars(symbol, start, end)

    async def gated_fx(day):
        if day is None:
            await wait_for_others()
        return await fx(day)

    market.bars, market.fx = gated_bars, gated_fx

    evidence = await asyncio.wait_for(MarketSkill(lookback_days=400).gather("AAPL", _tools(market)), timeout=1)
    assert "미국 국채 10년물 금리 4.40%" in evidence.lines[0]


async def test_overview_skill_reads_trend_without_quote():
    market = FakeMarket()
    market.bar_rows["AAPL"] = line_bars([100.0] * 253 + [110.0])
    evidence = await OverviewSkill(lookback_days=400).gather("AAPL", _tools(market))

    text = "\n".join(evidence.lines)
    assert "1년 +10.0%" in text
    assert [call[0] for call in market.calls] == ["bars"]
    assert "숫자" in OverviewSkill.guide


def test_build_skills_adds_market_and_overview():
    names = [s.name for s in build_skills(400, 3)]
    assert names == ["indicators", "trend", "dividend", "overview", "market"]

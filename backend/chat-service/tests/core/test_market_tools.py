from datetime import timedelta

from app.core.tools.market import MarketTools
from tests.core.fakes import TODAY, FakeMarket


async def test_bars_cover_calendar_days_back_from_today():
    market = FakeMarket()
    await MarketTools(market, today=lambda: TODAY).bars("AAPL", days=400)
    assert market.calls == [("bars", "AAPL", TODAY - timedelta(days=400), TODAY)]


async def test_dividends_cover_years_back_from_today():
    market = FakeMarket()
    await MarketTools(market, today=lambda: TODAY).dividends("AAPL", years=3)
    assert market.calls == [("dividends", "AAPL", TODAY - timedelta(days=1095), TODAY)]


async def test_fx_change_reads_latest_and_nearest_rate_before_a_year_in_one_call():
    market = FakeMarket()
    market.fx_rows = {TODAY - timedelta(days=2): 1400.0, TODAY - timedelta(days=370): 1300.0}
    latest, past = await MarketTools(market, today=lambda: TODAY).fx_change(days=365)
    assert (latest.rate, past.rate, past.date) == (1400.0, 1300.0, TODAY - timedelta(days=370))
    assert market.calls == [("fx", None), ("fx", TODAY - timedelta(days=367))]


async def test_fx_change_drops_past_rate_more_than_a_week_before_the_target():
    market = FakeMarket()
    market.fx_rows = {TODAY - timedelta(days=2): 1400.0, TODAY - timedelta(days=375): 1300.0}
    latest, past = await MarketTools(market, today=lambda: TODAY).fx_change(days=365)
    assert (latest.rate, past) == (1400.0, None)


async def test_fx_change_without_rates_is_empty():
    assert await MarketTools(FakeMarket(), today=lambda: TODAY).fx_change(days=365) == (None, None)

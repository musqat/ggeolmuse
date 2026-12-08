"""market-data 내부 API 고정 파일(backend/contracts/market-internal)을 MarketClient 로 읽음"""
import json
from datetime import date
from pathlib import Path

import httpx
import pytest
import respx

from app.infra.market_api import MarketClient

BASE = "http://market-data-service:8083"
CONTRACTS = Path(__file__).resolve().parents[3] / "contracts" / "market-internal"


def contract(name: str):
    return json.loads((CONTRACTS / name).read_text(encoding="utf-8"))


@pytest.fixture
async def market():
    async with httpx.AsyncClient(base_url=BASE, timeout=5.0) as http:
        yield MarketClient(http)


@respx.mock
async def test_price_contract(market):
    respx.get(f"{BASE}/api/internal/market/price/AAPL").mock(return_value=httpx.Response(200, json=contract("price.json")))
    quote = await market.quote("AAPL")
    assert (quote.symbol, quote.name, quote.price, quote.as_of, quote.active) == (
        "AAPL", "Apple Inc.", 230.12, date(2026, 11, 30), True)


@respx.mock
async def test_ohlc_range_contract(market):
    respx.get(f"{BASE}/api/internal/market/ohlc/AAPL/range").mock(
        return_value=httpx.Response(200, json=contract("ohlc-range.json")))
    bars = await market.bars("AAPL", date(2026, 11, 27), date(2026, 11, 30))
    assert [(b.date, b.open, b.high, b.low, b.close) for b in bars] == [
        (date(2026, 11, 27), 227.13, 231.05, 226.41, 230.12),
        (date(2026, 11, 30), 230.25, 232.48, 229.07, 231.66)]


@respx.mock
async def test_dividend_contract(market):
    respx.get(f"{BASE}/api/internal/market/dividend/AAPL").mock(
        return_value=httpx.Response(200, json=contract("dividend.json")))
    rows = await market.dividends("AAPL", date(2026, 1, 1), date(2026, 12, 31))
    assert [(d.ex_date, d.amount, d.currency) for d in rows] == [(date(2026, 11, 10), 0.26, "USD")]


@respx.mock
async def test_fx_contract(market):
    """/fx/{date} 는 그 날짜 이하 가장 가까운 환율, 그 전 환율이 없으면 404"""
    respx.get(f"{BASE}/api/internal/market/fx/latest").mock(return_value=httpx.Response(200, json=contract("fx.json")))
    respx.get(f"{BASE}/api/internal/market/fx/2026-12-01").mock(return_value=httpx.Response(200, json=contract("fx.json")))
    respx.get(f"{BASE}/api/internal/market/fx/2000-01-03").mock(return_value=httpx.Response(404))

    latest = await market.fx(None)
    assert (latest.date, latest.rate) == (date(2026, 11, 30), 1468.5)
    nearest = await market.fx(date(2026, 12, 1))
    assert (nearest.date, nearest.rate) == (date(2026, 11, 30), 1468.5)
    assert await market.fx(date(2000, 1, 3)) is None

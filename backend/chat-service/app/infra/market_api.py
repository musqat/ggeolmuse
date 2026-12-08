"""market-data 내부 API. JSON → Quote · Bar · Dividend, 장애 · 깨진 응답 → MarketUnavailable"""
from __future__ import annotations

import urllib.parse
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import date

import httpx

from app.core.models import Bar, Dividend, FxRate, MarketUnavailable, Quote


class MarketClient:
    def __init__(self, http: httpx.AsyncClient):
        self._http = http

    async def quote(self, symbol: str) -> Quote | None:
        path = f"/api/internal/market/price/{_segment(symbol)}"
        data = await self._get(path)
        if not data or not data.get("available"):
            return None
        with _body(path):
            quote = Quote(
                symbol=data["symbol"],
                name=data.get("name"),
                price=float(data["currentPrice"]),
                as_of=date.fromisoformat(data["date"]),
                active=data.get("active"),
            )
        return quote

    async def bars(self, symbol: str, start: date, end: date) -> list[Bar]:
        path = f"/api/internal/market/ohlc/{_segment(symbol)}/range"
        data = await self._get(path, {"startDate": start.isoformat(), "endDate": end.isoformat()})
        with _body(path):
            bars = [_bar(row) for row in data or []]
        return sorted((b for b in bars if b is not None), key=lambda b: b.date)

    async def dividends(self, symbol: str, start: date, end: date) -> list[Dividend]:
        path = f"/api/internal/market/dividend/{_segment(symbol)}"
        data = await self._get(path, {"startDate": start.isoformat(), "endDate": end.isoformat()})
        with _body(path):
            rows = [
                Dividend(ex_date=date.fromisoformat(row["exDate"]), amount=float(row["amount"]),
                         currency=row.get("currency") or "")
                for row in data or []
                if row.get("exDate") and row.get("amount") is not None
            ]
        return sorted(rows, key=lambda d: d.ex_date)

    async def fx(self, day: date | None) -> FxRate | None:
        """그 날짜 이하 가장 가까운 환율(None 이면 최신), 없으면 None"""
        path = f"/api/internal/market/fx/{day.isoformat() if day else 'latest'}"
        data = await self._get(path)
        if not data or data.get("rate") is None:
            return None
        with _body(path):
            rate = FxRate(date=date.fromisoformat(data["date"]), rate=float(data["rate"]))
        return rate

    async def _get(self, path: str, params: dict | None = None):
        """404 면 None(그 밖의 4xx · 5xx · 시간 초과 · 연결 실패 · JSON 아닌 본문은 MarketUnavailable)"""
        try:
            res = await self._http.get(path, params=params)
        except httpx.HTTPError as e:
            raise MarketUnavailable(f"{path} {type(e).__name__}") from e
        if res.status_code == 404:
            return None
        if res.status_code >= 400:
            raise MarketUnavailable(f"{path} {res.status_code}")
        with _body(path):
            body = res.json()
        return body


@contextmanager
def _body(path: str) -> Iterator[None]:
    """응답 본문 읽기(칸이 없거나 값 형식이 다르면 MarketUnavailable)"""
    try:
        yield
    except (KeyError, TypeError, ValueError, AttributeError) as e:
        raise MarketUnavailable(f"{path} 응답 형식 {type(e).__name__}") from e


def _segment(symbol: str) -> str:
    """경로 한 칸에 넣는 종목 코드(^ 같은 문자는 퍼센트 인코딩)"""
    return urllib.parse.quote(symbol, safe="")


def _bar(row: dict) -> Bar | None:
    """종가는 차트처럼 closePrice, 없으면 adjustedClose"""
    close = row.get("closePrice")
    adjusted = row.get("adjustedClose")
    if close is None:
        close = adjusted
    if close is None or not row.get("date"):
        return None
    close = float(close)
    return Bar(
        date=date.fromisoformat(row["date"]),
        open=float(row.get("openPrice") or close),
        high=float(row.get("highPrice") or close),
        low=float(row.get("lowPrice") or close),
        close=close,
        adj_close=float(adjusted) if adjusted is not None else None,
        volume=float(row.get("volume") or 0),
    )

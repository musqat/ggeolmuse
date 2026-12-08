"""스킬 자료 줄에 같이 쓰는 모양"""
from __future__ import annotations

from datetime import date


def pct(value: float | None) -> str:
    """부호 붙은 퍼센트 한 자리(값이 없으면 —)"""
    return "—" if value is None else f"{value:+.1f}%"


def close_head(as_of: date, close: float, bars: int) -> str:
    """일봉 자료의 첫 줄(기준일 · 종가 · 쓴 거래일 수)"""
    return f"기준일 {as_of.isoformat()} 종가 {close:.2f} (최근 {bars}거래일)"

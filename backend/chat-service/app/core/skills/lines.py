"""스킬 자료 줄에 같이 쓰는 모양"""
from __future__ import annotations

import math
from datetime import date


def pct(value: float | None) -> str:
    """부호 붙은 퍼센트 한 자리(값이 없으면 —)"""
    return "—" if value is None else f"{value:+.1f}%"


def price(value: float) -> str:
    """가격 소수 둘째 자리, 1 아래는 유효 숫자 네 자리"""
    digits = 3 - math.floor(math.log10(value)) if 0 < value < 1 else 2
    return f"{value:.{digits}f}"


def close_head(as_of: date, close: float, bars: int) -> str:
    """일봉 자료의 첫 줄(기준일 · 종가 · 쓴 거래일 수)"""
    return f"기준일 {as_of.isoformat()} 종가 {price(close)} (최근 {bars}거래일)"

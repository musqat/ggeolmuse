"""배당 요약(주기는 배당락일 간격으로, 금액 기준이 바뀐 것 같으면 그 값은 뺌)"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date, timedelta
from itertools import pairwise

from app.core.models import Dividend

# 배당락일 간격 중앙값의 위 경계(일), 1년 횟수, 이름
FREQUENCIES = ((10, 52, "주"), (45, 12, "월"), (135, 4, "분기"), (270, 2, "반기"), (450, 1, "연"))
YEAR = timedelta(days=365)
# 긴 간격 뒤 배당이 수집되기까지 더 기다리는 날
COLLECT_DAYS = 5
# 종목 목록과 같은 기준(현재가 대비): 한 번에 이만큼 넘는 배당은 특별 배당, 수익률 상한
SPECIAL_RATIO = 0.2
MAX_YIELD_RATIO = 0.5


@dataclass(frozen=True)
class DividendSnapshot:
    recent: tuple[Dividend, ...]  # 최신 먼저, 최대 4건
    frequency: str | None  # 주 · 월 · 분기 · 반기 · 연
    year_total: float | None  # 최근 1년 치 합계
    yield_percent: float | None  # 1년 치 합계 ÷ 현재가 × 100
    previous_total: float | None  # 그 앞 1년 치 합계
    change_percent: float | None
    stopped: bool  # 다음 배당락일이 올 때가 지남
    base_changed: bool  # 이웃한 두 건 금액이 절반 아래 · 두 배 위
    special: tuple[Dividend, ...] = ()  # 1년 치 · 주기에서 뺀 특별 배당


def summarize_dividends(dividends: list[Dividend], price: float, today: date) -> DividendSnapshot:
    """1년 치는 주기를 알면 마지막 배당락일까지의 1년 치, 모르면 최근 365일 안의 배당"""
    paid = sorted(dividends, key=lambda d: d.ex_date)
    divs = [d for d in paid if d.amount <= price * SPECIAL_RATIO]
    special = tuple(d for d in paid if d not in divs)
    if not divs:
        return DividendSnapshot(tuple(reversed(paid[-4:])), None, None, None, None, None, False, False, special)
    max_gap, per_year, frequency = _frequency(divs)
    base_changed = any(_jump(a.amount, b.amount) for a, b in pairwise(divs))
    stopped = divs[-1].ex_date <= today - max_gap
    if per_year:
        year_from = _year_start(divs, per_year)
        recent = [d for d in divs if d.ex_date > year_from]
        year_start = len(divs) - len(recent) if len(divs) >= per_year else None
        before = divs[:len(divs) - len(recent)]
        previous = [d for d in before if d.ex_date > _year_start(before, per_year)] if before else []
        if len(previous) < per_year:
            previous = []
    else:
        recent = [d for d in divs if d.ex_date > today - YEAR]
        year_start = len(divs) - len(recent) if recent else None
        previous = []
    year_total = None
    if year_start is not None and not stopped:
        year_total = sum(d.amount for d in divs[year_start:])
    previous_total = sum(d.amount for d in previous) if previous and not base_changed else None
    change_percent = None
    if year_total is not None and previous_total:
        change_percent = (year_total / previous_total - 1) * 100
    has_yield = year_total is not None and 0 < year_total <= price * MAX_YIELD_RATIO
    return DividendSnapshot(
        recent=tuple(reversed(paid[-4:])),
        frequency=frequency,
        year_total=year_total,
        yield_percent=year_total / price * 100 if year_total is not None and has_yield else None,
        previous_total=previous_total if change_percent is not None else None,
        change_percent=change_percent,
        stopped=stopped,
        base_changed=base_changed,
        special=special,
    )


def _frequency(divs: list[Dividend]) -> tuple[timedelta, int | None, str | None]:
    """최근 배당 9건에서 이웃한 두 간격 평균의 중앙값으로 정한 주기의 다음 배당을 기다리는 기간 · 1년 횟수 · 이름(모르면 1년)"""
    tail = divs[-9:]
    if len(tail) < 2:
        return YEAR, None, None
    span = min(2, len(tail) - 1)
    gaps = sorted((b.ex_date - a.ex_date).days // span for a, b in zip(tail, tail[span:], strict=False))
    median = gaps[len(gaps) // 2]
    for limit, per_year, label in FREQUENCIES:
        if median <= limit:
            # 최근 가장 긴 간격이 위 경계보다 길면 그 간격까지(위 경계의 1.25배까지)
            longest = max((b.ex_date - a.ex_date).days for a, b in pairwise(tail))
            return timedelta(days=max(limit, min(longest + COLLECT_DAYS, limit * 5 // 4))), per_year, label
    return YEAR, None, None


def _year_start(divs: list[Dividend], per_year: int) -> date:
    """1년 전 같은 배당의 배당락일(1년 전 날짜에서 간격 절반 안, 없으면 그 범위의 끝)"""
    year_ago = divs[-1].ex_date - YEAR
    half_gap = timedelta(days=365 // (2 * per_year))
    near = [d.ex_date for d in divs if abs(d.ex_date - year_ago) <= half_gap]
    return min(near, key=lambda day: abs(day - year_ago), default=year_ago + half_gap)


def _jump(before: float, after: float) -> bool:
    if before <= 0 or after <= 0:
        return False
    ratio = after / before
    return ratio < 0.5 or ratio > 2

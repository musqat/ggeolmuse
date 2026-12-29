from datetime import date, timedelta

import pytest

from app.core.analysis.dividend import summarize_dividends
from app.core.models import Dividend

TODAY = date(2026, 10, 16)


def _divs(*rows):
    return [Dividend(ex_date=date.fromisoformat(d), amount=a, currency="USD") for d, a in rows]


QUARTERLY = _divs(
    ("2023-11-10", 0.24), ("2024-02-09", 0.24), ("2024-05-10", 0.24), ("2024-08-12", 0.24),
    ("2024-11-08", 0.25), ("2025-02-07", 0.25), ("2025-05-12", 0.25), ("2025-08-11", 0.25),
    ("2025-11-10", 0.26), ("2026-02-09", 0.26), ("2026-05-11", 0.26), ("2026-08-10", 0.26),
)


def test_quarterly_year_total_yield_and_change():
    s = summarize_dividends(QUARTERLY, price=104.0, today=TODAY)

    assert s.frequency == "분기"
    assert s.year_total == pytest.approx(1.04)
    assert s.yield_percent == pytest.approx(1.0)
    assert s.previous_total == pytest.approx(1.00)
    assert s.change_percent == pytest.approx(4.0)
    assert [d.ex_date.isoformat() for d in s.recent] == ["2026-08-10", "2026-05-11", "2026-02-09", "2025-11-10"]


def test_year_total_counts_payments_not_days():
    # 365일 안에 분기 배당락일이 다섯 번 들어와도 1년 치는 네 번
    divs = _divs(("2025-07-18", 0.25), ("2025-10-17", 0.25), ("2026-01-16", 0.25),
                 ("2026-04-17", 0.25), ("2026-07-17", 0.25), ("2026-10-16", 0.25))
    assert summarize_dividends(divs, price=100.0, today=TODAY).year_total == pytest.approx(1.0)


def test_uneven_half_yearly_counts_two_payments():
    # 배당락일이 4월 · 8월이라 간격이 116일 · 249일로 번갈아 옴
    divs = _divs(("2024-04-11", 0.1), ("2024-08-05", 0.06), ("2025-04-11", 0.1),
                 ("2025-08-04", 0.06), ("2026-04-10", 0.1), ("2026-08-10", 0.06))
    s = summarize_dividends(divs, price=4.0, today=TODAY)

    assert s.frequency == "반기"
    assert s.year_total == pytest.approx(0.16)
    assert s.previous_total == pytest.approx(0.16)
    assert not summarize_dividends(divs, price=4.0, today=date(2026, 12, 29)).stopped


def test_yearly_extra_payment_is_added():
    # 분기 배당에 해마다 12월 추가 배당
    extra = _divs(("2023-12-20", 0.24), ("2024-12-20", 0.25), ("2025-12-19", 0.26))
    s = summarize_dividends(QUARTERLY + extra, price=100.0, today=TODAY)

    assert s.frequency == "분기"
    assert s.year_total == pytest.approx(1.30)
    assert s.previous_total == pytest.approx(1.25)


def test_extra_payment_right_after_regular_is_added():
    # 마지막이 11월 정기 배당이고 12월 추가 배당은 아직 작년 것
    divs = _divs(("2023-11-10", 0.2), ("2023-12-20", 0.1), ("2024-02-09", 0.2), ("2024-05-10", 0.2), ("2024-08-12", 0.2),
                 ("2024-11-08", 0.2), ("2024-12-20", 0.1), ("2025-02-10", 0.2), ("2025-05-12", 0.2), ("2025-08-11", 0.2),
                 ("2025-11-10", 0.2), ("2025-12-19", 0.1), ("2026-02-09", 0.2), ("2026-05-11", 0.2), ("2026-08-10", 0.2),
                 ("2026-11-09", 0.2))
    s = summarize_dividends(divs, price=100.0, today=date(2026, 11, 20))

    assert s.year_total == pytest.approx(0.9)
    assert s.previous_total == pytest.approx(0.9)


def test_half_yearly_with_nine_month_gap_counts_two_payments():
    divs = _divs(("2024-03-08", 0.1), ("2024-12-10", 0.1), ("2025-03-10", 0.1), ("2025-12-10", 0.1),
                 ("2026-03-10", 0.1), ("2026-12-10", 0.1))

    assert summarize_dividends(divs, price=4.0, today=date(2026, 12, 28)).year_total == pytest.approx(0.2)
    assert summarize_dividends(divs[:5], price=4.0, today=date(2026, 5, 1)).year_total == pytest.approx(0.2)


def test_amount_change_inside_year_keeps_total_but_hides_change():
    divs = _divs(("2025-11-10", 0.88), ("2026-02-09", 0.88), ("2026-05-11", 0.22), ("2026-08-10", 0.22),
                 ("2025-08-11", 0.88))
    s = summarize_dividends(divs, price=50.0, today=TODAY)

    assert s.base_changed
    assert s.year_total == pytest.approx(2.20)
    assert s.yield_percent == pytest.approx(4.40)
    assert s.change_percent is None


def test_special_dividend_is_left_out():
    # 현재가의 20% 를 넘는 배당은 1년 치 · 주기에서 뺌(최근 배당 목록에는 그대로)
    s = summarize_dividends(QUARTERLY + _divs(("2026-09-15", 24.0)), price=104.0, today=TODAY)

    assert s.recent[0].amount == 24.0
    assert s.frequency == "분기"
    assert s.year_total == pytest.approx(1.04)
    assert s.yield_percent == pytest.approx(1.0)


def test_yield_above_half_of_price_is_left_blank():
    divs = [Dividend(ex_date=TODAY - timedelta(days=7 * i), amount=0.2, currency="USD") for i in range(104)]
    s = summarize_dividends(divs, price=10.0, today=TODAY)

    assert s.year_total == pytest.approx(10.4)
    assert s.yield_percent is None


def test_split_before_year_keeps_total_but_hides_change():
    divs = _divs(("2024-11-08", 0.88), ("2025-02-07", 0.88), ("2025-05-12", 0.88), ("2025-08-11", 0.88),
                 ("2025-11-10", 0.22), ("2026-02-09", 0.22), ("2026-05-11", 0.22), ("2026-08-10", 0.22))
    s = summarize_dividends(divs, price=50.0, today=TODAY)

    assert s.base_changed
    assert s.year_total == pytest.approx(0.88)
    assert s.change_percent is None


def test_stopped_paying_has_no_year_total():
    divs = _divs(("2024-08-12", 0.25), ("2024-11-08", 0.25), ("2025-02-07", 0.25), ("2025-05-12", 0.25))
    s = summarize_dividends(divs, price=100.0, today=TODAY)
    assert s.stopped and s.year_total is None


@pytest.mark.parametrize(("last", "stopped"), [("2026-06-15", False), ("2026-01-16", True)])
def test_quarterly_payer_that_skipped_has_no_year_total(last, stopped):
    # 분기 배당락일 간격이 경계(135일)를 넘도록 다음 배당이 없으면 멈춘 것으로 봄
    end = date.fromisoformat(last)
    divs = [Dividend(ex_date=end - timedelta(days=91 * i), amount=0.25, currency="USD") for i in range(9)]
    s = summarize_dividends(divs, price=100.0, today=TODAY)

    assert s.frequency == "분기"
    assert s.stopped is stopped
    assert (s.year_total is None) is stopped


def test_yearly_payer_a_few_days_late_keeps_total():
    divs = _divs(("2023-10-05", 2.0), ("2024-10-04", 2.0), ("2025-10-03", 2.0))
    s = summarize_dividends(divs, price=100.0, today=TODAY)

    assert not s.stopped
    assert s.year_total == pytest.approx(2.0)


def test_monthly_payer():
    divs = _divs(*[(f"{2025 + (m // 12)}-{m % 12 + 1:02d}-15", 0.1) for m in range(9, 21)])
    s = summarize_dividends(divs, price=60.0, today=TODAY)
    assert s.frequency == "월"
    assert s.year_total == pytest.approx(1.2)


def test_weekly_payer():
    divs = [Dividend(ex_date=TODAY - timedelta(days=1 + 7 * i), amount=0.1, currency="USD") for i in range(60)]
    s = summarize_dividends(divs, price=100.0, today=TODAY)
    assert s.frequency == "주"
    assert s.year_total == pytest.approx(5.2)


def test_single_dividend_uses_last_365_days():
    s = summarize_dividends(_divs(("2026-03-02", 0.5)), price=100.0, today=TODAY)
    assert s.frequency is None
    assert s.year_total == pytest.approx(0.5)
    assert s.change_percent is None


def test_no_dividends():
    s = summarize_dividends([], price=100.0, today=TODAY)
    assert s.recent == () and s.year_total is None


@pytest.mark.parametrize(("today", "stopped"), [(date(2026, 12, 11), False), (date(2026, 12, 20), True)])
def test_waits_as_long_as_the_longest_recent_gap(today, stopped):
    divs = _divs(("2024-03-08", 0.1), ("2024-12-10", 0.1), ("2025-03-10", 0.1), ("2025-12-10", 0.1),
                 ("2026-03-10", 0.1))

    s = summarize_dividends(divs, price=4.0, today=today)

    assert s.stopped is stopped
    assert (s.year_total is None) is stopped


def test_does_not_wait_as_long_as_a_past_suspension():
    old = [Dividend(ex_date=TODAY - timedelta(days=1000 + 91 * i), amount=0.1, currency="USD") for i in range(4)]
    new = [Dividend(ex_date=TODAY - timedelta(days=200 + 91 * i), amount=0.1, currency="USD") for i in range(5)]

    assert summarize_dividends(old + new, price=4.0, today=TODAY).stopped

"""백테스트 추천(사용자 요청에서 모드 · 종목 · 기간 · 금액을 뽑음, 작은 모델)"""
from __future__ import annotations

import json
import logging
import re
from collections.abc import Callable
from dataclasses import dataclass
from datetime import date

from app.core.chat_service import SYMBOL_PATTERN
from app.core.models import QuotaExceeded
from app.core.ports import LanguageModel, Quota, WishStore

log = logging.getLogger(__name__)

# 백테스트 기록과 같은 모드 이름(화면이 기록 불러오기와 같은 변환으로 채움)
MODES = {
    "SIMPLE": "한 번에 사서 들고 있기",
    "DCA": "정해진 주기로 나눠 사기(적립식)",
    "CONDITIONAL_PURCHASE": "정한 만큼 떨어지거나 오를 때마다 사기",
    "MA_CROSS": "단기 · 장기 이동평균 교차로 사고팔기",
    "MA_BAND": "이동평균 위아래 밴드로 사고팔기",
    "PORTFOLIO": "여러 종목을 금액이나 비중으로 함께",
    "SYMBOL_COMPARISON": "여러 종목을 같은 조건으로 비교",
    "STRATEGY_COMPARISON": "한 종목에 여러 전략을 비교",
}
# 종목을 여럿 받는 모드(나머지는 첫 종목만)
MULTI_SYMBOL_MODES = ("PORTFOLIO", "SYMBOL_COMPARISON")
MAX_SYMBOLS = 10
MAX_AMOUNT = 1e12
SUMMARY_CHARS = 60
NOTE_CHARS = 120

REJECTED = "백테스트로 돌려 볼 전략을 말해 주세요. (예: 애플을 5년 동안 매달 100만 원씩 샀다면?)"


@dataclass(frozen=True)
class Recommendation:
    mode: str
    symbols: tuple[str, ...]
    start: date | None
    end: date | None
    amount: float | None  # 원, 적립식 · 조건 매수는 한 번 살 때 금액
    note: str | None  # 지금 모드로 안 되는 부분 한 줄
    summary: str  # 원하는 전략 모양(종목 · 금액 · 날짜 · 개인 정보 없음)


@dataclass(frozen=True)
class RecommendResult:
    recommendation: Recommendation | None
    rejected: str | None  # 백테스트 요청이 아니면 안내 문구
    remaining: int
    tokens: int


def _line(value: object, limit: int) -> str | None:
    """한 줄로 줄인 글(비면 None)"""
    if not isinstance(value, str):
        return None
    text = re.sub(r"\s+", " ", value).strip()
    return text[:limit] or None


def _day(value: object) -> date | None:
    try:
        return date.fromisoformat(value) if isinstance(value, str) else None
    except ValueError:
        return None


class Recommender:
    def __init__(self, model: LanguageModel, today: Callable[[], date] = date.today):
        self._model = model
        self._today = today

    async def recommend(self, message: str) -> tuple[Recommendation | None, int]:
        """요청에 맞는 설정(백테스트 요청이 아니거나 모르는 모드면 None)과 쓴 토큰"""
        completion = await self._model.extract(self.messages(message))
        return self._parse(completion.text), completion.tokens

    def messages(self, message: str) -> list[dict]:
        modes = "\n".join(f"- {name}: {text}" for name, text in MODES.items())
        system = (
            f"너는 백테스트 요청을 설정으로 옮긴다. 오늘은 {self._today().isoformat()} 이다.\n"
            f"모드:\n{modes}\n"
            'JSON 으로만 답하라: {"mode": "<모드>", "symbols": ["AAPL"], "start_date": "YYYY-MM-DD" 또는 null, '
            '"end_date": "YYYY-MM-DD" 또는 null, "amount": 숫자 또는 null, "note": 글 또는 null, "summary": "글"}\n'
            "- symbols 는 미국 종목 코드(대문자). 회사 이름만 있으면 코드로 바꾸고, 없으면 []\n"
            "- 기간 · 금액은 요청에 나온 것만 채우고 없으면 null 로 둔다. 지어내지 않는다. '5년' 이면 오늘에서 5년 전부터\n"
            "- amount 는 원 단위 숫자. 적립식 · 조건 매수는 한 번 살 때 금액\n"
            "- 지금 모드로 안 되는 부분이 있으면 가장 가까운 모드를 고르고 note 에 안 되는 부분을 한 줄로 쓴다. 없으면 null\n"
            "- summary 는 원하는 전략 모양만 20자 안팎 명사구로 쓴다. 종목 · 금액 · 날짜 · 개인 정보는 넣지 않는다\n"
            '- 백테스트 요청이 아니면 {"mode": null}'
        )
        return [{"role": "system", "content": system}, {"role": "user", "content": message}]

    def _parse(self, text: str) -> Recommendation | None:
        try:
            data = json.loads(text)
        except json.JSONDecodeError:
            return None
        if not isinstance(data, dict) or data.get("mode") not in MODES:
            return None
        mode = data["mode"]
        start, end = self._period(_day(data.get("start_date")), _day(data.get("end_date")))
        return Recommendation(
            mode=mode,
            symbols=self._symbols(mode, data.get("symbols")),
            start=start,
            end=end,
            amount=self._amount(data.get("amount")),
            note=_line(data.get("note"), NOTE_CHARS),
            summary=_line(data.get("summary"), SUMMARY_CHARS) or MODES[mode],
        )

    @staticmethod
    def _symbols(mode: str, value: object) -> tuple[str, ...]:
        """형식이 맞는 종목 코드만, 겹침 없이(한 종목 모드는 첫 종목)"""
        found: list[str] = []
        for item in value if isinstance(value, list) else []:
            symbol = item.strip().upper() if isinstance(item, str) else ""
            if SYMBOL_PATTERN.match(symbol) and symbol not in found:
                found.append(symbol)
        return tuple(found[:MAX_SYMBOLS] if mode in MULTI_SYMBOL_MODES else found[:1])

    def _period(self, start: date | None, end: date | None) -> tuple[date | None, date | None]:
        """끝은 오늘까지, 시작이 끝보다 늦으면 둘 다 비움"""
        today = self._today()
        if end is not None and end > today:
            end = today
        if start is not None and start >= (end or today):
            return None, None
        return start, end

    @staticmethod
    def _amount(value: object) -> float | None:
        if isinstance(value, bool) or not isinstance(value, int | float):
            return None
        return float(value) if 0 < value <= MAX_AMOUNT else None


class RecommendService:
    def __init__(self, recommender: Recommender, quota: Quota, wishes: WishStore):
        self._recommender = recommender
        self._quota = quota
        self._wishes = wishes

    async def recommend(self, user_id: str, message: str) -> RecommendResult:
        """한도 한 칸을 잡고 추천(예외 · 취소면 칸 반환, 백테스트 요청이 아니면 거절 한도 안에서 반환)"""
        slot = await self._quota.try_acquire(user_id)
        if slot is None:
            raise QuotaExceeded(user_id)
        try:
            recommendation, tokens = await self._recommender.recommend(message)
            keep = recommendation is not None or not await self._quota.count_reject(user_id)
        except BaseException:
            await self._release(slot)
            raise
        if not keep:
            await self._release(slot)
        if recommendation is not None:
            await self._record(recommendation.summary)
        return RecommendResult(
            recommendation=recommendation,
            rejected=None if recommendation else REJECTED,
            remaining=await self._quota.remaining(user_id),
            tokens=tokens,
        )

    async def _record(self, summary: str) -> None:
        """원하는 전략 요약 한 줄 남기기(실패하면 기록만 하고 추천은 그대로)"""
        try:
            await self._wishes.record(summary)
        except Exception:
            log.exception("원하는 전략 기록 실패")

    async def _release(self, slot: str) -> None:
        """칸 반환(실패하면 기록만 하고 원래 결과를 그대로)"""
        try:
            await self._quota.release(slot)
        except Exception:
            log.exception("한도 칸 반환 실패: slot=%s", slot)

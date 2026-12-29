"""백테스트 추천 대화(요청에서 모드 · 종목 · 기간 · 금액을 뽑고, 빠진 모드 · 종목은 서버 문구로 되물음)"""
from __future__ import annotations

import asyncio
import json
import logging
import re
from collections.abc import Callable
from dataclasses import dataclass, replace
from datetime import date
from typing import TypeGuard

from app.core.chat_service import SYMBOL_PATTERN, remaining_or_zero, symbol_code
from app.core.models import CallLimitExceeded, DialogNotFound, QuotaExceeded, Quote, RecommendDialog, StartLimitExceeded
from app.core.ports import DialogStore, LanguageModel, Quota, StatRecorder
from app.core.tools.market import MarketTools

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
# 종목을 둘 이상 받는 모드(나머지는 첫 종목만)
MULTI_SYMBOL_MODES = ("PORTFOLIO", "SYMBOL_COMPARISON")
MAX_SYMBOLS = 10
MAX_AMOUNT = 1e12
NOTE_CHARS = 120
# 지금 모드로 안 되는 부분의 분류(모델이 하나 고름, 목록 밖이면 OTHER)
BEYOND = {
    "INDICATOR": "보조지표 조건(RSI 등)",
    "STOP": "손절 · 익절",
    "SELL_RULE": "나눠 팔기",
    "REBALANCE": "리밸런싱",
    "DIVIDEND": "배당 재투자",
    "LEVERAGE": "레버리지 · 공매도",
    "OTHER": "기타",
}
# 모드마다 백테스트 화면에 칸이 있는 전략 칸(백테스트 요청 이름 그대로, 엔진 검증과 같은 범위)
OPTION_KEYS = {
    "MA_CROSS": ("shortWindow", "longWindow"),
    "MA_BAND": ("bandWindow",),
    "CONDITIONAL_PURCHASE": ("dropPercentage", "stopLossRate", "takeProfitRate"),
}
MIN_WINDOW, MAX_WINDOW = 2, 250
MAX_TAKE_PROFIT = 10.0
# 대화 하나의 모델 호출 상한(되묻기 셋 + 마지막 하나, 그때도 못 채우면 한도 없이 끝냄, 넘으면 모델을 안 부름)
MAX_CALLS = 4

ASK_START = "어떤 전략을 돌려 볼까요?"
ASK_MODE = "어떤 방식으로 사 볼까요? (예: 한 번에 사서 두기 · 매달 나눠 사기 · 떨어질 때 사기)"
ASK_SYMBOL = "어떤 종목으로 해 볼까요? (예: 애플, AAPL)"
ASK_MORE_SYMBOL = "비교할 종목을 하나 더 알려 주세요"
ASK_UNKNOWN_SYMBOL = "{symbols} 종목을 찾지 못했어요. 종목 코드로 다시 알려 주세요. (예: AAPL)"
REJECTED = "백테스트로 돌려 볼 전략을 말해 주세요. (예: 애플을 5년 동안 매달 100만 원씩 샀다면?)"
NO_SYMBOL = "종목을 정하지 못해 대화를 끝냈어요. 종목을 정해 다시 시작해 주세요."


@dataclass(frozen=True)
class Recommendation:
    mode: str | None  # 이번 말에 모드가 없으면 None
    symbols: tuple[str, ...]
    start: date | None
    end: date | None
    amount: float | None  # 원, 적립식 · 조건 매수는 한 번 살 때 금액
    note: str | None  # 지금 모드로 안 되는 부분 한 줄
    beyond: str | None = None  # 안 되는 부분의 분류(BEYOND 키, note 가 있을 때만)
    options: tuple[tuple[str, float], ...] = ()  # 엔진 요청 이름 그대로의 전략 칸(창 길이 · 손절 · 익절 · 하락률)
    dropped: tuple[tuple[str, float], ...] = ()  # 말했지만 이 모드에 칸이 없어 뺀 전략 칸
    direction: str | None = None  # 조건 매수 방향(DROP 떨어질 때 · RISE 오를 때, 말에 없으면 None)


@dataclass(frozen=True)
class DialogStep:
    dialog_id: str
    ask: str | None  # 되물음(있으면 아직 안 참)
    recommendation: Recommendation | None  # 조건을 다 채운 설정
    rejected: str | None  # 상한까지 방식 · 종목을 못 채워 끝남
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


def _filled(dialog: RecommendDialog) -> str:
    """프롬프트에 넣는 지금까지 채운 칸"""
    period = f"{dialog.start or '없음'} ~ {dialog.end or '없음'}"
    return (f"모드 {dialog.mode or '없음'} · 종목 {', '.join(dialog.symbols) or '없음'} · 기간 {period} · "
            f"금액 {dialog.amount or '없음'} · 조건 방향 {dialog.direction or '없음'}")


class Recommender:
    def __init__(self, model: LanguageModel, today: Callable[[], date] = date.today):
        self._model = model
        self._today = today

    async def recommend(self, message: str, dialog: RecommendDialog) -> tuple[Recommendation | None, int]:
        """이번 말에서 뽑은 값(쓸 값이 하나도 없으면 None)과 쓴 토큰"""
        completion = await self._model.extract(self.messages(message, dialog))
        return self._parse(completion.text), completion.tokens

    def messages(self, message: str, dialog: RecommendDialog) -> list[dict]:
        modes = "\n".join(f"- {name}: {text}" for name, text in MODES.items())
        beyond = ", ".join(f"{name}({text})" for name, text in BEYOND.items())
        system = (
            f"너는 백테스트 요청을 설정으로 옮긴다. 오늘은 {self._today().isoformat()} 이다.\n"
            f"모드:\n{modes}\n"
            f"지금까지 채운 칸: {_filled(dialog)}\n"
            f"방금 사용자에게 물은 말: {dialog.last_ask or '없음'}\n"
            'JSON 으로만 답하라: {"mode": "<모드>" 또는 null, "symbols": ["AAPL"], "start_date": "YYYY-MM-DD" 또는 null, '
            '"end_date": "YYYY-MM-DD" 또는 null, "amount": 숫자 또는 null, "note": 글 또는 null, '
            '"beyond": "<분류>" 또는 null, "options": {"shortWindow": 정수, "longWindow": 정수, "bandWindow": 정수, '
            '"stopLossRate": 비율, "takeProfitRate": 비율, "dropPercentage": 비율} 중 말에 나온 것만, '
            '"direction": "DROP" 또는 "RISE" 또는 null}\n'
            "- 이번 말에 나온 값만 채운다. 종목 이름만 있는 짧은 답은 방금 물은 말에 대한 답이다\n"
            "- symbols 는 미국 종목 코드(대문자). 회사 이름만 있으면 코드로 바꾸고, 없으면 []\n"
            "- 기간 · 금액은 말에 나온 것만 채우고 없으면 null 로 둔다. 지어내지 않는다. '5년' 이면 오늘에서 5년 전부터\n"
            "- amount 는 원 단위 숫자. 적립식 · 조건 매수는 한 번 살 때 금액\n"
            "- 이동평균 창 길이(shortWindow · longWindow · bandWindow, 일)와 손절 · 익절 · 하락률(비율, 10% 는 0.1)은 "
            "MA_CROSS · MA_BAND · CONDITIONAL_PURCHASE 에서 options 로 채우고 note 에 쓰지 않는다\n"
            "- direction 은 CONDITIONAL_PURCHASE 의 조건 방향: 떨어질 때마다면 DROP, 오를 때마다면 RISE, 말에 없으면 null. "
            "비율은 방향과 상관없이 dropPercentage 에 쓴다\n"
            "- 지금 모드로 안 되는 부분이 있으면 가장 가까운 모드를 고르고 note 에 안 되는 부분을 한 줄로 쓴다. 없으면 null\n"
            f"- note 를 쓰면 beyond 에 안 되는 부분의 분류를 하나 고른다: {beyond}. note 가 null 이면 null\n"
            '- 백테스트와 상관없는 말이면 {"mode": null}'
        )
        return [{"role": "system", "content": system}, {"role": "user", "content": message}]

    def _parse(self, text: str) -> Recommendation | None:
        try:
            data = json.loads(text)
        except json.JSONDecodeError:
            return None
        if not isinstance(data, dict):
            return None
        mode = data.get("mode")
        mode = mode if isinstance(mode, str) and mode in MODES else None
        start, end = self._period(_day(data.get("start_date")), _day(data.get("end_date")))
        note = _line(data.get("note"), NOTE_CHARS)
        found = Recommendation(
            mode=mode,
            symbols=self._symbols(data.get("symbols")),
            start=start,
            end=end,
            amount=self._amount(data.get("amount")),
            note=note,
            beyond=_beyond(data.get("beyond")) if note else None,
            options=_options(data.get("options")),
            direction=_direction(data.get("direction")),
        )
        if mode is None and not (found.symbols or found.start or found.end or found.amount or found.options
                                 or found.direction):
            return None
        return found

    @staticmethod
    def _symbols(value: object) -> tuple[str, ...]:
        """형식이 맞는 종목 코드만(지수 제외), 겹침 없이 상한까지"""
        found: list[str] = []
        for item in value if isinstance(value, list) else []:
            symbol = symbol_code(item) if isinstance(item, str) else ""
            if _tradable(symbol) and symbol not in found:
                found.append(symbol)
        return tuple(found[:MAX_SYMBOLS])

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


def _tradable(symbol: str) -> bool:
    """형식이 맞고 ^ 로 시작하는 지수가 아닌 코드"""
    return SYMBOL_PATTERN.match(symbol) is not None and not symbol.startswith("^")


def _beyond(value: object) -> str:
    """정해진 분류 키(목록 밖이면 OTHER)"""
    return value if isinstance(value, str) and value in BEYOND else "OTHER"


def _direction(value: object) -> str | None:
    """조건 매수 방향(DROP · RISE 밖이면 None)"""
    return value if value in ("DROP", "RISE") else None


def _options(value: object) -> tuple[tuple[str, float], ...]:
    """아는 전략 칸 가운데 엔진 범위 안의 값만(단기 · 장기 창은 짝이 맞을 때만)"""
    if not isinstance(value, dict):
        return ()

    def window(x: object) -> TypeGuard[int]:
        return isinstance(x, int) and not isinstance(x, bool) and MIN_WINDOW <= x <= MAX_WINDOW

    def number(x: object) -> TypeGuard[int | float]:
        return isinstance(x, (int, float)) and not isinstance(x, bool)

    result: list[tuple[str, float]] = []
    short, long = value.get("shortWindow"), value.get("longWindow")
    if window(short) and window(long) and short < long:
        result += [("shortWindow", short), ("longWindow", long)]
    if window(value.get("bandWindow")):
        result.append(("bandWindow", value["bandWindow"]))
    for name in ("stopLossRate", "dropPercentage"):
        x = value.get(name)
        if number(x) and 0 < x < 1:
            result.append((name, float(x)))
    take = value.get("takeProfitRate")
    if number(take) and 0 < take <= MAX_TAKE_PROFIT:
        result.append(("takeProfitRate", float(take)))
    return tuple(result)


def _merge(dialog: RecommendDialog, found: Recommendation) -> RecommendDialog:
    """이번 말에 나온 값만 덮음(여러 종목 모드는 종목을 더하고, 한 종목 모드는 첫 종목으로 바꿈, 앞말과 어긋난 기간은 이번 말만)"""
    mode = found.mode or dialog.mode
    symbols = dialog.symbols
    if found.symbols:
        if mode in MULTI_SYMBOL_MODES:
            symbols = tuple(dict.fromkeys(dialog.symbols + found.symbols))[:MAX_SYMBOLS]
        elif mode is None:
            symbols = found.symbols
        else:
            symbols = found.symbols[:1]
    start, end = found.start or dialog.start, found.end or dialog.end
    if start and end and start >= end:
        start, end = found.start, found.end
    return replace(
        dialog,
        mode=mode,
        symbols=symbols,
        start=start,
        end=end,
        amount=found.amount or dialog.amount,
        note=found.note or dialog.note,
        beyond=found.beyond or dialog.beyond,
        options=tuple({**dict(dialog.options), **dict(found.options)}.items()),
        direction=found.direction or dialog.direction,
    )


def _ask(dialog: RecommendDialog) -> str | None:
    """빠진 모드 · 종목의 되물음(조건을 다 채웠으면 None)"""
    if dialog.mode is None:
        return ASK_MODE
    if not dialog.symbols:
        return ASK_SYMBOL
    if dialog.mode in MULTI_SYMBOL_MODES and len(dialog.symbols) < 2:
        return ASK_MORE_SYMBOL
    return None


class RecommendService:
    def __init__(self, recommender: Recommender, quota: Quota, stats: StatRecorder, dialogs: DialogStore,
                 tools: MarketTools):
        self._recommender = recommender
        self._quota = quota
        self._stats = stats
        self._dialogs = dialogs
        self._tools = tools

    async def start(self, user_id: str, symbol: str | None) -> DialogStep:
        """추천 대화 열기(하루 대화 시작 수만 셈, 형식이 맞는 종목은 미리 채움)"""
        if not await self._quota.count_start(user_id):
            raise StartLimitExceeded(user_id)
        code = symbol_code(symbol or "")
        dialog = await self._dialogs.create(user_id, (code,) if _tradable(code) else ())
        await self._dialogs.save(replace(dialog, last_ask=ASK_START))
        return DialogStep(dialog_id=dialog.id, ask=ASK_START, recommendation=None, rejected=None,
                          remaining=await self._quota.remaining(user_id), tokens=0)

    async def reply(self, user_id: str, dialog_id: str, message: str) -> DialogStep:
        """답을 합쳐 되묻고, 조건을 다 채우고 종목도 있으면 한도를 쓰고 설정을 줌(상한까지 못 채우면 한도 없이 끝남)"""
        dialog = await self._dialogs.load(user_id, dialog_id)
        if dialog is None:
            raise DialogNotFound(dialog_id)
        calls = await self._dialogs.count_call(dialog)
        if calls > MAX_CALLS:
            return await self._over_cap(dialog)
        try:
            if not await self._quota.count_call(user_id):
                raise CallLimitExceeded(user_id)
            found, tokens = await self._recommender.recommend(message, dialog)
        except Exception:
            await self._uncount(dialog)
            raise
        merged = replace(_merge(dialog, found) if found else dialog, calls=calls)
        mode = merged.mode
        symbols = merged.symbols if mode in MULTI_SYMBOL_MODES else merged.symbols[:1]
        ask = _ask(merged)
        if ask is None and (unknown := await self._unknown(symbols)):
            merged = replace(merged, symbols=tuple(s for s in symbols if s not in unknown))
            ask = ASK_UNKNOWN_SYMBOL.format(symbols=", ".join(unknown))
        if ask is not None and merged.calls < MAX_CALLS:
            await self._dialogs.save(replace(merged, last_ask=ask))
            return await self._step(merged, ask=ask, tokens=tokens)
        if ask is not None or mode is None:
            await self._dialogs.delete(merged)
            return await self._step(merged, rejected=REJECTED if mode is None else NO_SYMBOL, tokens=tokens)
        if await self._quota.try_acquire(user_id) is None:
            await self._dialogs.save(merged)
            raise QuotaExceeded(user_id)
        taken = OPTION_KEYS.get(mode, ())
        options = tuple((key, number) for key, number in merged.options if key in taken)
        dropped = tuple((key, number) for key, number in merged.options if key not in taken)
        recommendation = Recommendation(mode=mode, symbols=symbols, start=merged.start, end=merged.end,
                                        amount=merged.amount, note=merged.note, beyond=merged.beyond, options=options,
                                        dropped=dropped,
                                        direction=merged.direction if mode == "CONDITIONAL_PURCHASE" else None)
        await self._dialogs.delete(merged)
        await self._record(mode, merged.beyond)
        return await self._step(merged, recommendation=recommendation, tokens=tokens)

    async def _unknown(self, symbols: tuple[str, ...]) -> tuple[str, ...]:
        """시세에 없거나 상장폐지된 종목(조회에 실패한 종목은 있는 것으로 봄)"""
        quotes = await asyncio.gather(*(self._tools.quote(s) for s in symbols), return_exceptions=True)
        return tuple(symbol for symbol, quote in zip(symbols, quotes, strict=True)
                     if quote is None or (isinstance(quote, Quote) and quote.active is False))

    async def _uncount(self, dialog: RecommendDialog) -> None:
        """답을 못 받은 모델 호출을 대화 호출 수에서 뺌(실패하면 기록만 하고 원래 오류를 그대로)"""
        try:
            await self._dialogs.uncount_call(dialog)
        except Exception:
            log.exception("대화 호출 수 되돌리기 실패")

    async def _over_cap(self, dialog: RecommendDialog) -> DialogStep:
        """상한을 넘은 대화를 모델 없이 끝냄(조건을 다 채웠으면 한도 초과)"""
        await self._dialogs.delete(dialog)
        if _ask(dialog) is None:
            raise QuotaExceeded(dialog.user_id)
        return await self._step(dialog, rejected=REJECTED if dialog.mode is None else NO_SYMBOL, tokens=0)

    async def _step(self, dialog: RecommendDialog, *, tokens: int, ask: str | None = None,
                    recommendation: Recommendation | None = None, rejected: str | None = None) -> DialogStep:
        return DialogStep(dialog_id=dialog.id, ask=ask, recommendation=recommendation, rejected=rejected,
                          remaining=await remaining_or_zero(self._quota, dialog.user_id), tokens=tokens)

    async def _record(self, mode: str, beyond: str | None) -> None:
        """추천한 모드와 안 되는 분류를 하루 통계에 셈(실패하면 기록만 하고 추천은 그대로)"""
        items = [("mode", mode)] + ([("beyond", beyond)] if beyond else [])
        try:
            await self._stats.record(items)
        except Exception:
            log.exception("추천 통계 기록 실패")

"""종목 대화 흐름: 대화 시작과 질문"""
from __future__ import annotations

import asyncio
import logging
import re
from dataclasses import dataclass

from app.core.analysis.dividend import summarize_dividends
from app.core.analysis.trend import YEAR, compute_trend
from app.core.answerer import Answerer
from app.core.messages import DISCLAIMER, REJECTIONS
from app.core.models import (
    AiUnavailable,
    Bar,
    CallLimitExceeded,
    Conversation,
    ConversationNotFound,
    QuotaExceeded,
    Quote,
    StartLimitExceeded,
    StockCard,
    SymbolNotFound,
    Turn,
)
from app.core.ports import ConversationStore, Quota, StatRecorder
from app.core.router import Router
from app.core.tools.market import MarketTools

log = logging.getLogger(__name__)

SYMBOL_PATTERN = re.compile(r"^[A-Z0-9.^-]{1,16}$")


def symbol_code(raw: str) -> str:
    """입력을 시세 목록 표기의 종목 코드로(대문자, 주식 종류 앞 . 은 -)"""
    return raw.strip().upper().replace(".", "-")


async def remaining_or_zero(quota: Quota, user_id: str) -> int:
    """답을 낸 뒤 남은 질문 수(조회에 실패하면 기록만 하고 0, 다음 요청이 다시 셈)"""
    try:
        return await quota.remaining(user_id)
    except Exception:
        log.exception("남은 질문 수 조회 실패")
        return 0


@dataclass(frozen=True)
class StartResult:
    conversation: Conversation
    remaining: int
    card: StockCard | None = None


@dataclass(frozen=True)
class Answered:
    text: str  # 면책 문구를 더한 답


@dataclass(frozen=True)
class Rejected:
    reason: str  # off_topic · advice · prediction · other_symbol · insufficient_data
    text: str


@dataclass(frozen=True)
class AskResult:
    outcome: Answered | Rejected
    remaining: int
    conversation: Conversation
    skill: str | None  # 라우터가 고른 스킬
    llm_calls: int
    tokens: int


def _year_change(bars: list[Bar]) -> float | None:
    """추이 답과 같은 1년 수익률 %(일봉이 1년 치가 안 되면 None)"""
    trend = compute_trend(bars)
    year = next((r.price for r in trend.returns if r.label == "1년"), None) if trend else None
    return round(year, 2) if year is not None else None


class ChatService:
    def __init__(self, tools: MarketTools, store: ConversationStore, quota: Quota,
                 router: Router, answerer: Answerer, stats: StatRecorder, dividend_years: int = 3,
                 lookback_days: int = 400, total_seconds: float = 25.0):
        self._tools = tools
        self._store = store
        self._stats = stats
        self._quota = quota
        self._router = router
        self._answerer = answerer
        self._dividend_years = dividend_years
        self._lookback_days = lookback_days
        self._total_seconds = total_seconds

    async def start(self, user_id: str, raw_symbol: str) -> StartResult:
        """종목 확인 · 대화 생성(AI 호출 · 질문 한도 사용 없음, 하루 시작 수만 셈)"""
        symbol = symbol_code(raw_symbol)
        if not SYMBOL_PATTERN.match(symbol):
            raise SymbolNotFound(symbol)
        if not await self._quota.count_start(user_id):
            raise StartLimitExceeded(user_id)
        quote = await self._tools.quote(symbol)
        if quote is None or quote.active is False:
            raise SymbolNotFound(symbol)
        if quote.active is None:
            log.warning("상장 여부 없음, 통과: symbol=%s", symbol)
        conversation = await self._store.create(user_id, symbol, quote.name)
        await self._record(symbol)
        card = await self._card(symbol, quote)
        return StartResult(conversation=conversation, remaining=await self._quota.remaining(user_id), card=card)

    async def _record(self, symbol: str) -> None:
        """물어본 종목을 하루 통계에 셈(실패하면 기록만 하고 대화는 그대로)"""
        try:
            await self._stats.record([("symbol", symbol)])
        except Exception:
            log.exception("종목 통계 기록 실패")

    async def _card(self, symbol: str, quote: Quote) -> StockCard:
        """현재가 · 1년 변화 · 52주 범위 · 배당 답과 같은 배당 수익률(일봉 · 배당은 동시에, 실패한 쪽 칸만 비움)"""
        bars, dividends = await asyncio.gather(self._tools.bars(symbol, self._lookback_days),
                                               self._tools.dividends(symbol, self._dividend_years),
                                               return_exceptions=True)
        bars = [] if isinstance(bars, BaseException) else bars
        dividends = [] if isinstance(dividends, BaseException) else dividends
        year = bars[-YEAR:]
        paid = summarize_dividends(dividends, quote.price, self._tools.today()).yield_percent
        return StockCard(
            price=quote.price,
            change_1y=_year_change(bars),
            low_52w=min(b.low for b in year) if year else None,
            high_52w=max(b.high for b in year) if year else None,
            dividend_yield=round(paid, 2) if paid else None,
        )

    async def remaining(self, user_id: str) -> int:
        """오늘 남은 질문 수(한도 사용 없음)"""
        return await self._quota.remaining(user_id)

    async def ask(self, user_id: str, conversation_id: str, question: str) -> AskResult:
        """한도 한 칸을 잡고 답변(거절 · 예외 · 취소면 칸 반환, 거절 한도를 넘은 거절은 반환 안 함)"""
        conversation = await self._store.load(user_id, conversation_id)
        if conversation is None:
            raise ConversationNotFound(conversation_id)
        slot = await self._quota.try_acquire(user_id)
        if slot is None:
            raise QuotaExceeded(user_id)
        try:
            outcome, skill, calls, tokens = await self._run_in_time(conversation, question)
            keep = not isinstance(outcome, Rejected) or not await self._returns_slot(user_id, outcome)
        except BaseException:
            await self._release(slot)
            raise
        if not keep:
            await self._release(slot)
        return AskResult(
            outcome=outcome,
            remaining=await remaining_or_zero(self._quota, user_id),
            conversation=conversation,
            skill=skill,
            llm_calls=calls,
            tokens=tokens,
        )

    async def _run_in_time(self, conversation: Conversation,
                           question: str) -> tuple[Answered | Rejected, str | None, int, int]:
        """라우터 · 자료 · 답변을 합친 시간 제한(넘으면 AiUnavailable)"""
        try:
            async with asyncio.timeout(self._total_seconds) as limit:
                return await self._run(conversation, question)
        except TimeoutError as error:
            if limit.expired():
                raise AiUnavailable(f"질문 처리 {self._total_seconds:g}초 초과") from error
            raise

    async def _run(self, conversation: Conversation,
                   question: str) -> tuple[Answered | Rejected, str | None, int, int]:
        if not await self._quota.count_call(conversation.user_id):
            raise CallLimitExceeded(conversation.user_id)
        decision = await self._router.decide(conversation, question)
        if decision.skill is None:
            return self._rejected(conversation, decision.reason or "off_topic"), None, 1, decision.tokens
        skill = decision.skill
        evidence = await skill.gather(conversation.symbol, self._tools)
        if evidence is None:
            return self._rejected(conversation, "insufficient_data"), skill.name, 1, decision.tokens
        completion = await self._answerer.answer(conversation, skill, evidence, question)
        await self._store.append(conversation, Turn(question=question, answer=completion.text, skill=skill.name))
        answered = Answered(text=f"{completion.text}\n\n{DISCLAIMER}")
        return answered, skill.name, 2, decision.tokens + completion.tokens

    async def _returns_slot(self, user_id: str, rejected: Rejected) -> bool:
        """거절이 칸을 돌려받는지(데이터 부족은 늘, 그 밖은 오늘 거절 한도 안일 때)"""
        return rejected.reason == "insufficient_data" or await self._quota.count_reject(user_id)

    async def _release(self, slot: str) -> None:
        """칸 반환(실패하면 기록만 하고 원래 결과를 그대로)"""
        try:
            await self._quota.release(slot)
        except Exception:
            log.exception("한도 칸 반환 실패: slot=%s", slot)

    @staticmethod
    def _rejected(conversation: Conversation, reason: str) -> Rejected:
        return Rejected(reason=reason, text=REJECTIONS[reason].format(symbol=conversation.symbol))

"""chat-service 안쪽에서 쓰는 데이터와 도메인 예외"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date


@dataclass(frozen=True)
class Bar:
    """일봉(close 는 분할만 조정한 종가로 차트와 같음, adj_close 는 배당까지 조정한 종가로 없으면 None)"""
    date: date
    open: float
    high: float
    low: float
    close: float
    adj_close: float | None
    volume: float


@dataclass(frozen=True)
class Quote:
    """현재가(active 가 None 이면 상장 여부 모름)"""
    name: str | None
    price: float
    as_of: date
    active: bool | None


@dataclass(frozen=True)
class Dividend:
    ex_date: date
    amount: float
    currency: str


@dataclass(frozen=True)
class FxRate:
    """원/달러 환율 한 날"""
    date: date
    rate: float


@dataclass(frozen=True)
class Evidence:
    """답변기에 넘기는 자료(lines 는 프롬프트에 한 줄씩)"""
    lines: tuple[str, ...]
    as_of: date


@dataclass(frozen=True)
class Completion:
    text: str
    tokens: int


@dataclass(frozen=True)
class Turn:
    question: str
    answer: str
    skill: str


@dataclass(frozen=True)
class Conversation:
    id: str
    user_id: str
    symbol: str
    name: str | None
    turns: tuple[Turn, ...] = ()

    @property
    def last_turn(self) -> Turn | None:
        return self.turns[-1] if self.turns else None


@dataclass(frozen=True)
class StockCard:
    """종목 대화를 열 때 보이는 숫자(모델 없이 시세 · 일봉 · 배당으로, 구하지 못한 칸은 None)"""
    price: float
    change_1y: float | None  # 1년 전 첫 일봉 종가 대비 %
    low_52w: float | None
    high_52w: float | None
    dividend_yield: float | None  # 최근 1년 배당 합 ÷ 현재가 %


@dataclass(frozen=True)
class RecommendDialog:
    """백테스트 추천 대화 하나(지금까지 채운 칸 · 모델 호출 수 · 직전 되물음)"""
    id: str
    user_id: str
    mode: str | None = None
    symbols: tuple[str, ...] = ()
    start: date | None = None
    end: date | None = None
    amount: float | None = None
    note: str | None = None
    beyond: str | None = None
    options: tuple[tuple[str, float], ...] = ()  # 엔진 요청 이름 그대로의 전략 칸
    direction: str | None = None  # 조건 매수 방향(DROP · RISE)
    calls: int = 0
    last_ask: str | None = None


class SymbolNotFound(Exception):
    """형식이 틀렸거나, 시세가 없거나, 상장폐지된 종목"""


class ConversationNotFound(Exception):
    """없는 · 만료된 · 다른 사용자의 대화"""


class DialogNotFound(Exception):
    """없는 · 만료된 · 끝난 · 다른 사용자의 추천 대화"""


class QuotaExceeded(Exception):
    """오늘 한도를 다 씀"""


class StartLimitExceeded(QuotaExceeded):
    """오늘 대화를 여는 횟수를 다 씀"""


class CallLimitExceeded(QuotaExceeded):
    """오늘 모델을 부르는 횟수를 다 씀"""


class StoreUnavailable(Exception):
    """chat DB 연결 정보가 없거나 연결 · 질의 실패"""


class MarketUnavailable(Exception):
    """시세 API 5xx · 시간 초과 · 연결 실패"""


class AiUnavailable(Exception):
    """OpenAI 오류 · 시간 초과 · 속도 제한"""


class AuthUnavailable(Exception):
    """인증 서버에서 공개키를 못 받음"""


class AdminRoleUnavailable(Exception):
    """user-service 에 관리자 역할을 묻지 못함"""

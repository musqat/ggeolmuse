from datetime import date

from pydantic import BaseModel, Field


class StartRequest(BaseModel):
    symbol: str = Field(min_length=1, max_length=32)


class StockCardResponse(BaseModel):
    price: float
    change_1y: float | None  # %
    low_52w: float | None
    high_52w: float | None
    dividend_yield: float | None  # %


class StartResponse(BaseModel):
    conversation_id: str
    symbol: str
    name: str | None
    remaining: int
    card: StockCardResponse | None  # 모델 없이 시세 · 일봉 · 배당으로 만든 숫자


class AskRequest(BaseModel):
    conversation_id: str = Field(min_length=1, max_length=64)
    message: str = Field(min_length=1, max_length=500)


class QuotaResponse(BaseModel):
    remaining: int


class RecommendStartRequest(BaseModel):
    symbol: str | None = Field(default=None, max_length=10)  # 주식 대화에서 넘어올 때 미리 채울 종목


class RecommendStartResponse(BaseModel):
    dialog_id: str
    ask: str
    remaining: int


class RecommendRequest(BaseModel):
    dialog_id: str = Field(min_length=1, max_length=64)
    message: str = Field(min_length=1, max_length=500)


class RecommendResponse(BaseModel):
    dialog_id: str
    ask: str | None  # 빠진 모드 · 종목 되물음(있으면 설정 칸은 null)
    mode: str | None  # 백테스트 기록과 같은 모드 이름, 조건을 다 채웠을 때만
    symbols: list[str]
    start_date: date | None
    end_date: date | None
    amount: float | None  # 원, 적립식 · 조건 매수는 한 번 살 때 금액
    note: str | None  # 지금 모드로 안 되는 부분 한 줄
    options: dict[str, float] = {}  # 백테스트 요청 이름 그대로의 전략 칸(창 길이 · 손절 · 익절 · 하락률)
    dropped: dict[str, float] = {}  # 말했지만 이 모드에 칸이 없어 뺀 전략 칸(이름은 options 와 같음)
    direction: str | None = None  # 조건부 매수의 조건 방향(DROP · RISE, 말에 없으면 null)
    rejected: str | None  # 백테스트 요청 없이 되묻기 상한에 닿으면 안내 문구
    remaining: int


class AskResponse(BaseModel):
    answer: str
    remaining: int
    conversation_id: str
    symbol: str
    rejected: str | None  # off_topic · advice · prediction · other_symbol · insufficient_data


class Ranked(BaseModel):
    key: str  # 종목 기호 · 모드 · 분류 키
    label: str  # 화면에 보이는 이름(종목은 기호 그대로)
    count: int


class ChatStatsResponse(BaseModel):
    days: int
    conversations: int  # 종목 대화 수
    recommendations: int  # 조건을 다 채운 전략 추천 수
    beyond_requests: int  # 그 가운데 지금 모드로 안 되는 부분이 있던 수
    symbols: list[Ranked]  # 물어본 종목, 많은 순
    modes: list[Ranked]  # 추천한 전략(있는 모드), 많은 순
    beyond: list[Ranked]  # 원하는데 없는 전략 분류, 많은 순

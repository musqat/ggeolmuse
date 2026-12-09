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
    rejected: str | None  # 백테스트 요청 없이 되묻기 상한에 닿으면 안내 문구
    remaining: int


class AskResponse(BaseModel):
    answer: str
    remaining: int
    conversation_id: str
    symbol: str
    rejected: str | None  # off_topic · advice · prediction · other_symbol · insufficient_data


class Wish(BaseModel):
    summary: str
    count: int


class WishesResponse(BaseModel):
    days: int
    wishes: list[Wish]  # 많이 원한 순

from datetime import date

from pydantic import BaseModel, Field


class StartRequest(BaseModel):
    symbol: str = Field(min_length=1, max_length=32)


class StartResponse(BaseModel):
    conversation_id: str
    symbol: str
    name: str | None
    remaining: int


class AskRequest(BaseModel):
    conversation_id: str = Field(min_length=1, max_length=64)
    message: str = Field(min_length=1, max_length=500)


class QuotaResponse(BaseModel):
    remaining: int


class RecommendRequest(BaseModel):
    message: str = Field(min_length=1, max_length=500)


class RecommendResponse(BaseModel):
    mode: str | None  # 백테스트 기록과 같은 모드 이름, 거절이면 null
    symbols: list[str]
    start_date: date | None
    end_date: date | None
    amount: float | None  # 원, 적립식 · 조건 매수는 한 번 살 때 금액
    note: str | None  # 지금 모드로 안 되는 부분 한 줄
    rejected: str | None  # 백테스트 요청이 아니면 안내 문구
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

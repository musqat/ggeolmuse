from fastapi import Request

from app.core.chat_service import ChatService
from app.core.ports import StatStore
from app.core.recommend import RecommendService


def get_chat_service(request: Request) -> ChatService:
    return request.app.state.chat_service


def get_recommend_service(request: Request) -> RecommendService:
    return request.app.state.recommend_service


def get_stat_store(request: Request) -> StatStore:
    return request.app.state.stat_store

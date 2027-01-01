from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

SECRETS_DIR = Path("/etc/secrets")


def secrets_dir(path: Path) -> Path | None:
    """시크릿 파일 폴더(없으면 None)"""
    return path if path.is_dir() else None


class Settings(BaseSettings):
    # 파일 이름은 필드 이름(대소문자 무관), 환경변수가 파일보다 우선
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", secrets_dir=secrets_dir(SECRETS_DIR))

    openai_api_key: str = ""
    openai_model_main: str = "gpt-4o"
    openai_model_router: str = "gpt-4o-mini"

    redis_host: str = "redis"
    redis_port: int = 6379
    redis_password: str = ""  # 비어 있으면 안 보냄

    market_data_base_url: str = "http://market-data-service:8083"
    user_service_base_url: str = "http://user-service:8080"

    keycloak_jwks_url: str = (
        "http://keycloak:8080/realms/muscathan/protocol/openid-connect/certs"
    )
    keycloak_issuers: str = "http://keycloak:8080/realms/muscathan"  # 받는 토큰의 iss, 쉼표로 여럿
    keycloak_client_ids: str = "ggeolmuse-client,ggeolmuse-frontend"  # 받는 토큰의 azp, 쉼표로 여럿

    # market-data 내부 API 에 싣는 서비스 토큰(client_credentials)
    keycloak_token_url: str = "http://keycloak:8080/realms/muscathan/protocol/openid-connect/token"
    keycloak_service_client_id: str = "ggeolmuse-service-chat"
    keycloak_service_client_secret: str = ""

    daily_limit: int = 5
    daily_reject_limit: int = 20
    daily_start_limit: int = 30
    daily_call_limit: int = 150  # 모델 호출 총량(질문 · 거절 · 추천 대화 되물음 모두)
    ohlc_lookback_days: int = 400
    dividend_lookback_years: int = 3
    max_answer_tokens: int = 700

    conversation_ttl_hours: int = 5
    history_turns: int = 3
    history_answer_chars: int = 800

    market_timeout_seconds: float = 5.0
    router_timeout_seconds: float = 5.0
    answer_timeout_seconds: float = 15.0
    question_timeout_seconds: float = 25.0  # 질문 하나의 라우터 · 시세 · 답변을 합친 시간(게이트웨이 30초보다 짧게)
    redis_timeout_seconds: float = 2.0  # 연결 · 응답 각각

    # 대화 통계를 두는 chat DB(jdbc 모양, 비우면 기록하지 않음)
    db_url_chat: str = ""
    db_username_chat: str = ""
    db_password_chat: str = ""
    db_timeout_seconds: float = 3.0


settings = Settings()

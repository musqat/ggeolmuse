-- 지운 계좌의 삭제 이벤트 기록(trade 가 그 계좌의 체결 · 보유를 지우게, 보낸 행은 하루 뒤 지움)
CREATE TABLE IF NOT EXISTS account_deletions (
    account_id         BIGINT       PRIMARY KEY,
    user_id            BIGINT       NOT NULL,
    account_number     VARCHAR(20)  NOT NULL,
    account_name       VARCHAR(50)  NOT NULL,
    deletion_reason    VARCHAR(255) NOT NULL,
    deleted_at         TIMESTAMP    NOT NULL,
    event_published_at TIMESTAMP
);

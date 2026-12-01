-- 스케줄 작업마다 마지막으로 성공한 시각(epoch 초, 다시 뜬 파드가 읽어 지표를 이어 냄)
CREATE TABLE task_success (
    task         VARCHAR(64) NOT NULL PRIMARY KEY,
    succeeded_at BIGINT      NOT NULL
);

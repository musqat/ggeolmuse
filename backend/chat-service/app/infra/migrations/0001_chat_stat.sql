-- 물어본 종목 · 추천 전략 · 안 되는 분류의 하루 횟수(옛 시작 코드가 만든 표가 있으면 그대로 씀)
CREATE TABLE IF NOT EXISTS chat_stat (
    day date NOT NULL,
    kind varchar(16) NOT NULL,
    item varchar(40) NOT NULL,
    count integer NOT NULL,
    PRIMARY KEY (day, kind, item)
);

-- 옛 원한 전략 표
DROP TABLE IF EXISTS chat_wish;

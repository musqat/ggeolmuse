package com.muscat.trade.domain.dto;

import java.time.LocalDateTime;

// changed 는 맞춘 체결 수, failed 는 분할 목록을 못 받았거나 반영이 실패한 종목 수, reconcileFailed 는 보내지 못한 배당 몫 재계산 요청 수
public record SplitBackfillResult(int changed, int failed, int reconcileFailed, LocalDateTime finishedAt) {
}

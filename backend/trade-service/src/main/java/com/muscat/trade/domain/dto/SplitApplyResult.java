package com.muscat.trade.domain.dto;

// 맞춘 체결 수와 보내지 못한 배당 몫 재계산 요청 수
public record SplitApplyResult(int adjusted, int reconcileFailed) {
}

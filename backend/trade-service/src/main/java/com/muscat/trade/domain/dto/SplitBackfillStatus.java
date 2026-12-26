package com.muscat.trade.domain.dto;

// 현재 파드에서 진행 중인지와 마지막 결과(아직 없으면 빈 값)
public record SplitBackfillStatus(boolean running, SplitBackfillResult last) {
}

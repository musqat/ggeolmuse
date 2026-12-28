package com.muscat.trade.domain.dto;

// 어느 파드에서든 진행 중인지와 현재 파드의 마지막 결과(아직 없으면 빈 값)
public record SplitBackfillStatus(boolean running, SplitBackfillResult last) {
}

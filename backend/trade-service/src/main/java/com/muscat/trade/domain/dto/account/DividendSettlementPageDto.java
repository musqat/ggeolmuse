package com.muscat.trade.domain.dto.account;

import java.util.List;

// user 배당 정산 한 쪽
public record DividendSettlementPageDto(List<DividendSettlementDto> content, boolean last) {
}

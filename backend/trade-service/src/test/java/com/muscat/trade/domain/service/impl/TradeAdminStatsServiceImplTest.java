package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.domain.dto.SymbolTradeCount;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse.Ranked;
import com.muscat.trade.domain.repository.TradeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("관리자 거래 통계")
class TradeAdminStatsServiceImplTest {

  private final TradeRepository tradeRepository = mock(TradeRepository.class);
  // UTC 15:30 은 한국 다음 날 00:30
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T15:30:00Z"), ZoneOffset.UTC);
  private final TradeAdminStatsServiceImpl service = new TradeAdminStatsServiceImpl(tradeRepository, clock);

  @Test
  @DisplayName("한국 날짜로 오늘 포함 며칠의 완료 체결만 묻고 상위 10 을 순서대로 준다")
  void koreanDayWindowAndTopTen() {
    LocalDateTime from = LocalDateTime.of(2026, 12, 4, 0, 0);
    given(tradeRepository.countByStatusAndExecutedAtGreaterThanEqual(TradeStatus.COMPLETED, from)).willReturn(5L);
    given(tradeRepository.countBySymbolSince(TradeStatus.COMPLETED, from, 10))
      .willReturn(List.of(new SymbolTradeCount("AAPL", 3), new SymbolTradeCount("TSLA", 2)));

    TradeAdminStatsResponse stats = service.stats(7);

    assertThat(stats).isEqualTo(new TradeAdminStatsResponse(7, 5, List.of(new Ranked("AAPL", 3), new Ranked("TSLA", 2))));
  }
}

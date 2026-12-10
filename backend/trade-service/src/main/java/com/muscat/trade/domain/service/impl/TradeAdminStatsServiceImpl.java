package com.muscat.trade.domain.service.impl;

import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse.Ranked;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.TradeAdminStatsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 체결 표를 종목별로 묶어 셈(체결 시각은 한국 벽시계)
@Service
@RequiredArgsConstructor
public class TradeAdminStatsServiceImpl implements TradeAdminStatsService {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  private final TradeRepository tradeRepository;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public TradeAdminStatsResponse stats(int days) {
    LocalDateTime from = LocalDate.ofInstant(clock.instant(), KST).minusDays(days - 1L).atStartOfDay();
    long trades = tradeRepository.countByStatusAndExecutedAtGreaterThanEqual(TradeStatus.COMPLETED, from);
    var symbols = tradeRepository.countBySymbolSince(TradeStatus.COMPLETED, from, TOP).stream()
      .map(row -> new Ranked(row.symbol(), row.count()))
      .toList();
    return new TradeAdminStatsResponse(days, trades, symbols);
  }
}

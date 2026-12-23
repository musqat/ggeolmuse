package com.muscat.trade.domain.service.impl;

import com.muscat.trade.domain.dto.response.DividendResponseDto;
import com.muscat.trade.domain.dto.response.TransactionHistoryItem;
import com.muscat.trade.domain.dto.response.TransactionHistoryItem.DividendItem;
import com.muscat.trade.domain.dto.response.TransactionHistoryItem.TradeItem;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.DividendService;
import com.muscat.trade.domain.service.TransactionHistoryService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransactionHistoryServiceImpl implements TransactionHistoryService {

  private static final int MAX_TRADES = 1000;

  private final TradeRepository tradeRepository;
  private final DividendService dividendService;

  @Override
  public List<TransactionHistoryItem> history(String userId) {
    List<Trade> trades = tradeRepository.findByUserIdOrderByExecutedAtDesc(userId, PageRequest.of(0, MAX_TRADES))
      .getContent();
    List<DividendResponseDto> dividends = dividendService.getUserDividends(userId);

    List<TransactionHistoryItem> items = new ArrayList<>(trades.size() + dividends.size());
    trades.forEach(trade -> items.add(TradeItem.from(trade)));
    dividends.forEach(dividend -> items.add(DividendItem.from(dividend)));
    items.sort(Comparator.comparing(TransactionHistoryItem::date, Comparator.nullsLast(Comparator.reverseOrder())));

    log.info("거래 내역 조회 완료: userId={}, 매매 {} 건, 배당 {} 건", userId, trades.size(), dividends.size());
    return items;
  }
}

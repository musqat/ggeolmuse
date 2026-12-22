package com.muscat.marketdata.datasource.sec;

import java.math.BigDecimal;
import java.util.Map;

// 미국 예탁증서 한 증서가 나타내는 본주 수(SEC 공시의 주식 수가 본주 기준인 종목만, 출처는 20-F · 10-Q 표지와 본문)
public final class DepositaryRatios {

  private static final Map<String, BigDecimal> RATIOS = Map.ofEntries(
    ratio("AKTX", "80000"),
    ratio("AMX", "20"),
    ratio("ASX", "2"),
    ratio("BCS", "4"),
    ratio("CX", "10"),
    ratio("DEO", "4"),
    ratio("E", "2"),
    ratio("EDU", "10"),
    ratio("GSK", "2"),
    ratio("HDB", "3"),
    ratio("HLN", "2"),
    ratio("HSBC", "5"),
    ratio("HTHT", "10"),
    ratio("NGG", "5"),
    ratio("NTES", "5"),
    ratio("ONC", "13"),
    ratio("PBR", "2"),
    ratio("PBR-A", "2"),
    ratio("PUK", "2"),
    ratio("RTO", "5"),
    ratio("RYAAY", "2"),
    ratio("SHEL", "2"),
    ratio("SMFG", "0.6"),
    ratio("SNY", "0.5"),
    ratio("TM", "10"),
    ratio("TS", "2"),
    ratio("TSM", "5"),
    ratio("UMC", "5"));

  private DepositaryRatios() {
  }

  // 표에 없는 종목은 1
  public static BigDecimal of(String symbol) {
    return RATIOS.getOrDefault(symbol, BigDecimal.ONE);
  }

  private static Map.Entry<String, BigDecimal> ratio(String symbol, String shares) {
    return Map.entry(symbol, new BigDecimal(shares));
  }
}

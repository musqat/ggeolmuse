package com.muscat.backtest.domain.dto.request;

/**
 * 이력에 남기는 설정 출처를 실은 요청
 */
public interface HistorySource {

  // 설정을 가져온 곳(recommend, 직접 넣었으면 null)
  String getSource();
}

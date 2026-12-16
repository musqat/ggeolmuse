package com.muscat.backtest.domain.service;

import com.muscat.backtest.domain.dto.request.MaSensitivityRequest;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse;

// 이동평균 교차 기간 민감도 격자
public interface MaSensitivityService {

  // 짧은 · 긴 기간 후보 칸마다 같은 설정으로 실행한 지표 · 순위(이력에 남기지 않음)
  MaSensitivityResponse run(MaSensitivityRequest request);
}

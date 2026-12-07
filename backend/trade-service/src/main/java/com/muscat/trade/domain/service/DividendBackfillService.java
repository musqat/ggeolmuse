package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.response.PayoutDiffResponse;
import java.util.List;

// 배당 몫 백필과 불일치 미리 보기
public interface DividendBackfillService {

  int requestAll();

  List<PayoutDiffResponse> diff();
}

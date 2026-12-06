package com.muscat.marketdata.domain.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// 지정 종목 캔들 재수집 요청
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RefreshRequest {

  // 한 요청에 받는 종목 수 상한
  public static final int MAX_SYMBOLS = 200;

  @Size(max = MAX_SYMBOLS)
  private List<@NotBlank String> symbols;
  private LocalDate from;
}

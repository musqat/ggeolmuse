package com.muscat.marketdata.domain.dto.admin;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// 종목 추가 요청(이름 · 나라 · 통화 · 종류는 비워도 됨, 길이는 종목 테이블 칸 길이)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateAssetRequest {

  // 소문자도 받고 서비스가 대문자로 바꿈
  @NotBlank
  @Pattern(regexp = "^[A-Za-z0-9.^-]{1,16}$")
  private String symbol;

  @Size(max = 256)
  private String name;

  @Size(max = 3)
  private String country;

  @Size(max = 3)
  private String currency;

  @Size(max = 16)
  private String assetType;

  private boolean collectData = false;
  // 비우면 끝은 오늘, 시작은 끝에서 365일 전
  private LocalDate fromDate;
  private LocalDate toDate;
  private boolean includeDividends = false;

  // 수집 기간을 둘 다 주면 시작이 끝보다 늦지 않음
  @JsonIgnore
  @AssertTrue
  public boolean isDateRangeValid() {
    return fromDate == null || toDate == null || !fromDate.isAfter(toDate);
  }
}

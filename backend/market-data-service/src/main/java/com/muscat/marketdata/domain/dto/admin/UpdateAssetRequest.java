package com.muscat.marketdata.domain.dto.admin;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// 종목 이름 수정 요청(빈 이름은 서비스가 거절)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateAssetRequest {

  @Size(max = 256)
  private String name;
}

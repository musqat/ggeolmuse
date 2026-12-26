package com.muscat.user.domain.user.dto.request;

import com.muscat.user.common.validation.ValidNickname;
import com.muscat.user.common.validation.ValidPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Schema(description = "사용자 회원가입 요청")
public class RegisterRequestDto {

  @Schema(description = "사용자 이메일", example = "user@ggeolmuse.com", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
  @NotBlank(message = "이메일은 필수입니다")
  @Email(message = "올바른 이메일 형식이 아닙니다")
  @Size(max = 255, message = "이메일은 255자까지입니다")
  private String email;

  @Schema(description = "비밀번호", example = "password123!", requiredMode = Schema.RequiredMode.REQUIRED, minLength = 8, maxLength = 72)
  @ValidPassword
  private String password;

  @Schema(description = "사용자 닉네임(영문 · 숫자 · 한글 · _)", example = "투자왕김과장", requiredMode = Schema.RequiredMode.REQUIRED, minLength = 2, maxLength = 20)
  @NotNull(message = "닉네임은 필수입니다")
  @ValidNickname
  private String nickname;

}

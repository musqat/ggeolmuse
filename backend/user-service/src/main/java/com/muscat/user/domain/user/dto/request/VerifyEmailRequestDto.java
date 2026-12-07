package com.muscat.user.domain.user.dto.request;

import jakarta.validation.constraints.NotBlank;

// 메일로 받은 이메일 인증 토큰
public record VerifyEmailRequestDto(@NotBlank String token) {
}

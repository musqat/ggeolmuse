package com.muscat.user.domain.user.service;

import com.muscat.user.domain.user.entity.User;

// 이메일 인증 · 비밀번호 재설정
public interface UserEmailService {

  // 이메일 토큰 검증 + Keycloak · 로컬 이메일 인증 + 이메일 토큰 삭제
  User verifyEmail(String token);

  // 기존 이메일 토큰 삭제 + 새 이메일 토큰 생성 + 메일 재발송
  void resendVerificationEmail(String email);

  // 비밀번호 재설정 요청 (토큰 생성 + 이메일 발송)
  void requestPasswordReset(String email);

  // 비밀번호 재설정 (토큰 검증 + 비밀번호 변경)
  void resetPassword(String token, String newPassword);

  // Admin: 이메일 강제 인증
  User adminVerifyEmail(Long userId);

  // 가입한 사용자에게 이메일 인증 토큰 발급 · 메일 발송(기존 토큰 삭제)
  void issueVerificationToken(User user);
}

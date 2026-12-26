package com.muscat.user.domain.user.service;

import com.muscat.user.domain.user.dto.request.UpdateProfileRequestDto;
import com.muscat.user.domain.user.entity.User;
import java.time.Instant;

// 가입 · 프로필 · 비밀번호 변경 · 탈퇴
public interface UserService {

  // 회원가입 + 이메일 토큰 생성 + 메일 발송
  User registerUser(String email, String password, String nickname);

  // Keycloak OAuth 사용자 동기화(email_verified 클레임이 참일 때만 인증 상태)
  User createUserFromKeycloak(String keycloakId, String email, String nickname, boolean emailVerified);

  // 내 프로필(Keycloak ID 로 찾고, 없으면 토큰 정보로 만들고, 토큰 email 이 다르면 맞춤)
  User getOrCreateProfile(String keycloakId, String email, String nickname, boolean emailVerified);

  // 닉네임 변경
  User updateProfile(String keycloakId, UpdateProfileRequestDto request);

  // 비밀번호 변경(현재 비밀번호 대조 뒤 Keycloak 과 DB 해시를 같이)
  void changePassword(String keycloakId, String currentPassword, String newPassword);

  // 회원 탈퇴(본인 확인은 비밀번호, 없으면 구글 토큰의 로그인 시각 authTime 이 최근인지)
  void deleteAccount(String keycloakId, String password, Instant authTime);

  // 미인증 사용자를 탈퇴와 같은 길로 지움(그사이 인증했으면 false)
  boolean deleteUnverified(Long userId);

  // Admin: 강제 닉네임 변경
  User adminUpdateNickname(Long userId, String nickname);

  // Admin: 강제 비밀번호 변경
  void adminUpdatePassword(Long userId, String newPassword);

  // Admin: 강제 탈퇴(자기 계정은 못 함)
  void adminDeleteUser(Long userId, String actorKeycloakId);
}

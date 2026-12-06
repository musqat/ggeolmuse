package com.muscat.user.domain.user.port;

// 사용자 삭제 이벤트 발행 포트
public interface UserEventPort {

  void publishUserDeleted(String keycloakId);
}

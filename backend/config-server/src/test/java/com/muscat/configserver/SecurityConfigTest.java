package com.muscat.configserver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.web.servlet.client.RestTestClient;

// config-server 관리 포트 · API 포트 인증
@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
  "spring.profiles.active=native",
  "spring.cloud.config.server.native.search-locations=classpath:/config-repo/",
  "management.server.port=0",
  "CONFIG_SERVER_PASSWORD=test-password"})
class SecurityConfigTest {

  @Autowired
  private RestTestClient rest;

  @LocalManagementPort
  private int managementPort;

  @Test
  @DisplayName("관리 포트의 health 는 인증 없이 열린다")
  void managementHealthIsOpen() {
    String body = rest.get().uri("http://localhost:" + managementPort + "/actuator/health")
      .exchange()
      .expectStatus().isOk()
      .expectBody(String.class).returnResult().getResponseBody();

    assertThat(body).contains("\"status\":\"UP\"");
  }

  @Test
  @DisplayName("API 포트의 actuator 모양 경로는 설정 요청으로 받아 인증이 필요하다")
  void apiPortActuatorPathNeedsAuth() {
    rest.get().uri("/actuator/health").exchange().expectStatus().isUnauthorized();
  }

  @Test
  @DisplayName("설정 요청은 인증이 없으면 401")
  void configRequestWithoutAuthIsRejected() {
    rest.get().uri("/demo-service/default").exchange().expectStatus().isUnauthorized();
  }

  @Test
  @DisplayName("인증한 설정 요청은 저장소의 값을 받는다")
  void configRequestWithAuthReturnsValues() {
    String body = rest.get().uri("/demo-service/default")
      .headers(headers -> headers.setBasicAuth("config", "test-password"))
      .exchange()
      .expectStatus().isOk()
      .expectBody(String.class).returnResult().getResponseBody();

    assertThat(body).contains("\"demo.greeting\":\"hello\"");
  }
}

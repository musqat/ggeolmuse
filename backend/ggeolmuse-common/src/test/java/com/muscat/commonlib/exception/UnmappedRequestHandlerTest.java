package com.muscat.commonlib.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@DisplayName("컨트롤러가 없는 요청의 오류 응답")
@SpringBootTest(classes = UnmappedRequestHandlerTest.App.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class UnmappedRequestHandlerTest {

  @LocalServerPort
  private int port;

  // 서비스처럼 /api 밖(오류 재전달 경로 포함)을 모두 막는 보안 체인
  @SpringBootConfiguration
  @EnableWebSecurity
  @ImportAutoConfiguration({
    TomcatServletWebServerAutoConfiguration.class,
    DispatcherServletAutoConfiguration.class,
    WebMvcAutoConfiguration.class,
    ErrorMvcAutoConfiguration.class,
    SecurityAutoConfiguration.class,
    SecurityFilterAutoConfiguration.class
  })
  @Import({UnmappedRequestHandler.class, Probe.class})
  static class App {

    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
      return http
        .authorizeHttpRequests(auth -> auth.requestMatchers("/api/**").permitAll().anyRequest().denyAll())
        .build();
    }
  }

  @RestController
  static class Probe {

    @PostMapping("/api/orders")
    String order() {
      return "ok";
    }
  }

  @Test
  @DisplayName("없는 주소는 404 와 오류 코드로 응답한다")
  void unknownPath() throws Exception {
    HttpResponse<String> response = get("/api/none");

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.body()).contains("\"errorCode\":\"RESOURCE_NOT_FOUND\"");
  }

  @Test
  @DisplayName("받지 않는 메서드는 405 와 오류 코드 · 받는 메서드로 응답한다")
  void wrongMethod() throws Exception {
    HttpResponse<String> response = get("/api/orders");

    assertThat(response.statusCode()).isEqualTo(405);
    assertThat(response.headers().firstValue("Allow")).hasValue("POST");
    assertThat(response.body()).contains("\"errorCode\":\"METHOD_NOT_ALLOWED\"");
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
        HttpResponse.BodyHandlers.ofString());
    }
  }
}

package com.muscat.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("JWKS 응답이 멈출 때")
class JwtDecoderTimeoutTest {

  private final CountDownLatch release = new CountDownLatch(1);
  private HttpServer jwks;

  @AfterEach
  void stop() {
    release.countDown();
    jwks.stop(0);
  }

  private static String b64(String json) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("Keycloak 이 키를 안 주고 멈춰도 검증은 몇 초 안에 실패로 끝난다(요청이 매달리지 않음)")
  void hungJwksFailsFast() throws Exception {
    jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    jwks.createContext("/certs", exchange -> {
      try {
        release.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      exchange.close();
    });
    jwks.start();
    String uri = "http://127.0.0.1:" + jwks.getAddress().getPort() + "/certs";
    String token = b64("{\"alg\":\"RS256\",\"kid\":\"k1\"}") + "." + b64("{\"sub\":\"u\"}") + ".c2ln";

    long start = System.nanoTime();
    Throwable error = SecurityConfig.buildJwtDecoder(uri, List.of("i"), List.of("c")).decode(token)
      .map(jwt -> (Throwable) null)
      .onErrorResume(e -> reactor.core.publisher.Mono.just(e))
      .block(Duration.ofSeconds(15));

    assertThat(error).isNotNull();
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(8));
  }
}

package com.muscat.commonlib.config;

import static org.assertj.core.api.Assertions.assertThat;

import feign.FeignException;
import feign.Request;
import feign.Response;
import feign.codec.ErrorDecoder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("내부 호출 거부 세기")
class RejectedInternalCallsTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final ErrorDecoder decoder = new FeignConfig().errorDecoder(registry);

  private static Response response(int status, String path) {
    Request request = Request.create(Request.HttpMethod.GET, "http://market-data-service:8083" + path,
      Map.of(), null, StandardCharsets.UTF_8, null);
    return Response.builder().status(status).reason("x").request(request).headers(Map.of()).build();
  }

  private double rejected(String status) {
    return registry.get("internal.call.rejected").tag("status", status).counter().count();
  }

  @Test
  @DisplayName("기동할 때 401 · 403 수를 0 으로 둔다")
  void registersZeroAtStart() {
    assertThat(rejected("401")).isZero();
    assertThat(rejected("403")).isZero();
  }

  @Test
  @DisplayName("내부 경로의 401 · 403 만 세고 예외는 그대로 돌려준다")
  void countsInternalRejections() {
    Exception forbidden = decoder.decode("MarketServiceClient#getSplits(String,String)",
      response(403, "/api/internal/market/splits/NVDA"));
    decoder.decode("MarketServiceClient#getPrices(List)", response(401, "/api/internal/market/prices"));
    decoder.decode("PublicClient#get()", response(403, "/api/market/symbols"));
    decoder.decode("MarketServiceClient#getSplits(String,String)", response(500, "/api/internal/market/splits/NVDA"));

    assertThat(forbidden).isInstanceOf(FeignException.Forbidden.class);
    assertThat(rejected("403")).isEqualTo(1);
    assertThat(rejected("401")).isEqualTo(1);
  }
}

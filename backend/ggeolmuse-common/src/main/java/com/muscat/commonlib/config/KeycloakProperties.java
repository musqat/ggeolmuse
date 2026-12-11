package com.muscat.commonlib.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "keycloak")
public class KeycloakProperties {

  private String authServerUrl;
  private String realm;
  private String resource;
  private Credentials credentials = new Credentials();

  @Data
  public static class Credentials {

    private String secret;
  }

}

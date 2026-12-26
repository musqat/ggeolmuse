package com.muscat.user.config.mail;

import java.util.Properties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration
@Slf4j
public class MailConfig {

  @Value("${spring.mail.host:smtp.gmail.com}")
  private String host;

  @Value("${spring.mail.port:587}")
  private int port;

  // 환경변수에서 직접 읽기
  @Value("${MAIL_USERNAME:#{null}}")
  private String username;

  @Value("${MAIL_PASSWORD:#{null}}")
  private String password;

  @Value("${spring.mail.properties.mail.smtp.auth:true}")
  private boolean smtpAuth;

  @Value("${spring.mail.properties.mail.smtp.starttls.enable:true}")
  private boolean starttlsEnable;

  // 연결 · 읽기 · 쓰기 제한 시간(ms)
  @Value("${spring.mail.properties.mail.smtp.connectiontimeout:5000}")
  private int connectionTimeout;

  @Value("${spring.mail.properties.mail.smtp.timeout:5000}")
  private int readTimeout;

  @Value("${spring.mail.properties.mail.smtp.writetimeout:5000}")
  private int writeTimeout;

  @Bean
  public JavaMailSender javaMailSender() {
    JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
    mailSender.setHost(host);
    mailSender.setPort(port);

    if (username != null && !username.isEmpty()) {
      mailSender.setUsername(username);
    }

    if (password != null && !password.isEmpty()) {
      mailSender.setPassword(password);
    }

    Properties props = mailSender.getJavaMailProperties();
    props.put("mail.transport.protocol", "smtp");
    props.put("mail.smtp.auth", smtpAuth);
    props.put("mail.smtp.starttls.enable", starttlsEnable);
    props.put("mail.smtp.starttls.required", starttlsEnable);
    props.put("mail.smtp.connectiontimeout", connectionTimeout);
    props.put("mail.smtp.timeout", readTimeout);
    props.put("mail.smtp.writetimeout", writeTimeout);
    props.put("mail.debug", "false");

    log.info("JavaMailSender 빈 생성 완료 - host: {}, port: {}, username: {}",
      host, port, username != null ? username : "not set");

    return mailSender;
  }
}

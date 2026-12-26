package com.muscat.user.config.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@DisplayName("메일 발송 설정")
class MailConfigTest {

  private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(MailConfig.class);

  @Test
  @DisplayName("연결만 받고 응답하지 않는 SMTP 서버에는 제한 시간 뒤 실패한다")
  void silentServer_FailsAfterTimeout() throws Exception {
    try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      context.withPropertyValues(
        "spring.mail.host=" + silent.getInetAddress().getHostAddress(),
        "spring.mail.port=" + silent.getLocalPort(),
        "MAIL_USERNAME=user",
        "MAIL_PASSWORD=pass",
        "spring.mail.properties.mail.smtp.timeout=200"
      ).run(ctx -> {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom("noreply@example.com");
        message.setTo("user@example.com");

        assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
          assertThatThrownBy(() -> ctx.getBean(JavaMailSender.class).send(message)).isInstanceOf(MailSendException.class));
      });
    }
  }

  @Test
  @DisplayName("설정이 없어도 연결 · 읽기 · 쓰기에 5초 제한을 둔다")
  void noSettings_DefaultTimeouts() {
    context.run(ctx -> {
      Properties properties = ctx.getBean(JavaMailSenderImpl.class).getJavaMailProperties();
      assertThat(properties).containsEntry("mail.smtp.connectiontimeout", 5000)
        .containsEntry("mail.smtp.timeout", 5000)
        .containsEntry("mail.smtp.writetimeout", 5000);
    });
  }
}

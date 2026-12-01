package com.checkout.payment.gateway.configuration;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class ApplicationConfiguration {

  @Bean
  public RestTemplate restTemplate(RestTemplateBuilder builder, PaymentProperties properties) {
    return builder
        .setConnectTimeout(properties.bank().connectTimeout())
        .setReadTimeout(properties.bank().readTimeout())
        .build();
  }

  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }
}

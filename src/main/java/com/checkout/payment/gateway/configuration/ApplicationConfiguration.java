package com.checkout.payment.gateway.configuration;

import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.time.Clock;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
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

  // Card number and CVV must arrive as JSON strings; coercing numbers would lose leading zeros.
  @Bean
  public Jackson2ObjectMapperBuilderCustomizer rejectNumbersForStringFields() {
    return builder -> builder.postConfigurer(mapper -> mapper.coercionConfigFor(LogicalType.Textual)
        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail));
  }

  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }
}

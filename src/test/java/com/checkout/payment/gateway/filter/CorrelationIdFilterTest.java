package com.checkout.payment.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

  private final CorrelationIdFilter filter = new CorrelationIdFilter();
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/payments");
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final AtomicReference<String> idSeenByChain = new AtomicReference<>();
  private final FilterChain chain =
      (req, res) -> idSeenByChain.set(MDC.get(CorrelationIdFilter.MDC_KEY));

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void usesIncomingRequestId() throws Exception {
    request.addHeader("X-Request-Id", "merchant-req-123");

    filter.doFilter(request, response, chain);

    assertThat(idSeenByChain.get()).isEqualTo("merchant-req-123");
    assertThat(response.getHeader("X-Request-Id")).isEqualTo("merchant-req-123");
  }

  @Test
  void generatesRequestIdWhenMissing() throws Exception {
    filter.doFilter(request, response, chain);

    String id = response.getHeader("X-Request-Id");
    assertThat(id).isNotBlank();
    assertThat(UUID.fromString(id)).isNotNull();
    assertThat(idSeenByChain.get()).isEqualTo(id);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  ", "abc\nFAKE LOG LINE", "has spaces", "semi;colon", "<script>"})
  void replacesInvalidRequestId(String invalid) throws Exception {
    request.addHeader("X-Request-Id", invalid);

    filter.doFilter(request, response, chain);

    String id = response.getHeader("X-Request-Id");
    assertThat(id).isNotEqualTo(invalid);
    assertThat(UUID.fromString(id)).isNotNull();
  }

  @Test
  void replacesOverlyLongRequestId() throws Exception {
    request.addHeader("X-Request-Id", "a".repeat(65));

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader("X-Request-Id")).hasSize(36);
  }

  @Test
  void acceptsRequestIdAtMaximumLength() throws Exception {
    String id = "a".repeat(64);
    request.addHeader("X-Request-Id", id);

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader("X-Request-Id")).isEqualTo(id);
  }

  @Test
  void clearsRequestIdAfterRequest() throws Exception {
    request.addHeader("X-Request-Id", "merchant-req-123");

    filter.doFilter(request, response, chain);

    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  @Test
  void clearsRequestIdEvenWhenRequestFails() {
    FilterChain failingChain = (req, res) -> {
      throw new IllegalStateException("boom");
    };

    assertThatThrownBy(() -> filter.doFilter(request, response, failingChain))
        .isInstanceOf(IllegalStateException.class);
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }
}

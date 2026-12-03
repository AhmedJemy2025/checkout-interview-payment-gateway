package com.checkout.payment.gateway.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.checkout.payment.gateway.client.AcquiringBankClient;
import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.exception.IdempotencyKeyMismatchException;
import com.checkout.payment.gateway.exception.PaymentFailedException;
import com.checkout.payment.gateway.exception.PaymentNotFoundException;
import com.checkout.payment.gateway.exception.PaymentRejectedException;
import com.checkout.payment.gateway.idempotency.IdempotencyStore;
import com.checkout.payment.gateway.idempotency.RequestFingerprint;
import com.checkout.payment.gateway.metrics.PaymentMetrics;
import com.checkout.payment.gateway.model.Payment;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.repository.PaymentsRepository;
import com.checkout.payment.gateway.validation.PaymentRequestValidator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

class PaymentGatewayServiceTest {

  private static final PaymentRequest REQUEST =
      new PaymentRequest("2222405343248877", 4, 2028, "GBP", 100, "987");

  private final PaymentsRepository repository = new PaymentsRepository();
  private final AcquiringBankClient bankClient = mock(AcquiringBankClient.class);
  private final PaymentRequestValidator validator = mock(PaymentRequestValidator.class);
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final PaymentGatewayService service = new PaymentGatewayService(
      repository, bankClient, validator, new IdempotencyStore(), new RequestFingerprint(),
      new PaymentMetrics(meterRegistry));

  private final Logger serviceLogger = (Logger) LoggerFactory.getLogger(PaymentGatewayService.class);
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

  @BeforeEach
  void setUp() {
    when(validator.validate(any())).thenReturn(List.of());
    logs.start();
    serviceLogger.addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    serviceLogger.detachAppender(logs);
  }

  @Test
  void storesAndReturnsAuthorizedPayment() {
    when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

    Payment payment = service.processPayment(REQUEST, null).payment();

    assertThat(payment.id()).isNotNull();
    assertThat(payment.status()).isEqualTo(PaymentStatus.AUTHORIZED);
    assertThat(payment.cardNumberLastFour()).isEqualTo("8877");
    assertThat(payment.expiryMonth()).isEqualTo(4);
    assertThat(payment.expiryYear()).isEqualTo(2028);
    assertThat(payment.currency()).isEqualTo("GBP");
    assertThat(payment.amount()).isEqualTo(100);
    assertThat(payment.authorizationCode()).isEqualTo("auth-code");
    assertThat(repository.get(payment.id())).contains(payment);
  }

  @Test
  void storesAndReturnsDeclinedPayment() {
    when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(false, null));

    Payment payment = service.processPayment(REQUEST, null).payment();

    assertThat(payment.status()).isEqualTo(PaymentStatus.DECLINED);
    assertThat(repository.get(payment.id())).contains(payment);
  }

  @Test
  void generatesUniqueIdPerPayment() {
    when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

    assertThat(service.processPayment(REQUEST, null).payment().id())
        .isNotEqualTo(service.processPayment(REQUEST, null).payment().id());
  }

  @Test
  void rejectsInvalidRequestWithoutCallingBank() {
    when(validator.validate(REQUEST)).thenReturn(List.of("cvv is required", "card has expired"));

    PaymentRejectedException exception =
        catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentRejectedException.class);

    assertThat(exception.getErrors()).containsExactly("cvv is required", "card has expired");
    verify(bankClient, never()).authorize(any());
  }

  @Test
  void storesFailedPaymentWhenBankUnavailable() {
    when(bankClient.authorize(REQUEST))
        .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));

    PaymentFailedException exception =
        catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentFailedException.class);

    Payment failed = exception.getPayment();
    assertThat(failed.status()).isEqualTo(PaymentStatus.FAILED);
    assertThat(failed.cardNumberLastFour()).isEqualTo("8877");
    assertThat(failed.authorizationCode()).isNull();
    assertThat(repository.get(failed.id())).contains(failed);
    assertThat(exception).hasCauseInstanceOf(BankUnavailableException.class);
  }

  @Test
  void returnsStoredPaymentById() {
    when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));
    Payment payment = service.processPayment(REQUEST, null).payment();

    assertThat(service.getPaymentById(payment.id())).isEqualTo(payment);
  }

  @Test
  void throwsNotFoundForUnknownId() {
    UUID id = UUID.randomUUID();

    assertThatThrownBy(() -> service.getPaymentById(id))
        .isInstanceOf(PaymentNotFoundException.class)
        .hasMessageContaining(id.toString());
  }

  @Test
  void logsProcessedPaymentWithoutCardData() {
    when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

    Payment payment = service.processPayment(REQUEST, null).payment();

    assertThat(loggedText()).contains(payment.id().toString()).contains("Authorized");
    assertNoCardDataLogged();
  }

  @Test
  void logsRejectedAndFailedPaymentsWithoutCardData() {
    when(validator.validate(REQUEST)).thenReturn(List.of("cvv must be 3 or 4 digits"));
    catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentRejectedException.class);

    when(validator.validate(REQUEST)).thenReturn(List.of());
    when(bankClient.authorize(REQUEST))
        .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));
    catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentFailedException.class);

    assertThat(loggedText()).contains("rejected").contains("503");
    assertNoCardDataLogged();
  }

  @Nested
  class Metrics {

    @Test
    void countsAuthorizedAndTimesBankCall() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      service.processPayment(REQUEST, null);

      assertThat(processedCount("authorized")).isEqualTo(1);
      assertThat(bankCallCount("authorized")).isEqualTo(1);
    }

    @Test
    void countsDeclined() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(false, null));

      service.processPayment(REQUEST, null);

      assertThat(processedCount("declined")).isEqualTo(1);
      assertThat(bankCallCount("declined")).isEqualTo(1);
    }

    @Test
    void doesNotCountRejectedRequestsOrTimeBank() {
      when(validator.validate(REQUEST)).thenReturn(List.of("cvv must be 3 or 4 digits"));

      catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentRejectedException.class);

      assertThat(meterRegistry.find("payments.processed").counter()).isNull();
      assertThat(meterRegistry.find("bank.request.duration").timer()).isNull();
    }

    @Test
    void countsFailedAndTimesUnavailableBank() {
      when(bankClient.authorize(REQUEST))
          .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));

      catchThrowableOfType(() -> service.processPayment(REQUEST, null), PaymentFailedException.class);

      assertThat(processedCount("failed")).isEqualTo(1);
      assertThat(bankCallCount("unavailable")).isEqualTo(1);
    }

    @Test
    void doesNotCountIdempotentReplay() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      service.processPayment(REQUEST, "order-1");
      service.processPayment(REQUEST, "order-1");

      assertThat(processedCount("authorized")).isEqualTo(1);
    }

    private double processedCount(String status) {
      var counter = meterRegistry.find("payments.processed").tag("status", status).counter();
      return counter == null ? 0 : counter.count();
    }

    private long bankCallCount(String outcome) {
      var timer = meterRegistry.find("bank.request.duration").tag("outcome", outcome).timer();
      return timer == null ? 0 : timer.count();
    }
  }

  @Nested
  class Idempotency {

    private static final String KEY = "order-1234";

    @Test
    void processesNormallyWithoutKey() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      PaymentResult first = service.processPayment(REQUEST, null);
      PaymentResult second = service.processPayment(REQUEST, null);

      assertThat(first.replayed()).isFalse();
      assertThat(second.payment().id()).isNotEqualTo(first.payment().id());
      verify(bankClient, times(2)).authorize(REQUEST);
    }

    @Test
    void replaysCompletedPaymentWithoutCallingBankAgain() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      PaymentResult first = service.processPayment(REQUEST, KEY);
      PaymentResult replay = service.processPayment(REQUEST, KEY);

      assertThat(first.replayed()).isFalse();
      assertThat(replay.replayed()).isTrue();
      assertThat(replay.payment()).isEqualTo(first.payment());
      verify(bankClient, times(1)).authorize(REQUEST);
    }

    @Test
    void replaysFailedPaymentInsteadOfRetryingBank() {
      when(bankClient.authorize(REQUEST))
          .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));

      PaymentFailedException first = catchThrowableOfType(
          () -> service.processPayment(REQUEST, KEY), PaymentFailedException.class);
      PaymentFailedException replay = catchThrowableOfType(
          () -> service.processPayment(REQUEST, KEY), PaymentFailedException.class);

      assertThat(first.isReplayed()).isFalse();
      assertThat(replay.isReplayed()).isTrue();
      assertThat(replay.getPayment().id()).isEqualTo(first.getPayment().id());
      verify(bankClient, times(1)).authorize(REQUEST);
    }

    @Test
    void rejectsSameKeyWithDifferentRequest() {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));
      service.processPayment(REQUEST, KEY);
      PaymentRequest differentAmount =
          new PaymentRequest("2222405343248877", 4, 2028, "GBP", 999, "987");

      assertThatThrownBy(() -> service.processPayment(differentAmount, KEY))
          .isInstanceOf(IdempotencyKeyMismatchException.class);
      verify(bankClient, times(1)).authorize(any());
    }

    @Test
    void rejectedRequestDoesNotConsumeKey() {
      when(validator.validate(REQUEST)).thenReturn(List.of("cvv is required"));
      catchThrowableOfType(() -> service.processPayment(REQUEST, KEY),
          PaymentRejectedException.class);

      when(validator.validate(REQUEST)).thenReturn(List.of());
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      assertThat(service.processPayment(REQUEST, KEY).replayed()).isFalse();
    }

    @Test
    void unexpectedErrorDoesNotConsumeKey() {
      when(bankClient.authorize(REQUEST))
          .thenThrow(new IllegalStateException("bank rejected request"))
          .thenReturn(new BankPaymentResult(true, "auth-code"));
      catchThrowableOfType(() -> service.processPayment(REQUEST, KEY),
          IllegalStateException.class);

      assertThat(service.processPayment(REQUEST, KEY).payment().status())
          .isEqualTo(PaymentStatus.AUTHORIZED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"order#123", "inv/2026/01", "has space"})
    void acceptsKeysInAnyFormat(String key) {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      PaymentResult first = service.processPayment(REQUEST, key);
      PaymentResult replay = service.processPayment(REQUEST, key);

      assertThat(replay.replayed()).isTrue();
      assertThat(replay.payment().id()).isEqualTo(first.payment().id());
    }

    @Test
    void acceptsLongKeys() {
      when(bankClient.authorize(REQUEST)).thenReturn(new BankPaymentResult(true, "auth-code"));

      assertThat(service.processPayment(REQUEST, "k".repeat(200)).replayed()).isFalse();
    }
  }

  private String loggedText() {
    return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
        .reduce("", (a, b) -> a + "\n" + b);
  }

  private void assertNoCardDataLogged() {
    // whole-token match: a random payment id can contain the CVV digits as a substring
    assertThat(loggedText())
        .doesNotContain(REQUEST.cardNumber())
        .doesNotContainPattern("\\b" + REQUEST.cvv() + "\\b");
  }
}

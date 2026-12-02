package com.checkout.payment.gateway.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.checkout.payment.gateway.configuration.PaymentProperties;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.model.PostPaymentRequest;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class BankSimulatorClientTest {

  private static final String BANK_URL = "http://bank.test:8080/payments";

  private MockRestServiceServer bank;
  private BankSimulatorClient client;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    bank = MockRestServiceServer.bindTo(restTemplate).build();
    PaymentProperties properties = new PaymentProperties(
        Set.of("GBP"),
        new PaymentProperties.Bank(URI.create("http://bank.test:8080"),
            Duration.ofSeconds(2), Duration.ofSeconds(5)));
    client = new BankSimulatorClient(restTemplate, properties);
  }

  private static PostPaymentRequest request(int expiryMonth) {
    return new PostPaymentRequest("2222405343248877", expiryMonth, 2028, "GBP", 100, "123");
  }

  @Test
  void sendsRequestInBankFormat() {
    bank.expect(requestTo(BANK_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {
              "card_number": "2222405343248877",
              "expiry_date": "04/2028",
              "currency": "GBP",
              "amount": 100,
              "cvv": "123"
            }
            """, true))
        .andRespond(withSuccess("{\"authorized\": false}", MediaType.APPLICATION_JSON));

    client.authorize(request(4));

    bank.verify();
  }

  @Test
  void formatsTwoDigitMonthWithoutPadding() {
    bank.expect(requestTo(BANK_URL))
        .andExpect(content().json("{\"expiry_date\": \"12/2028\"}"))
        .andRespond(withSuccess("{\"authorized\": false}", MediaType.APPLICATION_JSON));

    client.authorize(request(12));

    bank.verify();
  }

  @Test
  void mapsAuthorizedResponse() {
    bank.expect(requestTo(BANK_URL))
        .andRespond(withSuccess(
            "{\"authorized\": true, \"authorization_code\": \"0bb07405-6d44-4b50-a14f-7ae0beff13ad\"}",
            MediaType.APPLICATION_JSON));

    BankPaymentResult result = client.authorize(request(4));

    assertThat(result.authorized()).isTrue();
    assertThat(result.authorizationCode()).isEqualTo("0bb07405-6d44-4b50-a14f-7ae0beff13ad");
  }

  @Test
  void mapsDeclinedResponse() {
    bank.expect(requestTo(BANK_URL))
        .andRespond(withSuccess(
            "{\"authorized\": false, \"authorization_code\": \"\"}", MediaType.APPLICATION_JSON));

    BankPaymentResult result = client.authorize(request(4));

    assertThat(result.authorized()).isFalse();
  }

  @Test
  void throwsBankUnavailableOnServiceUnavailable() {
    bank.expect(requestTo(BANK_URL)).andRespond(withServiceUnavailable());

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(BankUnavailableException.class)
        .hasMessageContaining("503");
  }

  @Test
  void throwsBankUnavailableOnOtherServerErrors() {
    bank.expect(requestTo(BANK_URL)).andRespond(withServerError());

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(BankUnavailableException.class)
        .hasMessageContaining("500");
  }

  @Test
  void throwsBankUnavailableOnTimeout() {
    bank.expect(requestTo(BANK_URL))
        .andRespond(withException(new SocketTimeoutException("Read timed out")));

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(BankUnavailableException.class);
  }

  @Test
  void throwsBankUnavailableWhenBankUnreachable() {
    bank.expect(requestTo(BANK_URL))
        .andRespond(withException(new ConnectException("Connection refused")));

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(BankUnavailableException.class);
  }

  @Test
  void treatsBankBadRequestAsGatewayBugNotDecline() {
    bank.expect(requestTo(BANK_URL)).andRespond(withBadRequest());

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(IllegalStateException.class)
        .isNotInstanceOf(BankUnavailableException.class);
  }

  @Test
  void treatsEmptyResponseBodyAsGatewayBug() {
    bank.expect(requestTo(BANK_URL)).andRespond(withSuccess());

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Acquiring bank returned an empty response");
  }

  @Test
  void treatsUnreadableResponseBodyAsGatewayBug() {
    bank.expect(requestTo(BANK_URL))
        .andRespond(withSuccess("<html>oops</html>", MediaType.APPLICATION_JSON));

    assertThatThrownBy(() -> client.authorize(request(4)))
        .isInstanceOf(IllegalStateException.class)
        .isNotInstanceOf(BankUnavailableException.class)
        .hasMessage("Acquiring bank returned an unreadable response");
  }

  @Test
  void neverIncludesCardDataInExceptionMessages() {
    bank.expect(requestTo(BANK_URL)).andRespond(withServiceUnavailable());

    assertThatThrownBy(() -> client.authorize(request(4)))
        .message()
        .doesNotContain("2222405343248877")
        .doesNotContain("123\"");
  }

  @Test
  void bankRequestToStringMasksCardData() {
    BankPaymentRequest bankRequest = BankPaymentRequest.from(request(4));

    assertThat(bankRequest.toString())
        .doesNotContain("2222405343248877")
        .doesNotContain("cvv=123")
        .contains("8877");
  }
}

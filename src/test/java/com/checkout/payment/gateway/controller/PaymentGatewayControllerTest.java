package com.checkout.payment.gateway.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.client.AcquiringBankClient;
import com.checkout.payment.gateway.client.BankPaymentResult;
import com.checkout.payment.gateway.enums.PaymentStatus;
import com.checkout.payment.gateway.exception.BankUnavailableException;
import com.checkout.payment.gateway.model.Payment;
import com.checkout.payment.gateway.repository.PaymentsRepository;
import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentGatewayControllerTest {

  private static final String VALID_REQUEST = """
      {
        "card_number": "2222405343248877",
        "expiry_month": 4,
        "expiry_year": 2030,
        "currency": "GBP",
        "amount": 100,
        "cvv": "123"
      }
      """;

  @Autowired
  private MockMvc mvc;
  @Autowired
  private PaymentsRepository paymentsRepository;
  @Autowired
  private MeterRegistry meterRegistry;
  @MockBean
  private AcquiringBankClient bankClient;

  private ResultActions postPayment(String body) throws Exception {
    return mvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @Nested
  class ProcessPayment {

    @Test
    void returnsAuthorizedPayment() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));

      postPayment(VALID_REQUEST)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.id").isNotEmpty())
          .andExpect(jsonPath("$.status").value("Authorized"))
          .andExpect(jsonPath("$.card_number_last_four").value("8877"))
          .andExpect(jsonPath("$.expiry_month").value(4))
          .andExpect(jsonPath("$.expiry_year").value(2030))
          .andExpect(jsonPath("$.currency").value("GBP"))
          .andExpect(jsonPath("$.amount").value(100))
          .andExpect(jsonPath("$.authorization_code").doesNotExist())
          .andExpect(content().string(not(containsString("2222405343248877"))));
    }

    @Test
    void returnsDeclinedPayment() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(false, null));

      postPayment(VALID_REQUEST)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("Declined"));
    }

    @Test
    void processedPaymentCanBeRetrieved() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));

      String body = postPayment(VALID_REQUEST).andReturn().getResponse().getContentAsString();
      String id = JsonPath.read(body, "$.id");

      mvc.perform(get("/payments/" + id))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.id").value(id))
          .andExpect(jsonPath("$.status").value("Authorized"));
    }

    @Test
    void rejectsInvalidRequestWithAllErrorsAndDoesNotCallBank() throws Exception {
      postPayment("""
          {
            "card_number": "2222",
            "expiry_month": 13,
            "expiry_year": 2030,
            "currency": "JPY",
            "amount": 100,
            "cvv": "123"
          }
          """)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value("Rejected"))
          .andExpect(jsonPath("$.errors.length()").value(3))
          .andExpect(jsonPath("$.errors").value(hasItem("currency JPY is not supported")))
          .andExpect(jsonPath("$.id").doesNotExist());

      verify(bankClient, never()).authorize(any());
    }

    @Test
    void returnsBadGatewayWithFailedPaymentWhenBankUnavailable() throws Exception {
      when(bankClient.authorize(any()))
          .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));

      String body = postPayment(VALID_REQUEST)
          .andExpect(status().isBadGateway())
          .andExpect(jsonPath("$.id").isNotEmpty())
          .andExpect(jsonPath("$.status").value("Failed"))
          .andExpect(jsonPath("$.message").value("Acquiring bank unavailable"))
          .andReturn().getResponse().getContentAsString();
      String id = JsonPath.read(body, "$.id");

      mvc.perform(get("/payments/" + id))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("Failed"));
    }

    @Test
    void returnsInternalServerErrorWithoutDetailsOnUnexpectedError() throws Exception {
      when(bankClient.authorize(any()))
          .thenThrow(new IllegalStateException("Acquiring bank rejected the request with 400"));

      postPayment(VALID_REQUEST)
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.message").value("Internal server error"))
          .andExpect(content().string(not(containsString("400"))));
    }

    @Test
    void keepsFrameworkErrorStatusesForUnsupportedMethods() throws Exception {
      mvc.perform(put("/payments").contentType(MediaType.APPLICATION_JSON).content(VALID_REQUEST))
          .andExpect(status().isMethodNotAllowed())
          .andExpect(header().exists("Allow"));
    }
  }

  @Nested
  class MissingFields {

    @Test
    void reportsEveryMissingFieldTogetherWithoutCallingBank() throws Exception {
      postPayment("{}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value("Rejected"))
          .andExpect(jsonPath("$.errors").value(contains(
              "amount is required",
              "card_number is required",
              "currency is required",
              "cvv is required",
              "expiry_month is required",
              "expiry_year is required")))
          .andExpect(jsonPath("$.id").doesNotExist());

      verify(bankClient, never()).authorize(any());
    }

    @Test
    void treatsExplicitNullAndBlankValuesAsMissing() throws Exception {
      postPayment("""
          {
            "card_number": null,
            "expiry_month": 4,
            "expiry_year": 2030,
            "currency": " ",
            "amount": 100,
            "cvv": ""
          }
          """)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors").value(contains(
              "card_number is required", "currency is required", "cvv is required")));
    }

    @Test
    void reportsMissingFieldsAndSemanticErrorsTogether() throws Exception {
      postPayment("""
          {
            "card_number": "2222405343248877",
            "expiry_month": 4,
            "expiry_year": 2030,
            "currency": "JPY",
            "amount": 100
          }
          """)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors").value(contains(
              "currency JPY is not supported", "cvv is required")));
    }

    @Test
    void publishesRequiredFieldsInApiDocs() throws Exception {
      mvc.perform(get("/v3/api-docs"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.components.schemas.PaymentRequest.required").value(
              containsInAnyOrder("card_number", "expiry_month", "expiry_year", "currency",
                  "amount", "cvv")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{ not json"})
    void doesNotCountRejectedRequestsAsProcessedPayments(String body) throws Exception {
      double processedBefore = processedCount();
      long badRequestsBefore = badRequestCount();

      postPayment(body).andExpect(status().isBadRequest());

      assertThat(processedCount()).isEqualTo(processedBefore);
      assertThat(meterRegistry.find("payments.processed").tag("status", "rejected").counter())
          .isNull();
      assertThat(badRequestCount()).isEqualTo(badRequestsBefore + 1);
    }

    private double processedCount() {
      return meterRegistry.find("payments.processed").counters().stream()
          .mapToDouble(Counter::count).sum();
    }

    private long badRequestCount() {
      Timer timer = meterRegistry.find("http.server.requests")
          .tag("uri", "/payments").tag("status", "400").timer();
      return timer == null ? 0 : timer.count();
    }
  }

  @Nested
  class MalformedRequests {

    @ParameterizedTest
    @ValueSource(strings = {
        "\"expiry_month\": \"4\"",
        "\"amount\": \"100\"",
        "\"amount\": 10.99",
        "\"amount\": 10.0",
        "\"amount\": 3000000000",
        "\"card_number\": 2222405343248877",
        "\"cvv\": 123"
    })
    void rejectsWrongJsonTypesWithoutCallingBank(String field) throws Exception {
      String fieldName = field.substring(1, field.indexOf('"', 1));

      postPayment(VALID_REQUEST.replaceFirst("\"" + fieldName + "\": [^,\\n]+", field))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value("Rejected"))
          .andExpect(jsonPath("$.errors[0]").value(fieldName + " has an invalid value"));

      verify(bankClient, never()).authorize(any());
    }

    @Test
    void doesNotEchoRejectedCardNumber() throws Exception {
      postPayment(VALID_REQUEST.replace("\"2222405343248877\"", "2222405343248877"))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(not(containsString("2222405343248877"))));
    }

    @Test
    void rejectsUnparseableJson() throws Exception {
      postPayment("{ not json")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value("Rejected"))
          .andExpect(jsonPath("$.errors[0]").value("request body is not valid JSON"));
    }

    @Test
    void rejectsMissingBody() throws Exception {
      postPayment("")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.status").value("Rejected"));
    }
  }

  @Nested
  class Idempotency {

    private ResultActions postPayment(String body, String key) throws Exception {
      return mvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON)
          .header("Idempotency-Key", key).content(body));
    }

    @Test
    void replaysSameResponseForRepeatedKey() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));
      String key = UUID.randomUUID().toString();

      String first = postPayment(VALID_REQUEST, key)
          .andExpect(status().isOk())
          .andExpect(header().doesNotExist("Idempotent-Replayed"))
          .andReturn().getResponse().getContentAsString();

      postPayment(VALID_REQUEST, key)
          .andExpect(status().isOk())
          .andExpect(header().string("Idempotent-Replayed", "true"))
          .andExpect(content().json(first, true));

      verify(bankClient, times(1)).authorize(any());
    }

    @Test
    void replaysFailedPaymentAsBadGatewayWithSameId() throws Exception {
      when(bankClient.authorize(any()))
          .thenThrow(new BankUnavailableException("Acquiring bank returned 503", null));
      String key = UUID.randomUUID().toString();

      String first = postPayment(VALID_REQUEST, key)
          .andExpect(status().isBadGateway())
          .andReturn().getResponse().getContentAsString();

      postPayment(VALID_REQUEST, key)
          .andExpect(status().isBadGateway())
          .andExpect(header().string("Idempotent-Replayed", "true"))
          .andExpect(jsonPath("$.id").value((String) JsonPath.read(first, "$.id")));

      verify(bankClient, times(1)).authorize(any());
    }

    @Test
    void returnsUnprocessableEntityForKeyReusedWithDifferentRequest() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));
      String key = UUID.randomUUID().toString();
      postPayment(VALID_REQUEST, key).andExpect(status().isOk());

      postPayment(VALID_REQUEST.replace("\"amount\": 100", "\"amount\": 999"), key)
          .andExpect(status().isUnprocessableEntity())
          .andExpect(jsonPath("$.message")
              .value("Idempotency-Key was used with a different request"));
    }

    @Test
    void rejectedRequestDoesNotConsumeKey() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));
      String key = UUID.randomUUID().toString();

      postPayment(VALID_REQUEST.replace("\"GBP\"", "\"JPY\""), key)
          .andExpect(status().isBadRequest());

      postPayment(VALID_REQUEST, key)
          .andExpect(status().isOk())
          .andExpect(header().doesNotExist("Idempotent-Replayed"));
    }

    @Test
    void acceptsKeysInAnyFormat() throws Exception {
      when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));

      postPayment(VALID_REQUEST, "order#" + UUID.randomUUID())
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("Authorized"));
    }
  }

  @Nested
  class GetPayment {

    @Test
    void returnsStoredPayment() throws Exception {
      Payment payment = new Payment(UUID.randomUUID(), PaymentStatus.DECLINED, "0321", 12, 2030,
          "USD", 10, null);
      paymentsRepository.add(payment);

      mvc.perform(get("/payments/" + payment.id()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.id").value(payment.id().toString()))
          .andExpect(jsonPath("$.status").value("Declined"))
          .andExpect(jsonPath("$.card_number_last_four").value("0321"))
          .andExpect(jsonPath("$.expiry_month").value(12))
          .andExpect(jsonPath("$.expiry_year").value(2030))
          .andExpect(jsonPath("$.currency").value("USD"))
          .andExpect(jsonPath("$.amount").value(10))
          .andExpect(jsonPath("$.authorization_code").doesNotExist());
    }

    @Test
    void returnsNotFoundForUnknownId() throws Exception {
      mvc.perform(get("/payments/" + UUID.randomUUID()))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.message").value("Payment not found"));
    }

    @Test
    void echoesRequestIdHeader() throws Exception {
      mvc.perform(get("/payments/" + UUID.randomUUID()).header("X-Request-Id", "merchant-req-1"))
          .andExpect(header().string("X-Request-Id", "merchant-req-1"));
    }

    @Test
    void returnsNotFoundForMalformedId() throws Exception {
      mvc.perform(get("/payments/not-a-uuid"))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.message").value("Payment not found"));
    }
  }
}

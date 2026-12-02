package com.checkout.payment.gateway.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/**
 * Runs the gateway against the real bank simulator (the Mountebank image and imposter
 * configuration from docker-compose.yml) to verify the two agree on the wire format.
 */
@Tag("e2e")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BankSimulatorE2ETest {

  private static final int BANK_PORT = 8080;
  private static final int ADMIN_PORT = 2525;

  @Container
  static final GenericContainer<?> BANK_SIMULATOR =
      new GenericContainer<>("bbyars/mountebank:2.8.1")
          .withCopyFileToContainer(
              MountableFile.forHostPath("imposters/bank_simulator.ejs"),
              "/imposters/bank_simulator.ejs")
          .withCommand("--configfile", "/imposters/bank_simulator.ejs", "--allowInjection")
          .withExposedPorts(BANK_PORT, ADMIN_PORT)
          .waitingFor(Wait.forHttp("/imposters/" + BANK_PORT).forPort(ADMIN_PORT)
              .forStatusCode(200).withStartupTimeout(Duration.ofMinutes(2)));

  @DynamicPropertySource
  static void bankUrl(DynamicPropertyRegistry registry) {
    registry.add("payment.bank.url", () -> "http://" + BANK_SIMULATOR.getHost() + ":"
        + BANK_SIMULATOR.getMappedPort(BANK_PORT));
  }

  @Autowired
  private TestRestTemplate http;

  @Test
  void authorizesCardEndingInOddDigitAndRetrievesIt() {
    ResponseEntity<JsonNode> created = postPayment("2222405343248877", null);

    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(created.getBody().get("status").asText()).isEqualTo("Authorized");
    assertThat(created.getBody().get("card_number_last_four").asText()).isEqualTo("8877");

    ResponseEntity<JsonNode> fetched = getPayment(created.getBody().get("id").asText());

    assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(fetched.getBody()).isEqualTo(created.getBody());
  }

  @Test
  void declinesCardEndingInEvenDigit() {
    ResponseEntity<JsonNode> response = postPayment("2222405343248878", null);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody().get("status").asText()).isEqualTo("Declined");
  }

  @Test
  void storesFailedPaymentWhenBankIsUnavailable() {
    ResponseEntity<JsonNode> response = postPayment("2222405343248870", null);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    assertThat(response.getBody().get("status").asText()).isEqualTo("Failed");

    ResponseEntity<JsonNode> fetched = getPayment(response.getBody().get("id").asText());

    assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(fetched.getBody().get("status").asText()).isEqualTo("Failed");
  }

  @Test
  void rejectsInvalidRequestBeforeReachingBank() {
    ResponseEntity<JsonNode> response = post("""
        {"card_number": "123", "expiry_month": 4, "expiry_year": 2030,
         "currency": "GBP", "amount": 100, "cvv": "123"}
        """, null);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody().get("status").asText()).isEqualTo("Rejected");
  }

  @Test
  void replaysPaymentForRepeatedIdempotencyKey() {
    ResponseEntity<JsonNode> first = postPayment("2222405343248877", "e2e-order-1");
    ResponseEntity<JsonNode> replay = postPayment("2222405343248877", "e2e-order-1");

    assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(replay.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
    assertThat(replay.getBody()).isEqualTo(first.getBody());
  }

  private ResponseEntity<JsonNode> postPayment(String cardNumber, String idempotencyKey) {
    return post("""
        {"card_number": "%s", "expiry_month": 4, "expiry_year": 2030,
         "currency": "GBP", "amount": 100, "cvv": "123"}
        """.formatted(cardNumber), idempotencyKey);
  }

  private ResponseEntity<JsonNode> post(String body, String idempotencyKey) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    if (idempotencyKey != null) {
      headers.set("Idempotency-Key", idempotencyKey);
    }
    return http.postForEntity("/payments", new HttpEntity<>(body, headers), JsonNode.class);
  }

  private ResponseEntity<JsonNode> getPayment(String id) {
    return http.getForEntity("/payments/" + id, JsonNode.class);
  }
}

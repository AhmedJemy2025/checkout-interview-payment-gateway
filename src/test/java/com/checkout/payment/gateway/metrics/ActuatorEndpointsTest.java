package com.checkout.payment.gateway.metrics;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.checkout.payment.gateway.client.AcquiringBankClient;
import com.checkout.payment.gateway.client.BankPaymentResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ActuatorEndpointsTest {

  @Autowired
  private MockMvc mvc;
  @MockBean
  private AcquiringBankClient bankClient;

  @Test
  void exposesHealthWithoutDetails() throws Exception {
    mvc.perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"))
        .andExpect(jsonPath("$.components").doesNotExist());
  }

  @Test
  void exposesPaymentMetrics() throws Exception {
    when(bankClient.authorize(any())).thenReturn(new BankPaymentResult(true, "auth-code"));
    mvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content("""
        {"card_number": "2222405343248877", "expiry_month": 4, "expiry_year": 2030,
         "currency": "GBP", "amount": 100, "cvv": "123"}
        """)).andExpect(status().isOk());

    mvc.perform(get("/actuator/metrics/payments.processed").param("tag", "status:authorized"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.measurements[0].value").isNumber());
    mvc.perform(get("/actuator/metrics/bank.request.duration"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.availableTags[*].tag").value(hasItem("outcome")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/configprops",
      "/actuator/heapdump", "/actuator/loggers", "/actuator/mappings"})
  void doesNotExposeSensitiveEndpoints(String path) throws Exception {
    mvc.perform(get(path)).andExpect(status().isNotFound());
  }
}

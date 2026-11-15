package com.elciocestari.checkoutbff;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Both microservices point to a closed port: they are down for the whole test. The BFF health,
 * liveness and readiness must stay UP, because the BFF itself is healthy and keeps serving the
 * checkout of carts already created.
 */
@SpringBootTest(properties = {
        "clients.ms-produtos.base-url=http://localhost:1",
        "clients.ms-meios-pagamento.base-url=http://localhost:1",
        "clients.ms-payment.base-url=http://localhost:1"
})
@AutoConfigureMockMvc
class HealthEndpointTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthIsUpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void livenessAndReadinessStayUpWhenMicroservicesAreDown() throws Exception {
        mockMvc.perform(post("/operations/pre-checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"products":[{"slug":"premium"}]}
                                """))
                .andExpect(status().isServiceUnavailable());

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void otherActuatorEndpointsAreNotExposed() throws Exception {
        for (String endpoint : new String[]{"/actuator/env", "/actuator/info", "/actuator/beans", "/actuator/configprops"}) {
            mockMvc.perform(get(endpoint))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        }
    }
}

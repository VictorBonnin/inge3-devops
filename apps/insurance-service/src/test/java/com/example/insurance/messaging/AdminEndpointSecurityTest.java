package com.example.insurance.messaging;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.example.insurance.observability.AdminTokenInterceptor;

/** Path variants that Spring MVC routes to the dead-letter API must all be checked. */
@WebMvcTest(controllers = DeadLetterController.class, properties = "app.admin.token=secret-for-test")
class AdminEndpointSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeadLetterAdmin deadLetters;

    @ParameterizedTest
    @ValueSource(strings = {"/admin/dead-letters/insurance", "/admin;x=1/dead-letters/insurance",
        "/%61dmin/dead-letters/insurance", "/admin/dead-letters;v=2/insurance"})
    void everyRouteToTheOperatorApiRequiresTheToken(String path) throws Exception {
        mockMvc.perform(get(URI.create(path))).andExpect(status().isUnauthorized());
    }

    @Test
    void replayIsRejectedWithoutTheToken() throws Exception {
        mockMvc.perform(post(URI.create("/admin;x=1/dead-letters/insurance/replay")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validTokenReachesTheOperatorApi() throws Exception {
        when(deadLetters.peek("insurance", 20)).thenReturn(List.of());
        when(deadLetters.transport()).thenReturn("rabbitmq");

        mockMvc.perform(get("/admin/dead-letters/insurance").header(AdminTokenInterceptor.HEADER, "secret-for-test"))
                .andExpect(status().isOk());
    }
}

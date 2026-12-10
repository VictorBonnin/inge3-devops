package com.example.rental.observability;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.example.rental.events.EventPublisher;
import com.example.rental.events.OutboxAdminController;
import com.example.rental.events.OutboxMetrics;
import com.example.rental.events.OutboxStore;
import com.example.rental.events.RentalEventFactory;

/** Path variants that Spring MVC routes to /admin/outbox must all be checked. */
@WebMvcTest(controllers = OutboxAdminController.class, properties = "app.admin.token=secret-for-test")
class AdminEndpointSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OutboxMetrics metrics;

    @MockitoBean
    private OutboxStore store;

    @MockitoBean
    private EventPublisher publisher;

    @MockitoBean
    private RentalEventFactory eventFactory;

    @ParameterizedTest
    @ValueSource(strings = {"/admin/outbox", "/admin;x=1/outbox", "/%61dmin/outbox", "/admin/outbox;jsessionid=1"})
    void everyRouteToTheOperatorApiRequiresTheToken(String path) throws Exception {
        mockMvc.perform(get(URI.create(path))).andExpect(status().isUnauthorized());
    }

    @Test
    void validTokenReachesTheOperatorApi() throws Exception {
        when(publisher.transport()).thenReturn("rabbitmq");
        when(eventFactory.versions()).thenReturn(List.of(1, 2));
        when(metrics.snapshot()).thenReturn(Map.of("PENDING", 0L));

        mockMvc.perform(get("/admin/outbox").header(AdminTokenInterceptor.HEADER, "secret-for-test"))
                .andExpect(status().isOk());
    }
}

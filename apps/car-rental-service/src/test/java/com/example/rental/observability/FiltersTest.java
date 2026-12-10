package com.example.rental.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class FiltersTest {

    @Test
    void correlationIdIsGeneratedWhenTheHeaderIsMissingOrUnsafe() {
        assertNotEquals("bad id;drop", CorrelationId.sanitizeOrGenerate("bad id;drop"));
        assertEquals(36, CorrelationId.sanitizeOrGenerate(null).length());
        assertEquals("abc-123", CorrelationId.sanitizeOrGenerate("abc-123"));
    }

    @Test
    void correlationIdIsEchoedAndRemovedFromTheLoggingContextAfterTheRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/cars");
        request.addHeader(CorrelationId.HEADER, "corr-7");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new CorrelationIdFilter().doFilter(request, response, new MockFilterChain());

        assertEquals("corr-7", response.getHeader(CorrelationId.HEADER));
        assertNull(CorrelationId.current());
    }

    @Test
    void adminInterceptorRequiresTheConfiguredToken() throws Exception {
        AdminTokenInterceptor interceptor = new AdminTokenInterceptor("secret-for-test");

        MockHttpServletResponse missing = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/outbox"), missing, null));
        assertEquals(401, missing.getStatus());

        MockHttpServletRequest wrong = new MockHttpServletRequest("GET", "/admin/outbox");
        wrong.addHeader(AdminTokenInterceptor.HEADER, "secret-for-tesT");
        assertFalse(interceptor.preHandle(wrong, new MockHttpServletResponse(), null));

        MockHttpServletRequest authorized = new MockHttpServletRequest("GET", "/admin/outbox");
        authorized.addHeader(AdminTokenInterceptor.HEADER, "secret-for-test");
        assertTrue(interceptor.preHandle(authorized, new MockHttpServletResponse(), null));
    }

    @Test
    void adminInterceptorDisablesTheOperatorApiWithoutAToken() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(new AdminTokenInterceptor("").preHandle(
                new MockHttpServletRequest("GET", "/admin/outbox"), response, null));
        assertEquals(403, response.getStatus());
    }
}

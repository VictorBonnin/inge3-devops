package com.example.insurance.observability;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Operator endpoints change delivery state, so they require a shared token.
 * The check runs as a HandlerInterceptor registered on /admin/** (see
 * AdminTokenConfiguration): Spring matches it against the same decoded,
 * normalized path that selects the controller, so variants such as
 * /admin;x=1/... or /%61dmin/... cannot reach an operator endpoint unchecked.
 */
public class AdminTokenInterceptor implements HandlerInterceptor {

    public static final String HEADER = "X-Admin-Token";

    private final byte[] expectedToken;

    public AdminTokenInterceptor(String token) {
        this.expectedToken = token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (expectedToken.length == 0) {
            reject(response, HttpStatus.FORBIDDEN, "Operator API disabled: ADMIN_TOKEN is not configured");
            return false;
        }
        String supplied = request.getHeader(HEADER);
        if (supplied == null
                || !MessageDigest.isEqual(expectedToken, supplied.getBytes(StandardCharsets.UTF_8))) {
            reject(response, HttpStatus.UNAUTHORIZED, "Missing or invalid " + HEADER);
            return false;
        }
        return true;
    }

    private static void reject(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}

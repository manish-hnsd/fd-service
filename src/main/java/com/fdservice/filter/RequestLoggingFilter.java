package com.fdservice.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    public static final String ATTR_TRANSACTION_REF = "fd.transactionRef";
    public static final String ATTR_OUTCOME = "fd.outcome";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            Object refAttr = request.getAttribute(ATTR_TRANSACTION_REF);
            Object outcomeAttr = request.getAttribute(ATTR_OUTCOME);

            String transactionRef = refAttr != null ? refAttr.toString() : "UNKNOWN";
            String outcome = outcomeAttr != null ? outcomeAttr.toString() : "HTTP_" + response.getStatus();

            log.info("transactionRef={} outcome={} durationMs={}", transactionRef, outcome, durationMs);
        }
    }
}

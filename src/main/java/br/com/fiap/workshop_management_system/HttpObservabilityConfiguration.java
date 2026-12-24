package br.com.fiap.workshop_management_system;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.observability.enabled", havingValue = "true")
class HttpObservabilityConfiguration {

    private static final Logger TELEMETRY = LoggerFactory.getLogger("workshop.telemetry.http");
    private static final Pattern GATEWAY_REQUEST_ID = Pattern.compile("[A-Za-z0-9_+/=-]{8,64}");

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> httpTelemetryFilter(
            @Value("${app.observability.gateway-correlation-enabled:false}") boolean gatewayCorrelationEnabled) {
        OpenTelemetryAppender.install(GlobalOpenTelemetry.getOrNoop());
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(
                new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(
                            HttpServletRequest request,
                            HttpServletResponse response,
                            FilterChain chain) throws ServletException, IOException {
                        try {
                            chain.doFilter(request, response);
                        } catch (ServletException | IOException | RuntimeException failure) {
                            report(request, 500, gatewayCorrelationEnabled);
                            throw failure;
                        }
                        report(request, response.getStatus(), gatewayCorrelationEnabled);
                    }
                });
        registration.addUrlPatterns("/api/*");
        return registration;
    }

    private static void report(HttpServletRequest request, int status, boolean gatewayCorrelationEnabled) {
        Object routePattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (routePattern == null) {
            return;
        }

        String route = routePattern.toString();
        String gatewayRequestId = gatewayCorrelationEnabled ? request.getHeader("X-Request-Id") : null;
        LoggingEventBuilder summary = TELEMETRY.atInfo()
                .addKeyValue("http.request.method", request.getMethod())
                .addKeyValue("http.route", route)
                .addKeyValue("http.response.status_code", status);
        addGatewayRequestId(summary, gatewayRequestId).log("HTTP request completed");

        if (status >= 500 && (route.startsWith("/api/service-orders") || route.startsWith("/api/estimates"))) {
            var span = Span.current().getSpanContext();
            String correlationId = span.isValid() ? span.getTraceId() : UUID.randomUUID().toString();
            LoggingEventBuilder failure = TELEMETRY.atError()
                    .addKeyValue("event", "service_order.processing_failed")
                    .addKeyValue("occurrenceId", correlationId)
                    .addKeyValue("operation", request.getMethod() + " " + route)
                    .addKeyValue("errorCode", "SERVICE_ORDER_HTTP_FAILURE")
                    .addKeyValue("correlationId", correlationId)
                    .addKeyValue("occurredAt", Instant.now().toString());
            addGatewayRequestId(failure, gatewayRequestId).log("Service order request failed");
        }
    }

    private static LoggingEventBuilder addGatewayRequestId(LoggingEventBuilder event, String requestId) {
        // Only enable behind the Gateway, which overwrites this header with its own request ID.
        if (requestId != null && GATEWAY_REQUEST_ID.matcher(requestId).matches()) {
            event.addKeyValue("gatewayRequestId", requestId);
        }
        return event;
    }
}

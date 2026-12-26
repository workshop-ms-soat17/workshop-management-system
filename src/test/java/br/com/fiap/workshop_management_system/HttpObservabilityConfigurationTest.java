package br.com.fiap.workshop_management_system;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

class HttpObservabilityConfigurationTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger("workshop.telemetry.http");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final HttpObservabilityConfiguration configuration = new HttpObservabilityConfiguration();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void recordsGatewayRequestIdOnRequestAndOperationalFailure() throws Exception {
        execute(true, "J9aFdjXoIAMEP1w=", 500);

        assertThat(appender.list).hasSize(2).allSatisfy(event ->
                assertThat(event.getKeyValuePairs()).anySatisfy(pair -> {
                    assertThat(pair.key).isEqualTo("gatewayRequestId");
                    assertThat(pair.value).isEqualTo("J9aFdjXoIAMEP1w=");
                }));
    }

    @Test
    void doesNotCaptureClientHeaderWhenGatewayCorrelationIsDisabled() throws Exception {
        execute(false, "J9aFdjXoIAMEP1w=", 200);

        assertNoGatewayRequestId();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bearer secret", "invalid\nheader", "short",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void ignoresMalformedGatewayIds(String requestId) throws Exception {
        execute(true, requestId, 200);

        assertNoGatewayRequestId();
    }

    @Test
    void ignoresMissingGatewayId() throws Exception {
        execute(true, null, 200);

        assertNoGatewayRequestId();
    }

    private void execute(boolean enabled, String requestId, int status) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/service-orders/123");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/service-orders/{id}");
        if (requestId != null) {
            request.addHeader("X-Request-Id", requestId);
        }
        var response = new MockHttpServletResponse();
        response.setStatus(status);
        configuration.httpTelemetryFilter(enabled).getFilter().doFilter(request, response, (req, res) -> { });
    }

    private void assertNoGatewayRequestId() {
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getKeyValuePairs())
                .noneMatch(pair -> "gatewayRequestId".equals(pair.key));
    }
}

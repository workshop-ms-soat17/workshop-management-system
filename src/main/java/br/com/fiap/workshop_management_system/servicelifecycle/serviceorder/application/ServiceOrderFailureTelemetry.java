package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application;

import io.opentelemetry.api.trace.Span;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ServiceOrderFailureTelemetry {

    private static final Logger TELEMETRY = LoggerFactory.getLogger("workshop.telemetry.serviceorder");

    private ServiceOrderFailureTelemetry() {
    }

    public static void recordIntegrationFailure(String operation, String integration, String occurrenceId) {
        var span = Span.current().getSpanContext();
        TELEMETRY.atError()
                .addKeyValue("event", "service_order.processing_failed")
                .addKeyValue("occurrenceId", occurrenceId)
                .addKeyValue("operation", operation)
                .addKeyValue("integration", integration)
                .addKeyValue("errorCode", "SERVICE_ORDER_INTEGRATION_FAILURE")
                .addKeyValue("correlationId", span.isValid() ? span.getTraceId() : occurrenceId)
                .addKeyValue("occurredAt", Instant.now().toString())
                .log("Service order integration failed");
    }
}

package br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.infrastructure.supplier;

import io.opentelemetry.api.trace.Span;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.UUID;

final class SupplierFailureTelemetry {

    private static final Logger TELEMETRY = LoggerFactory.getLogger("workshop.telemetry.purchaseorder");

    private SupplierFailureTelemetry() {
    }

    // The purchase order ID stays the same when the client retries, so the retries count as one occurrence.
    static void record(String errorCode, UUID purchaseOrderId) {
        var span = Span.current().getSpanContext();
        String occurrenceId = purchaseOrderId.toString();
        TELEMETRY.atError()
                .addKeyValue("event", "purchase_order.integration_failed")
                .addKeyValue("occurrenceId", occurrenceId)
                .addKeyValue("operation", "purchase_order_submission")
                .addKeyValue("integration", "supplier")
                .addKeyValue("errorCode", errorCode)
                .addKeyValue("correlationId", span.isValid() ? span.getTraceId() : occurrenceId)
                .addKeyValue("occurredAt", Instant.now().toString())
                .log("External supplier integration failed");
    }
}

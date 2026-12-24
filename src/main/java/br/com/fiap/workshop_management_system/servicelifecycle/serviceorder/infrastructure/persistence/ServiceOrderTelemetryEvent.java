package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.persistence;

import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.ServiceOrderStatusLabel;
import java.time.Instant;
import java.util.UUID;

interface ServiceOrderTelemetryEvent {

    record Opened(UUID orderId, Instant openedAt) implements ServiceOrderTelemetryEvent {
    }

    record StageExited(
            UUID orderId,
            ServiceOrderStatusLabel previous,
            ServiceOrderStatusLabel current,
            Instant enteredAt,
            Instant exitedAt) implements ServiceOrderTelemetryEvent {
    }
}

package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.persistence;

import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.ServiceOrderStatusLabel;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@ConditionalOnProperty(name = "app.observability.enabled", havingValue = "true")
class ServiceOrderTelemetryListener {

    private static final Logger TELEMETRY = LoggerFactory.getLogger("workshop.telemetry.serviceorder");

    @TransactionalEventListener
    void onOpened(ServiceOrderTelemetryEvent.Opened event) {
        TELEMETRY.atInfo()
                .addKeyValue("event", "service_order.opened")
                .addKeyValue("eventId", event.orderId().toString())
                .addKeyValue("occurredAt", event.openedAt().toString())
                .log("Service order opened");
    }

    @TransactionalEventListener
    void onStageExited(ServiceOrderTelemetryEvent.StageExited event) {
        if (!isMeasured(event.previous(), event.current())) {
            return;
        }
        Duration duration = Duration.between(event.enteredAt(), event.exitedAt());
        TELEMETRY.atInfo()
                .addKeyValue("event", "service_order.status_changed")
                .addKeyValue("eventId", event.orderId() + ":" + event.previous() + ":" + event.enteredAt())
                .addKeyValue("occurredAt", event.exitedAt().toString())
                .addKeyValue("status", event.previous().name())
                .addKeyValue("durationSeconds", duration.toMillis() / 1000.0)
                .log("Service order stage exited");
    }

    private boolean isMeasured(ServiceOrderStatusLabel previous, ServiceOrderStatusLabel current) {
        return switch (previous) {
            case DIAGNOSTICO, EXECUCAO -> true;
            case FINALIZADA -> current == ServiceOrderStatusLabel.ENTREGUE;
            default -> false;
        };
    }
}

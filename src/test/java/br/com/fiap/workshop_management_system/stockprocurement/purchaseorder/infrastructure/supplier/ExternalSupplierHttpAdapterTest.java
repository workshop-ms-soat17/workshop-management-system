package br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.infrastructure.supplier;

import br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.application.exception.ExternalSupplierInvalidResponseException;
import br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.application.exception.ExternalSupplierUnavailableException;
import br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.application.port.ExternalPurchaseOrderCommand;
import br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.application.port.ExternalPurchaseOrderLine;
import br.com.fiap.workshop_management_system.stockprocurement.purchaseorder.application.port.ExternalPurchaseOrderResult;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalSupplierHttpAdapterTest {

    private final Logger telemetry = (Logger) LoggerFactory.getLogger("workshop.telemetry.purchaseorder");
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private WireMockServer wireMock;
    private ExternalSupplierHttpAdapter adapter;

    @BeforeEach
    void setUp() {
        events.start();
        telemetry.addAppender(events);
        wireMock = new WireMockServer(0);
        wireMock.start();
        ExternalSupplierProperties properties = new ExternalSupplierProperties(
                URI.create(wireMock.baseUrl()), Duration.ofSeconds(1), Duration.ofMillis(200), null);
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        adapter = new ExternalSupplierHttpAdapter(
                RestClient.builder().baseUrl(wireMock.baseUrl()).requestFactory(requestFactory).build(),
                properties,
                JsonMapper.builder().build());
    }

    @AfterEach
    void tearDown() {
        telemetry.detachAppender(events);
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    @Test
    void translatesAcceptanceAndSendsOnlyTheSupplierContract() {
        UUID idempotencyKey = UUID.randomUUID();
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"supplierOrderReference\":\"SUP-123\",\"status\":\"ACCEPTED\"}")));

        ExternalPurchaseOrderResult result = adapter.submit(command(idempotencyKey));

        ExternalPurchaseOrderResult.Accepted accepted =
                assertInstanceOf(ExternalPurchaseOrderResult.Accepted.class, result);
        assertEquals("SUP-123", accepted.externalReference());
        wireMock.verify(postRequestedFor(urlEqualTo("/api/v1/purchase-orders"))
                .withHeader("Idempotency-Key", equalTo(idempotencyKey.toString()))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath(
                        "$.items[0].productCode", equalTo("OIL-FILTER-001"))));
    }

    @Test
    void sanitizesRejectionsAndClassifiesTechnicalFailures() {
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                        .withBody("{\"code\":\"unsafe code!\",\"message\":\"internal detail\"}")));
        ExternalPurchaseOrderResult.Rejected rejected = assertInstanceOf(
                ExternalPurchaseOrderResult.Rejected.class,
                adapter.submit(command(UUID.randomUUID())));
        assertEquals("SUPPLIER_REJECTED", rejected.rejectionCode());

        wireMock.resetAll();
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(503).withBody("secret")));
        assertThrows(ExternalSupplierUnavailableException.class,
                () -> adapter.submit(command(UUID.randomUUID())));

        wireMock.resetAll();
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("not-json")));
        assertThrows(ExternalSupplierInvalidResponseException.class,
                () -> adapter.submit(command(UUID.randomUUID())));
    }

    @Test
    void classifiesTimeoutWhileReadingAnAcceptedBodyAsUnavailable() {
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(201).withFixedDelay(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"supplierOrderReference\":\"SUP-123\",\"status\":\"ACCEPTED\"}")));

        assertThrows(ExternalSupplierUnavailableException.class,
                () -> adapter.submit(command(UUID.randomUUID())));
    }

    @Test
    void reportsTechnicalFailuresWithAStableOccurrenceAndNoSupplierContent() {
        ExternalPurchaseOrderCommand command = command(UUID.randomUUID());
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(503).withBody("secret")));
        assertThrows(ExternalSupplierUnavailableException.class, () -> adapter.submit(command));

        wireMock.resetAll();
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("not-json")));
        assertThrows(ExternalSupplierInvalidResponseException.class, () -> adapter.submit(command));

        wireMock.stop();
        assertThrows(ExternalSupplierUnavailableException.class, () -> adapter.submit(command));

        assertEquals(
                List.of("EXTERNAL_SUPPLIER_UNAVAILABLE", "EXTERNAL_SUPPLIER_INVALID_RESPONSE",
                        "EXTERNAL_SUPPLIER_UNAVAILABLE"),
                events.list.stream().map(event -> fields(event).get("errorCode")).toList());
        for (ILoggingEvent event : events.list) {
            Map<String, Object> fields = fields(event);
            // The allowlist keeps SKUs, the client idempotency key and supplier responses out of the telemetry.
            assertEquals(Set.of("event", "occurrenceId", "operation", "integration", "errorCode", "correlationId",
                    "occurredAt"), fields.keySet());
            assertEquals("purchase_order.integration_failed", fields.get("event"));
            assertEquals("supplier", fields.get("integration"));
            assertEquals(command.purchaseOrderId().toString(), fields.get("occurrenceId"));
            assertEquals(Level.ERROR, event.getLevel());
            assertEquals("External supplier integration failed", event.getFormattedMessage());
        }
    }

    @Test
    void doesNotReportAcceptedOrRejectedOrdersAsFailures() {
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/json")
                        .withBody("{\"code\":\"OUT_OF_STOCK\"}")));
        adapter.submit(command(UUID.randomUUID()));

        wireMock.resetAll();
        wireMock.stubFor(post(urlEqualTo("/api/v1/purchase-orders"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"supplierOrderReference\":\"SUP-123\",\"status\":\"ACCEPTED\"}")));
        adapter.submit(command(UUID.randomUUID()));

        assertTrue(events.list.isEmpty());
    }

    private Map<String, Object> fields(ILoggingEvent event) {
        return event.getKeyValuePairs().stream().collect(Collectors.toMap(pair -> pair.key, pair -> pair.value));
    }

    private ExternalPurchaseOrderCommand command(UUID idempotencyKey) {
        return new ExternalPurchaseOrderCommand(
                UUID.randomUUID(),
                idempotencyKey,
                List.of(new ExternalPurchaseOrderLine("OIL-FILTER-001", 3)));
    }
}

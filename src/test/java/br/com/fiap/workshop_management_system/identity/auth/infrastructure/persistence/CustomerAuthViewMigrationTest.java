package br.com.fiap.workshop_management_system.identity.auth.infrastructure.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Startup coverage of the customer auth contract (customer-cpf-authentication): the view exposes exactly the three
 * columns the CPF function reads, and Spring registers the reader callback in Flyway.
 */
@SpringBootTest
@Transactional
class CustomerAuthViewMigrationTest {

    // The in-memory database is shared with other test classes, whose order differs between Windows and Linux. TaxId
    // rejects repeated digits, so no test that registers a customer can have taken this unique document before.
    private static final String UNREGISTRABLE_DOCUMENT = "00000000000";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void viewExposesOnlyIdDocumentAndActive() {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO customers (id, name, document, contact_email, contact_phone, active) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                bytesOf(id), "Generated Customer", UNREGISTRABLE_DOCUMENT,
                "generated@example.test", "11999990000", false);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM customer_auth_view WHERE document = ?", UNREGISTRABLE_DOCUMENT);

        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals(3, row.size());
        assertTrue(Arrays.equals(bytesOf(id), (byte[]) row.get("ID")));
        assertEquals(UNREGISTRABLE_DOCUMENT, row.get("DOCUMENT"));
        assertEquals(false, row.get("ACTIVE"));
    }

    @Test
    void readerCallbackIsRegisteredInFlyway() {
        assertTrue(Arrays.stream(flyway.getConfiguration().getCallbacks())
                .anyMatch(CustomerAuthReaderCallback.class::isInstance));
    }

    private static byte[] bytesOf(UUID id) {
        return ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array();
    }
}

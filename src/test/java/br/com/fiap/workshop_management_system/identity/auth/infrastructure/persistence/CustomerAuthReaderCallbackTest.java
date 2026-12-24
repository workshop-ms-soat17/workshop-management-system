package br.com.fiap.workshop_management_system.identity.auth.infrastructure.persistence;

import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomerAuthReaderCallbackTest {

    private static final String PASSWORD = "abcDEF123ghiJKL456mnoPQR";

    private final Context context = mock(Context.class);
    private final Connection connection = mock(Connection.class);
    private final DatabaseMetaData metaData = mock(DatabaseMetaData.class);
    private final PreparedStatement create = mock(PreparedStatement.class);
    private final PreparedStatement alter = mock(PreparedStatement.class);
    private final Statement grant = mock(Statement.class);

    @BeforeEach
    void setUp() throws SQLException {
        when(context.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("MySQL");
        when(connection.getCatalog()).thenReturn("workshop_hml");
        when(connection.prepareStatement(
                "CREATE USER IF NOT EXISTS 'customer_auth_reader'@'%' IDENTIFIED BY ?")).thenReturn(create);
        when(connection.prepareStatement("ALTER USER 'customer_auth_reader'@'%' IDENTIFIED BY ?")).thenReturn(alter);
        when(connection.createStatement()).thenReturn(grant);
    }

    @Test
    void runsOnlyAfterMigrateAndOutsideATransaction() {
        CustomerAuthReaderCallback callback = new CustomerAuthReaderCallback(PASSWORD);

        assertTrue(callback.supports(Event.AFTER_MIGRATE, context));
        assertFalse(callback.supports(Event.BEFORE_MIGRATE, context));
        assertFalse(callback.supports(Event.AFTER_EACH_MIGRATE, context));
        assertFalse(callback.canHandleInTransaction(Event.AFTER_MIGRATE, context));
    }

    @Test
    void createsTheReaderWithThePasswordAsParameterAndGrantsOnlyTheView() throws SQLException {
        new CustomerAuthReaderCallback(PASSWORD).handle(Event.AFTER_MIGRATE, context);

        InOrder order = inOrder(create, alter, grant);
        order.verify(create).setString(1, PASSWORD);
        order.verify(create).execute();
        order.verify(alter).setString(1, PASSWORD);
        order.verify(alter).execute();
        ArgumentCaptor<String> grantSql = ArgumentCaptor.forClass(String.class);
        order.verify(grant).execute(grantSql.capture());
        assertEquals("GRANT SELECT ON `workshop_hml`.`customer_auth_view` TO 'customer_auth_reader'@'%'",
                grantSql.getValue());
    }

    @Test
    void skipsWithoutAPassword() throws SQLException {
        new CustomerAuthReaderCallback("").handle(Event.AFTER_MIGRATE, context);
        new CustomerAuthReaderCallback(null).handle(Event.AFTER_MIGRATE, context);

        verify(connection, never()).prepareStatement(anyString());
        verify(connection, never()).createStatement();
    }

    @Test
    void skipsWhenTheDatabaseIsNotMySql() throws SQLException {
        when(metaData.getDatabaseProductName()).thenReturn("H2");

        new CustomerAuthReaderCallback(PASSWORD).handle(Event.AFTER_MIGRATE, context);

        verify(connection, never()).prepareStatement(anyString());
        verify(connection, never()).createStatement();
    }

    @Test
    void refusesAPasswordOutsideTheGeneratedFormat() throws SQLException {
        CustomerAuthReaderCallback callback = new CustomerAuthReaderCallback("short'; DROP USER x; --");

        assertThrows(IllegalStateException.class, () -> callback.handle(Event.AFTER_MIGRATE, context));
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    void refusesAnUnexpectedSchemaNameBeforeBuildingTheGrant() throws SQLException {
        when(connection.getCatalog()).thenReturn("workshop`; DROP DATABASE x; --");

        CustomerAuthReaderCallback callback = new CustomerAuthReaderCallback(PASSWORD);

        assertThrows(IllegalStateException.class, () -> callback.handle(Event.AFTER_MIGRATE, context));
        verify(connection, never()).createStatement();
    }

    @Test
    void wrapsDatabaseFailuresWithoutThePassword() throws SQLException {
        when(create.execute()).thenThrow(new SQLException("Access denied"));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new CustomerAuthReaderCallback(PASSWORD).handle(Event.AFTER_MIGRATE, context));

        assertFalse(failure.getMessage().contains(PASSWORD));
    }
}

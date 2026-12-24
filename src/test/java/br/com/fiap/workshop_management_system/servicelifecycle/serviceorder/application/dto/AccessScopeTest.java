package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessScopeTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    @Test
    void ownedByAllowsOnlyTheSameCustomer() {
        AccessScope scope = AccessScope.ownedBy(CUSTOMER_ID);

        assertTrue(scope.allows(UUID.fromString(CUSTOMER_ID.toString())));
        assertFalse(scope.allows(UUID.randomUUID()));
    }

    @Test
    void ownedByRejectsAResourceWithoutOwner() {
        assertFalse(AccessScope.ownedBy(CUSTOMER_ID).allows(null));
    }

    @Test
    void ownedByWithoutACustomerRejectsEverythingIncludingAResourceWithoutOwner() {
        AccessScope scope = AccessScope.ownedBy(null);

        assertFalse(scope.allows(CUSTOMER_ID));
        assertFalse(scope.allows(null));
    }

    @Test
    void unrestrictedAllowsAnyOwner() {
        assertTrue(AccessScope.unrestricted().allows(CUSTOMER_ID));
        assertTrue(AccessScope.unrestricted().allows(null));
    }

    @Test
    void noneRejectsAnyOwner() {
        assertFalse(AccessScope.none().allows(CUSTOMER_ID));
        assertFalse(AccessScope.none().allows(null));
    }
}

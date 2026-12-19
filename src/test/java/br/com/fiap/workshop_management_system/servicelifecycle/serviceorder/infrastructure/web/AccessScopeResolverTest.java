package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.web;

import br.com.fiap.workshop_management_system.identity.AuthenticatedPrincipal;
import br.com.fiap.workshop_management_system.identity.SubjectType;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.AccessScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessScopeResolverTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final AccessScopeResolver resolver = new AccessScopeResolver();

    @ParameterizedTest
    @EnumSource(SubjectType.class)
    void customerReachesOnlyTheLinkedCustomerWhicheverLoginWasUsed(SubjectType subjectType) {
        AccessScope scope = resolver.resolve(authenticated(subjectType, Role.CUSTOMER, CUSTOMER_ID));

        assertTrue(scope.allows(CUSTOMER_ID));
        assertFalse(scope.allows(UUID.randomUUID()));
    }

    @Test
    void customerWithoutALinkedCustomerReachesNothing() {
        assertReachesNothing(resolver.resolve(authenticated(SubjectType.USER_ACCOUNT, Role.CUSTOMER, null)));
    }

    @Test
    void customerAuthorityWithAnotherPrincipalTypeReachesNothing() {
        assertReachesNothing(resolver.resolve(withAuthorities("someone", "CUSTOMER")));
    }

    @Test
    void customerRestrictionWinsOverAnyOtherAuthority() {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                UUID.randomUUID(), SubjectType.USER_ACCOUNT, Role.CUSTOMER, CUSTOMER_ID);

        AccessScope scope = resolver.resolve(withAuthorities(principal, "ADMIN", "CUSTOMER"));

        assertTrue(scope.allows(CUSTOMER_ID));
        assertFalse(scope.allows(UUID.randomUUID()));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = "CUSTOMER", mode = EnumSource.Mode.EXCLUDE)
    void internalRolesAreUnrestricted(Role role) {
        assertTrue(resolver.resolve(authenticated(SubjectType.USER_ACCOUNT, role, null)).allows(CUSTOMER_ID));
    }

    @Test
    void externalApprovalGatewayIsUnrestricted() {
        AccessScope scope = resolver.resolve(
                withAuthorities("estimate-approval-gateway", "ESTIMATE_APPROVAL_GATEWAY"));

        assertTrue(scope.allows(CUSTOMER_ID));
    }

    @Test
    void unknownOrMissingAuthorityReachesNothing() {
        assertReachesNothing(resolver.resolve(withAuthorities("someone", "AUDITOR")));
        assertReachesNothing(resolver.resolve(withAuthorities("someone")));
    }

    @Test
    void missingAuthenticationReachesNothing() {
        assertReachesNothing(resolver.resolve(null));
    }

    private static void assertReachesNothing(AccessScope scope) {
        assertFalse(scope.allows(CUSTOMER_ID));
        assertFalse(scope.allows(null));
    }

    private static Authentication authenticated(SubjectType subjectType, Role role, UUID linkedDomainId) {
        return withAuthorities(
                new AuthenticatedPrincipal(UUID.randomUUID(), subjectType, role, linkedDomainId), role.name());
    }

    private static Authentication withAuthorities(Object principal, String... authorities) {
        return new UsernamePasswordAuthenticationToken(
                principal, null, AuthorityUtils.createAuthorityList(authorities));
    }
}

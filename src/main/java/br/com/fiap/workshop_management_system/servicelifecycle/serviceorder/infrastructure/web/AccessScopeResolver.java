package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.web;

import br.com.fiap.workshop_management_system.identity.AuthenticatedPrincipal;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.AccessScope;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Translates the authentication into an {@link AccessScope}. Single place of this module that knows the identity
 * principal: the estimate gateway authenticates with a plain {@code String} principal, so a
 * {@code @AuthenticationPrincipal} expression reading a field would fail on the decisions route.
 */
@Component
public class AccessScopeResolver {

    private static final String CUSTOMER_AUTHORITY = "CUSTOMER";
    // Explicit list: a new role starts without access instead of inheriting it.
    private static final Set<String> UNRESTRICTED_AUTHORITIES =
            Set.of("MANAGER", "ADMIN", "TECHNICIAN", "ESTIMATE_APPROVAL_GATEWAY");

    public AccessScope resolve(Authentication authentication) {
        if (authentication == null) {
            return AccessScope.none();
        }
        Set<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        if (authorities.contains(CUSTOMER_AUTHORITY)) {
            return authentication.getPrincipal() instanceof AuthenticatedPrincipal principal
                    ? AccessScope.ownedBy(principal.linkedDomainId())
                    : AccessScope.none();
        }
        return authorities.stream().anyMatch(UNRESTRICTED_AUTHORITIES::contains)
                ? AccessScope.unrestricted()
                : AccessScope.none();
    }
}

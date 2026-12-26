package br.com.fiap.workshop_management_system.identity;

import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;

import java.util.UUID;

/**
 * Principal placed in the SecurityContext for a Bearer JWT. Other modules should read single fields through
 * {@code @AuthenticationPrincipal(expression = "...")}. Routes also open to the estimate gateway cannot, because
 * its principal is a plain {@code String}; there, one web adapter per module imports this type.
 *
 * @param subjectId       {@code UserAccount} ID or, for {@link SubjectType#CUSTOMER}, the {@code Customer} ID
 * @param linkedDomainId  domain aggregate the subject acts for; for any {@code CUSTOMER} role it is the
 *                        {@code Customer} ID, whichever issuer signed the token
 */
public record AuthenticatedPrincipal(UUID subjectId, SubjectType subjectType, Role role, UUID linkedDomainId) {
}

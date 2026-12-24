package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto;

import java.util.UUID;

/**
 * Which customer's resources the caller may reach (customer-ownership-check). Use cases reachable by customers
 * require it, so a caller that forgets the check does not compile.
 *
 * <p>Fails closed: a missing customer or a resource without owner is never a match.
 */
public final class AccessScope {

    private static final AccessScope UNRESTRICTED = new AccessScope(true, null);
    private static final AccessScope NONE = new AccessScope(false, null);

    private final boolean unrestricted;
    private final UUID customerId;

    private AccessScope(boolean unrestricted, UUID customerId) {
        this.unrestricted = unrestricted;
        this.customerId = customerId;
    }

    public static AccessScope unrestricted() {
        return UNRESTRICTED;
    }

    public static AccessScope ownedBy(UUID customerId) {
        return customerId == null ? NONE : new AccessScope(false, customerId);
    }

    public static AccessScope none() {
        return NONE;
    }

    public boolean allows(UUID ownerId) {
        return unrestricted || (customerId != null && customerId.equals(ownerId));
    }
}

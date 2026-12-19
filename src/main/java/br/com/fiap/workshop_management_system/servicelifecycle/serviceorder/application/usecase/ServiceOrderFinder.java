package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.usecase;

import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.AccessScope;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.domain.model.ServiceOrder;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.domain.repository.ServiceOrderRepository;

import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Shared lookup used by every use case in this package to avoid repeating the
 * same not-found handling.
 */
final class ServiceOrderFinder {

    private ServiceOrderFinder() {
    }

    static ServiceOrder getOrThrow(ServiceOrderRepository repository, UUID id) {
        return getOrThrow(repository, id, AccessScope.unrestricted());
    }

    /** A ServiceOrder outside the scope fails exactly like a missing one. */
    static ServiceOrder getOrThrow(ServiceOrderRepository repository, UUID id, AccessScope scope) {
        return repository.findById(id)
                .filter(serviceOrder -> scope.allows(serviceOrder.customerId()))
                .orElseThrow(() -> new NoSuchElementException("ServiceOrder not found: " + id));
    }

    static ServiceOrder getOrThrowForUpdate(ServiceOrderRepository repository, UUID id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException("ServiceOrder not found: " + id));
    }
}

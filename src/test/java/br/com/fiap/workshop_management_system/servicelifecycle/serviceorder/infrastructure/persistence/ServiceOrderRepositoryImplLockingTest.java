package br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.persistence;

import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.domain.model.ServiceOrder;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.domain.model.VehicleSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Guards the locking contract with a mock because H2 has no InnoDB gap locks: a locking read of an ID that does not
 * exist yet only deadlocks concurrent creations on MySQL.
 */
class ServiceOrderRepositoryImplLockingTest {

    @Test
    void savingANewServiceOrderNeverTakesALockingRead() {
        ServiceOrderJpaRepository jpaRepository = mock(ServiceOrderJpaRepository.class);
        ServiceOrderRepositoryImpl repository = new ServiceOrderRepositoryImpl(
                jpaRepository, new ServiceOrderPersistenceMapper(), mock(ApplicationEventPublisher.class));

        repository.save(ServiceOrder.create(UUID.randomUUID(), UUID.randomUUID(),
                new VehicleSnapshot("ABC1D23", "Fiat", "Uno", 2015), "Initial assessment"));

        verify(jpaRepository).save(any(ServiceOrderJpaEntity.class));
        verify(jpaRepository, never()).findByIdForUpdate(any());
    }
}

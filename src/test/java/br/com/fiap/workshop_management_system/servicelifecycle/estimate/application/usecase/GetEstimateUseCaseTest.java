package br.com.fiap.workshop_management_system.servicelifecycle.estimate.application.usecase;

import br.com.fiap.workshop_management_system.servicelifecycle.estimate.domain.model.Estimate;
import br.com.fiap.workshop_management_system.servicelifecycle.estimate.domain.model.EstimateLine;
import br.com.fiap.workshop_management_system.servicelifecycle.estimate.domain.repository.EstimateRepository;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.AccessScope;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.domain.model.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GetEstimateUseCaseTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final EstimateRepository repository = mock(EstimateRepository.class);
    private final GetEstimateUseCase useCase = new GetEstimateUseCase(repository);
    private final Estimate estimate = Estimate.create(
            UUID.randomUUID(), UUID.randomUUID(), CUSTOMER_ID,
            Instant.parse("2026-08-20T12:00:00Z"), Instant.parse("2026-08-22T12:00:00Z"),
            List.of(new EstimateLine(UUID.randomUUID(), "Oil change", Money.brl(BigDecimal.TEN), List.of())));

    @BeforeEach
    void setUp() {
        when(repository.findById(estimate.id())).thenReturn(Optional.of(estimate));
    }

    @Test
    void ownerAndInternalUsersGetTheEstimate() {
        assertSame(estimate, useCase.execute(estimate.id(), AccessScope.ownedBy(CUSTOMER_ID)));
        assertSame(estimate, useCase.execute(estimate.id(), AccessScope.unrestricted()));
    }

    @Test
    void foreignEstimateFailsLikeAMissingOne() {
        UUID missingId = UUID.randomUUID();

        assertEquals("Estimate not found: " + estimate.id(), refusalFor(estimate.id()));
        assertEquals("Estimate not found: " + missingId, refusalFor(missingId));
    }

    private String refusalFor(UUID estimateId) {
        return assertThrows(NoSuchElementException.class,
                () -> useCase.execute(estimateId, AccessScope.ownedBy(UUID.randomUUID()))).getMessage();
    }
}

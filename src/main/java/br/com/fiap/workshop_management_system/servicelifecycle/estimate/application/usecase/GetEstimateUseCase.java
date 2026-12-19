package br.com.fiap.workshop_management_system.servicelifecycle.estimate.application.usecase;

import br.com.fiap.workshop_management_system.servicelifecycle.estimate.domain.model.Estimate;
import br.com.fiap.workshop_management_system.servicelifecycle.estimate.domain.repository.EstimateRepository;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.application.dto.AccessScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class GetEstimateUseCase {

    private final EstimateRepository estimateRepository;

    public GetEstimateUseCase(EstimateRepository estimateRepository) {
        this.estimateRepository = estimateRepository;
    }

    @Transactional(readOnly = true)
    public Estimate execute(UUID estimateId, AccessScope scope) {
        return estimateRepository.findById(estimateId)
                .filter(estimate -> scope.allows(estimate.customerId()))
                .orElseThrow(() ->
                        new NoSuchElementException("Estimate not found: " + estimateId));
    }
}

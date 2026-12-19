package br.com.fiap.workshop_management_system.identity.auth.application.usecase;

import br.com.fiap.workshop_management_system.identity.auth.application.port.PasswordHasher;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Username;
import br.com.fiap.workshop_management_system.identity.auth.domain.repository.UserAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces the password that the bootstrap migration publishes in the repository with the one configured for the
 * environment (api-gateway-application-routing technical-spec, D2).
 *
 * <p>Idempotent: nothing is written when the configured password is already in use, so it is safe on every start and
 * with several replicas starting together.
 */
@Service
public class EnsureBootstrapAdminPasswordUseCase {

    private static final Username BOOTSTRAP_ADMIN = new Username("admin");

    private final UserAccountRepository repository;
    private final PasswordHasher passwordHasher;

    public EnsureBootstrapAdminPasswordUseCase(UserAccountRepository repository, PasswordHasher passwordHasher) {
        this.repository = repository;
        this.passwordHasher = passwordHasher;
    }

    /**
     * @return {@code true} when the password was replaced, {@code false} when it was already the configured one
     */
    @Transactional
    public boolean execute(String rawPassword) {
        UserAccount admin = repository.findByUsername(BOOTSTRAP_ADMIN)
                .orElseThrow(() -> new IllegalStateException("The bootstrap admin account does not exist"));
        if (passwordHasher.matches(rawPassword, admin.passwordHash())) {
            return false;
        }
        admin.changePasswordHash(passwordHasher.hash(rawPassword));
        repository.save(admin);
        return true;
    }
}

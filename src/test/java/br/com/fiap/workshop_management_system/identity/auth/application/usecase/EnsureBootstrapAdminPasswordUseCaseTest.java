package br.com.fiap.workshop_management_system.identity.auth.application.usecase;

import br.com.fiap.workshop_management_system.identity.auth.application.port.PasswordHasher;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Username;
import br.com.fiap.workshop_management_system.identity.auth.domain.repository.UserAccountRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EnsureBootstrapAdminPasswordUseCaseTest {

    private static final String CURRENT_HASH = "current-hash";
    private static final String NEW_PASSWORD = "FixtureOnlyPassword01";

    private final UserAccountRepository repository = mock(UserAccountRepository.class);
    private final PasswordHasher passwordHasher = mock(PasswordHasher.class);
    private final EnsureBootstrapAdminPasswordUseCase useCase =
            new EnsureBootstrapAdminPasswordUseCase(repository, passwordHasher);

    private final UserAccount admin = UserAccount.create(
            new Username("admin"), CURRENT_HASH, Role.ADMIN, null, Instant.parse("2026-12-19T12:00:00Z"));

    @Test
    void replacesThePasswordWhenItDiffersFromTheConfiguredOne() {
        when(repository.findByUsername(new Username("admin"))).thenReturn(Optional.of(admin));
        when(passwordHasher.matches(NEW_PASSWORD, CURRENT_HASH)).thenReturn(false);
        when(passwordHasher.hash(NEW_PASSWORD)).thenReturn("new-hash");

        assertTrue(useCase.execute(NEW_PASSWORD));

        assertEquals("new-hash", admin.passwordHash());
        verify(repository).save(admin);
    }

    @Test
    void savesNothingWhenTheConfiguredPasswordIsAlreadyInUse() {
        when(repository.findByUsername(new Username("admin"))).thenReturn(Optional.of(admin));
        when(passwordHasher.matches(NEW_PASSWORD, CURRENT_HASH)).thenReturn(true);

        assertFalse(useCase.execute(NEW_PASSWORD));

        assertEquals(CURRENT_HASH, admin.passwordHash());
        verify(repository, never()).save(any());
    }

    @Test
    void failsWhenTheBootstrapAccountDoesNotExist() {
        when(repository.findByUsername(new Username("admin"))).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> useCase.execute(NEW_PASSWORD));
        verify(repository, never()).save(any());
    }
}

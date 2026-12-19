package br.com.fiap.workshop_management_system.identity.auth.infrastructure.bootstrap;

import br.com.fiap.workshop_management_system.identity.auth.application.usecase.EnsureBootstrapAdminPasswordUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class BootstrapAdminPasswordInitializerTest {

    private final EnsureBootstrapAdminPasswordUseCase ensurePassword = mock(EnsureBootstrapAdminPasswordUseCase.class);

    @Test
    void appliesAValidPassword() {
        String password = "FixtureOnlyPassword01";

        initializer(password, true).run(null);

        verify(ensurePassword).execute(password);
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 72})
    void acceptsThePasswordLengthLimits(int length) {
        String password = "a".repeat(length);

        initializer(password, false).run(null);

        verify(ensurePassword).execute(password);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void keepsTheMigrationPasswordWhenNoneIsConfiguredNorRequired(String password) {
        initializer(password, false).run(null);

        verifyNoInteractions(ensurePassword);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void refusesToStartWithoutARequiredPassword(String password) {
        assertThrows(IllegalStateException.class, () -> initializer(password, true).run(null));
        verifyNoInteractions(ensurePassword);
    }

    // The first value is the password published in the migration; the others break the length or the alphabet.
    @ParameterizedTest
    @ValueSource(strings = {"changeme123", "fifteenletters1", "has spaces inside it", "quote\"inside-the-value"})
    void refusesToStartWithAnInvalidPasswordWithoutRevealingIt(String password) {
        IllegalStateException exception =
                assertThrows(IllegalStateException.class, () -> initializer(password, false).run(null));

        assertFalse(exception.getMessage().contains(password));
        verifyNoInteractions(ensurePassword);
    }

    @Test
    void refusesToStartWithAPasswordLongerThanTheBcryptLimit() {
        assertThrows(IllegalStateException.class, () -> initializer("a".repeat(73), false).run(null));
        verifyNoInteractions(ensurePassword);
    }

    private BootstrapAdminPasswordInitializer initializer(String password, boolean required) {
        return new BootstrapAdminPasswordInitializer(ensurePassword, password, required);
    }
}

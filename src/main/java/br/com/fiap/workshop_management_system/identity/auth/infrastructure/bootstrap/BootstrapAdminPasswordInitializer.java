package br.com.fiap.workshop_management_system.identity.auth.infrastructure.bootstrap;

import br.com.fiap.workshop_management_system.identity.auth.application.usecase.EnsureBootstrapAdminPasswordUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Applies the environment's bootstrap admin password before the application reports itself ready. Kubernetes routes
 * traffic only to ready pods, so the password published in the migration is never reachable from outside, and any
 * failure here stops the startup instead of serving with the known password.
 */
@Component
class BootstrapAdminPasswordInitializer implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(BootstrapAdminPasswordInitializer.class);
    // 72 is the BCrypt limit in bytes. Letters and digits only: the value travels through an env file and JSON.
    private static final Pattern PASSWORD_FORMAT = Pattern.compile("[A-Za-z0-9]{16,72}");

    private final EnsureBootstrapAdminPasswordUseCase ensurePassword;
    private final String password;
    private final boolean passwordRequired;

    BootstrapAdminPasswordInitializer(
            EnsureBootstrapAdminPasswordUseCase ensurePassword,
            @Value("${app.security.bootstrap-admin.password:}") String password,
            @Value("${app.security.bootstrap-admin.password-required:false}") boolean passwordRequired) {
        this.ensurePassword = ensurePassword;
        this.password = password;
        this.passwordRequired = passwordRequired;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password == null || password.isBlank()) {
            if (passwordRequired) {
                throw new IllegalStateException(
                        "app.security.bootstrap-admin.password is required in this environment");
            }
            return;
        }
        if (!PASSWORD_FORMAT.matcher(password).matches()) {
            throw new IllegalStateException(
                    "app.security.bootstrap-admin.password must have 16 to 72 letters and digits");
        }
        if (ensurePassword.execute(password)) {
            LOGGER.info("Bootstrap admin password replaced by the configured one");
        }
    }
}

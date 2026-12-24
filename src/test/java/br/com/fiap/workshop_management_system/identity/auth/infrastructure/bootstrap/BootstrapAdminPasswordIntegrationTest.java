package br.com.fiap.workshop_management_system.identity.auth.infrastructure.bootstrap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Starts the application the way AWS does, with a configured password. It uses its own database: the default one is
 * shared by every test context in the JVM, and other tests rely on the password published in the migration.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:bootstrap_admin_password;MODE=MySQL",
        "app.security.bootstrap-admin.password=" + BootstrapAdminPasswordIntegrationTest.CONFIGURED_PASSWORD,
        "app.security.bootstrap-admin.password-required=true"
})
class BootstrapAdminPasswordIntegrationTest {

    static final String CONFIGURED_PASSWORD = "FixtureOnlyPassword01";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void acceptsTheConfiguredPassword() throws Exception {
        login(CONFIGURED_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void rejectsThePasswordPublishedInTheMigration() throws Exception {
        login("changeme123").andExpect(status().isUnauthorized());
    }

    private ResultActions login(String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"" + password + "\"}"));
    }
}

package br.com.fiap.workshop_management_system;

import br.com.fiap.workshop_management_system.identity.auth.application.port.TokenIssuer;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Username;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the authorization matrix from technical-spec.md (jwt-authentication) end to end through
 * the real SecurityFilterChain — unlike the existing per-controller MockMvcTest suites, which build
 * MockMvc without {@code springSecurity()} and therefore never go through this filter chain at all.
 * Retrofitting those existing suites with authentication happens in a later checkpoint; this class is
 * the dedicated coverage for the security layer itself.
 */
@SpringBootTest
class SecurityAuthorizationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TokenIssuer tokenIssuer;

    @Value("${app.security.customer-auth.jwt-secret}")
    private String customerAuthSecret;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    private String tokenFor(Role role, UUID linkedDomainId) {
        UserAccount account = UserAccount.create(
                new Username("test." + UUID.randomUUID()), "$2a$10$hashvalue", role, linkedDomainId, Instant.now());
        return tokenIssuer.issue(account).token();
    }

    @Test
    void rejectsAnAdministrativeEndpointWithoutAToken() throws Exception {
        mockMvc.perform(get("/api/customers"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAnAdministrativeEndpointWithAnUnauthorizedRole() throws Exception {
        String token = tokenFor(Role.TECHNICIAN, UUID.randomUUID());

        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsAnAdministrativeEndpointWithAnAuthorizedRole() throws Exception {
        String token = tokenFor(Role.MANAGER, null);

        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    /**
     * The API Gateway publishes only /api/** and /health, so a path that climbs out of /api must not reach the
     * endpoints the application leaves open for local use (api-gateway-application-routing).
     */
    @ParameterizedTest
    @ValueSource(strings = {"/api/../v3/api-docs", "/api/%2e%2e/v3/api-docs", "/api/../actuator/health"})
    void rejectsPathsThatClimbOutOfTheApiPrefix(String path) throws Exception {
        mockMvc.perform(get(URI.create(path)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void purchaseOrderEndpointsRejectRequestsWithoutAToken() throws Exception {
        mockMvc.perform(get("/api/purchase-demands"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/purchase-orders/" + UUID.randomUUID() + "/receipt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void purchaseOrderEndpointsRejectNonManagerRoles() throws Exception {
        String token = tokenFor(Role.TECHNICIAN, UUID.randomUUID());

        mockMvc.perform(get("/api/purchase-demands")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/purchase-orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/purchase-orders/" + UUID.randomUUID() + "/receipt")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void purchaseOrderEndpointsAllowManagerRole() throws Exception {
        String token = tokenFor(Role.MANAGER, null);

        mockMvc.perform(get("/api/purchase-demands")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/purchase-orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/purchase-orders/" + UUID.randomUUID() + "/receipt")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void loginEndpointIsReachableWithoutAToken() throws Exception {
        // An unknown username fails business validation (401 INVALID_CREDENTIALS from
        // AuthExceptionHandler), which is only reachable if the security layer let the request
        // through in the first place instead of blocking it with its own 401 (UNAUTHORIZED).
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"unknown-" + UUID.randomUUID() + "\", \"password\": \"x\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("INVALID_CREDENTIALS"));
    }

    @Test
    void serviceOrderTrackingStatusAcceptsAnyAuthenticatedRoleIncludingCustomer() throws Exception {
        String token = tokenFor(Role.CUSTOMER, UUID.randomUUID());

        // The service order does not exist, but reaching the controller (404, not 401/403) is what
        // this test verifies about the security layer.
        mockMvc.perform(get("/api/service-orders/" + UUID.randomUUID() + "/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceOrderCreationRejectsCustomerRole() throws Exception {
        String token = tokenFor(Role.CUSTOMER, UUID.randomUUID());

        mockMvc.perform(post("/api/service-orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceOrderListingRejectsCustomerRole() throws Exception {
        String token = tokenFor(Role.CUSTOMER, UUID.randomUUID());

        mockMvc.perform(get("/api/service-orders").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void averageExecutionTimeMetricAllowsOnlyManagerAndAdmin() throws Exception {
        String endpoint = "/api/service-orders/metrics/average-execution-time";

        mockMvc.perform(get(endpoint)
                        .param("from", "2026-08-01T00:00:00Z")
                        .param("to", "2026-09-01T00:00:00Z"))
                .andExpect(status().isUnauthorized());

        for (Role role : new Role[]{Role.CUSTOMER, Role.TECHNICIAN}) {
            mockMvc.perform(get(endpoint)
                            .header("Authorization", "Bearer " + tokenFor(role, UUID.randomUUID()))
                            .param("from", "2026-08-01T00:00:00Z")
                            .param("to", "2026-09-01T00:00:00Z"))
                    .andExpect(status().isForbidden());
        }

        for (Role role : new Role[]{Role.MANAGER, Role.ADMIN}) {
            mockMvc.perform(get(endpoint)
                            .header("Authorization", "Bearer " + tokenFor(role, null))
                            .param("from", "2026-08-01T00:00:00Z")
                            .param("to", "2026-09-01T00:00:00Z"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void estimateGenerationRejectsTechnicianRole() throws Exception {
        String token = tokenFor(Role.TECHNICIAN, UUID.randomUUID());

        mockMvc.perform(post("/api/service-orders/" + UUID.randomUUID() + "/estimates")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void estimateDecisionsAllowsCustomerRole() throws Exception {
        String token = tokenFor(Role.CUSTOMER, UUID.randomUUID());

        // An empty body fails request validation (400), but that happens only after the security
        // layer already let the CUSTOMER role through — a 401/403 here would mean the role was
        // wrongly rejected before validation ever ran.
        mockMvc.perform(post("/api/estimates/" + UUID.randomUUID() + "/decisions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void estimateDecisionsRejectsTechnicianRole() throws Exception {
        String token = tokenFor(Role.TECHNICIAN, UUID.randomUUID());

        mockMvc.perform(post("/api/estimates/" + UUID.randomUUID() + "/decisions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnExpiredOrTamperedToken() throws Exception {
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer not-a-valid-jwt"))
                .andExpect(status().isUnauthorized());
    }

    // --- customer tokens from the CPF authentication function (customer-cpf-authentication) ---

    @Test
    void customerTokenFromTheCpfFunctionReachesTheRoutesAllowedToCustomers() throws Exception {
        String token = cpfFunctionToken("CUSTOMER", Instant.now().plus(Duration.ofMinutes(15)));

        // 404/400 prove the request passed the security layer and reached the controller.
        mockMvc.perform(get("/api/service-orders/" + UUID.randomUUID() + "/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/estimates/" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/estimates/" + UUID.randomUUID() + "/decisions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerTokenFromTheCpfFunctionIsForbiddenOnAdministrativeRoutes() throws Exception {
        String token = cpfFunctionToken("CUSTOMER", Instant.now().plus(Duration.ofMinutes(15)));

        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/purchase-demands").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void expiredCustomerTokenFromTheCpfFunctionIsUnauthenticated() throws Exception {
        String token = cpfFunctionToken("CUSTOMER", Instant.now().minusSeconds(1));

        mockMvc.perform(get("/api/service-orders/" + UUID.randomUUID() + "/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cpfFunctionTokenClaimingAdminIsUnauthenticatedNotForbidden() throws Exception {
        // A valid signature with a forged role never becomes an identity: 401, not 403.
        String token = cpfFunctionToken("ADMIN", Instant.now().plus(Duration.ofMinutes(15)));

        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    // --- catalog services: only MANAGER and ADMIN write (customer-ownership-check) ---

    @Test
    void catalogServiceWritesRejectOtherRolesAndLeaveTheServiceUnchanged() throws Exception {
        String name = "Catalog " + UUID.randomUUID();
        String id = createCatalogService(tokenFor(Role.ADMIN, null), name);
        List<String> forbiddenTokens = List.of(
                tokenFor(Role.CUSTOMER, UUID.randomUUID()),
                cpfFunctionToken("CUSTOMER", Instant.now().plus(Duration.ofMinutes(15))),
                tokenFor(Role.TECHNICIAN, UUID.randomUUID()));

        for (String token : forbiddenTokens) {
            for (MockHttpServletRequestBuilder write : catalogServiceWrites(id)) {
                mockMvc.perform(write.header("Authorization", "Bearer " + token))
                        .andExpect(status().isForbidden());
            }
        }

        mockMvc.perform(get("/api/catalog-services/" + id)
                        .header("Authorization", "Bearer " + tokenFor(Role.ADMIN, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(name))
                .andExpect(jsonPath("$.basePrice.value").value(150.0))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void catalogServiceRoutesRejectRequestsWithoutAToken() throws Exception {
        String id = UUID.randomUUID().toString();

        for (MockHttpServletRequestBuilder write : catalogServiceWrites(id)) {
            mockMvc.perform(write).andExpect(status().isUnauthorized());
        }
        mockMvc.perform(get("/api/catalog-services")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/catalog-services/" + id)).andExpect(status().isUnauthorized());
    }

    @Test
    void catalogServiceWritesAllowManagerAndAdmin() throws Exception {
        for (Role role : new Role[]{Role.MANAGER, Role.ADMIN}) {
            String token = tokenFor(role, null);
            String id = createCatalogService(token, "Catalog " + UUID.randomUUID());

            mockMvc.perform(renameCatalogService(id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(changeCatalogServicePrice(id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(delete("/api/catalog-services/" + id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isNoContent());
        }
    }

    @Test
    void catalogServiceReadsStayOpenToEveryAuthenticatedRole() throws Exception {
        String id = createCatalogService(tokenFor(Role.ADMIN, null), "Catalog " + UUID.randomUUID());

        for (Role role : Role.values()) {
            boolean linked = role == Role.CUSTOMER || role == Role.TECHNICIAN;
            String token = tokenFor(role, linked ? UUID.randomUUID() : null);

            mockMvc.perform(get("/api/catalog-services").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/catalog-services/" + id).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
        }
    }

    private String createCatalogService(String token, String name) throws Exception {
        String response = mockMvc.perform(createCatalogServiceRequest(name)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private static List<MockHttpServletRequestBuilder> catalogServiceWrites(String id) {
        return List.of(
                createCatalogServiceRequest("Catalog " + UUID.randomUUID()),
                renameCatalogService(id),
                changeCatalogServicePrice(id),
                delete("/api/catalog-services/" + id));
    }

    private static MockHttpServletRequestBuilder createCatalogServiceRequest(String name) {
        return post("/api/catalog-services")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "%s", "basePrice": {"value": 150.00, "currency": "BRL"}}
                        """.formatted(name));
    }

    private static MockHttpServletRequestBuilder renameCatalogService(String id) {
        return patch("/api/catalog-services/" + id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Renamed " + UUID.randomUUID() + "\"}");
    }

    private static MockHttpServletRequestBuilder changeCatalogServicePrice(String id) {
        return patch("/api/catalog-services/" + id + "/base-price")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"basePrice\": {\"value\": 1.00, \"currency\": \"BRL\"}}");
    }

    private String cpfFunctionToken(String role, Instant expiresAt) {
        return Jwts.builder()
                .header().keyId("workshop-customer-auth").and()
                .issuer("workshop-customer-auth")
                .subject(UUID.randomUUID().toString())
                .claim("role", role)
                .issuedAt(Date.from(expiresAt.minus(Duration.ofMinutes(15))))
                .expiration(Date.from(expiresAt))
                .signWith(Keys.hmacShaKeyFor(customerAuthSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}

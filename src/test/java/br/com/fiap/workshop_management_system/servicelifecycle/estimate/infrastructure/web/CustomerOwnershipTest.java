package br.com.fiap.workshop_management_system.servicelifecycle.estimate.infrastructure.web;

import br.com.fiap.workshop_management_system.identity.auth.application.port.TokenIssuer;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Username;
import br.com.fiap.workshop_management_system.servicelifecycle.serviceorder.infrastructure.web
        .ServiceOrderHttpTestFixture;
import br.com.fiap.workshop_management_system.testsupport.TestAuth;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static br.com.fiap.workshop_management_system.testsupport.CatalogServiceHttpFixture
        .createActiveCatalogService;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Customer ownership (customer-ownership-check) through the real security filter chain, for both ways a customer
 * signs in: an application account and the CPF authentication function.
 */
@SpringBootTest
class CustomerOwnershipTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TokenIssuer tokenIssuer;

    @Value("${app.security.customer-auth.jwt-secret}")
    private String customerAuthSecret;

    private MockMvc adminMockMvc;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        adminMockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .defaultRequest(get("/").header("Authorization", "Bearer " + TestAuth.adminToken(tokenIssuer)))
                .build();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void ownerFollowsTheServiceOrderAndDecidesTheEstimate() throws Exception {
        for (TokenSource source : TokenSource.values()) {
            SentEstimate sent = sentEstimate();
            String token = customerToken(source, sent.customerId());

            as(token, statusOf(sent.serviceOrderId())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(sent.serviceOrderId()));
            as(token, estimateOf(sent.estimateId())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(sent.estimateId()));
            as(token, approve(sent.estimateId(), sent.executionId())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.executions[0].status").value("READY"));
        }
    }

    @Test
    void anotherCustomerCannotReadTheServiceOrderStatus() throws Exception {
        SentEstimate sent = sentEstimate();

        for (TokenSource source : TokenSource.values()) {
            String token = customerToken(source, UUID.randomUUID());
            assertSameAsUnknown(token, sent.serviceOrderId(), CustomerOwnershipTest::statusOf);
        }
    }

    @Test
    void anotherCustomerCannotReadTheEstimate() throws Exception {
        SentEstimate sent = sentEstimate();

        for (TokenSource source : TokenSource.values()) {
            String token = customerToken(source, UUID.randomUUID());
            assertSameAsUnknown(token, sent.estimateId(), CustomerOwnershipTest::estimateOf);
        }
    }

    @Test
    void anotherCustomerCannotDecideTheEstimateAndTheLineStaysPending() throws Exception {
        for (TokenSource source : TokenSource.values()) {
            SentEstimate sent = sentEstimate();
            String token = customerToken(source, UUID.randomUUID());

            assertSameAsUnknown(token, sent.estimateId(), id -> approve(id, sent.executionId()));

            adminMockMvc.perform(get("/api/service-orders/" + sent.serviceOrderId()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.executions[0].status").value("PENDING"));
            adminMockMvc.perform(estimateOf(sent.estimateId())).andExpect(jsonPath("$.status").value("SENT"));
        }
    }

    @Test
    void refusalDoesNotRevealTheStateOrTheLinesOfAForeignEstimate() throws Exception {
        SentEstimate sent = sentEstimate();
        String token = customerToken(TokenSource.CPF_FUNCTION, UUID.randomUUID());

        // A line that is not part of the estimate, then an estimate that is already closed.
        assertSameAsUnknown(token, sent.estimateId(), id -> approve(id, UUID.randomUUID().toString()));
        adminMockMvc.perform(approve(sent.estimateId(), sent.executionId())).andExpect(status().isOk());
        assertSameAsUnknown(token, sent.estimateId(), id -> approve(id, sent.executionId()));
    }

    @Test
    void internalRolesKeepTheirCurrentAccess() throws Exception {
        SentEstimate sent = sentEstimate();

        for (Role role : List.of(Role.MANAGER, Role.ADMIN, Role.TECHNICIAN)) {
            String token = accountToken(role, role == Role.TECHNICIAN ? UUID.randomUUID() : null);
            as(token, statusOf(sent.serviceOrderId())).andExpect(status().isOk());
            as(token, estimateOf(sent.estimateId()))
                    .andExpect(role == Role.TECHNICIAN ? status().isForbidden() : status().isOk());
        }
    }

    /** Only the requested ID may differ between the two answers. */
    private void assertSameAsUnknown(String token, String foreignId, RequestById request) throws Exception {
        String unknownId = UUID.randomUUID().toString();

        String foreign = as(token, request.to(foreignId)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String unknown = as(token, request.to(unknownId)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertEquals(unknown.replace(unknownId, "<id>"), foreign.replace(foreignId, "<id>"));
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder statusOf(String serviceOrderId) {
        return get("/api/service-orders/" + serviceOrderId + "/status");
    }

    private static MockHttpServletRequestBuilder estimateOf(String estimateId) {
        return get("/api/estimates/" + estimateId);
    }

    private static MockHttpServletRequestBuilder approve(String estimateId, String executionId) {
        return post("/api/estimates/" + estimateId + "/decisions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"decisions":[{"serviceExecutionId":"%s","decision":"APPROVED"}]}
                        """.formatted(executionId));
    }

    private String customerToken(TokenSource source, UUID customerId) {
        return source == TokenSource.ACCOUNT
                ? accountToken(Role.CUSTOMER, customerId)
                : cpfFunctionToken(customerId);
    }

    private String accountToken(Role role, UUID linkedDomainId) {
        UserAccount account = UserAccount.create(
                new Username("test." + UUID.randomUUID()), "$2a$10$hashvalue", role, linkedDomainId, Instant.now());
        return tokenIssuer.issue(account).token();
    }

    private String cpfFunctionToken(UUID customerId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header().keyId("workshop-customer-auth").and()
                .issuer("workshop-customer-auth")
                .subject(customerId.toString())
                .claim("role", "CUSTOMER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofMinutes(15))))
                .signWith(Keys.hmacShaKeyFor(customerAuthSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private SentEstimate sentEstimate() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID();
        ServiceOrderHttpTestFixture.persistActiveVehicle(context, customerId, vehicleId);
        String serviceOrderId = JsonPath.read(adminPost("/api/service-orders", """
                {
                  "customerId": "%s",
                  "vehicleId": "%s",
                  "vehicleSnapshot": {"licensePlate": "ABC1D23", "brand": "Fiat", "model": "Uno", "year": 2015},
                  "priority": "NORMAL", "initialAssessment": "Initial assessment"
                }
                """.formatted(customerId, vehicleId)), "$.id");
        String technicianId = JsonPath.read(adminPost("/api/technicians",
                "{\"name\":\"Carlos Silva\",\"specialties\":[\"MECHANICAL\"]}"), "$.id");
        adminMockMvc.perform(put("/api/service-orders/{id}/diagnosis-assignee", serviceOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"technicianId\":\"" + technicianId + "\"}"))
                .andExpect(status().isOk());
        String diagnosis = adminPost("/api/service-orders/" + serviceOrderId + "/diagnosis", """
                {
                  "diagnosedByTechnicianId": "%s",
                  "items": [
                    {"catalogServiceId": "%s", "name": "Oil change", "price": {"value": 100.00, "currency": "BRL"}}
                  ]
                }
                """.formatted(technicianId, createActiveCatalogService(adminMockMvc)));
        String diagnosisId = JsonPath.read(diagnosis, "$.executions[0].diagnosisId");
        String estimate = adminPost("/api/service-orders/" + serviceOrderId + "/estimates",
                "{\"diagnosisId\":\"" + diagnosisId + "\"}");
        return new SentEstimate(customerId, serviceOrderId, JsonPath.read(estimate, "$.id"),
                JsonPath.read(diagnosis, "$.executions[0].id"));
    }

    private String adminPost(String path, String body) throws Exception {
        return adminMockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
    }

    private enum TokenSource { ACCOUNT, CPF_FUNCTION }

    private record SentEstimate(UUID customerId, String serviceOrderId, String estimateId, String executionId) {
    }

    @FunctionalInterface
    private interface RequestById {
        MockHttpServletRequestBuilder to(String id);
    }
}

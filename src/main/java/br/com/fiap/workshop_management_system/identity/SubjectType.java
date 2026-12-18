package br.com.fiap.workshop_management_system.identity;

/**
 * What the subject of an authenticated request is. Tokens issued by the application identify a
 * {@code UserAccount}; tokens issued by the CPF authentication function identify a {@code Customer} directly
 * (customer-cpf-authentication technical-spec, RFC-004 decision 1B).
 */
public enum SubjectType {
    USER_ACCOUNT,
    CUSTOMER
}

-- Read-only contract with the CPF authentication function (customer-cpf-authentication, RFC-004 option 3B).
-- The function's database user may read only this view: no name, contact, vehicles or service orders.
-- Changing these columns breaks the function: treat it as a public contract.
CREATE VIEW customer_auth_view AS
SELECT id, document, active
FROM customers;

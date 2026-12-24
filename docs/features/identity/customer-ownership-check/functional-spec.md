# Especificação Funcional: Checagem de posse do cliente

| Campo | Valor |
|---|---|
| Feature | `customer-ownership-check` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-18 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-18 |
| Referências | [RFC-004](../../../rfc/RFC-004-autenticacao-de-cliente-por-cpf.md) (decisão 6 e Riscos); feature [`customer-cpf-authentication`](../customer-cpf-authentication/functional-spec.md) (origem do pedido e revisão de segurança de 2026-12-18); feature [`jwt-authentication`](../../platform/jwt-authentication/functional-spec.md) (posse ficou fora de escopo); feature [`service-catalog-management`](../../registration/service-catalog-management/functional-spec.md) (restrição do catálogo ficou para decisão própria) |

## Problema e resultado esperado

A aplicação confere o **papel** de quem chama, mas não confere se o recurso é **dele**. Com o login por CPF, qualquer
cliente ativo obtém um token `CUSTOMER`, o que agrava duas falhas que já existiam:

1. **Posse:** um `CUSTOMER` com o ID de uma Service Order ou de um Estimate de outro cliente consegue ver o status da
   Service Order, ler o Estimate e até aprová-lo ou rejeitá-lo.
2. **Catálogo de serviços:** as rotas do catálogo aceitam qualquer papel autenticado. Um `CUSTOMER` consegue criar
   serviço, mudar o preço-base e arquivar (confirmado por teste em 2026-12-18: `201`, `200` e `204`).

Resultado esperado: um cliente só enxerga e decide o que é dele, e só a gestão da oficina altera o catálogo.

## Atores e cenários

- **Customer:** acompanha a própria Service Order e decide o próprio Estimate. Pode ter entrado por CPF ou por usuário
  e senha.
- **Manager e Admin:** operam a oficina e mantêm o catálogo.
- **Technician:** consulta o catálogo, sem alterá-lo.
- **Gateway externo de aprovação:** envia decisões assinadas (HMAC), sem ser um cliente autenticado por token.

Cenários ponta a ponta:

1. Cliente consulta o status da própria Service Order → recebe o status.
2. Cliente consulta e decide o próprio Estimate → funciona como hoje.
3. Cliente usa o ID de uma Service Order ou de um Estimate de outro cliente → recebe a mesma resposta de um ID que não
   existe, e nada é alterado.
4. Cliente tenta criar, renomear, mudar o preço ou arquivar um serviço do catálogo → recusado por falta de permissão.
5. Técnico tenta alterar o catálogo → recusado por falta de permissão; a consulta continua permitida.
6. Manager ou Admin usa essas mesmas rotas → nada muda além do que está nas regras abaixo.

## Regras de negócio

### Posse

- **Dono:** é o cliente registrado na Service Order. O dono de um Estimate é o dono da Service Order que o originou.
- **Quem é o cliente da chamada:** o `Customer` vinculado ao token, seja qual for a forma de login. Nunca é aceito um
  ID de cliente informado na requisição.
- **Operações protegidas** para o papel `CUSTOMER`:
  - consultar o status de uma Service Order;
  - consultar um Estimate;
  - decidir linhas de um Estimate.
- **Recurso de outro cliente é tratado como inexistente:** mesmo status (`404`), mesmo código e mesmo texto que um ID
  inexistente receberia. Responder "sem permissão" confirmaria que o recurso existe.
- **A posse vem antes das regras do recurso:** a recusa não pode revelar se o Estimate alheio está aberto, encerrado ou
  quais linhas tem. Corpo malformado continua respondendo `400`, pois isso não depende do recurso.
- **Recusa sem efeito:** uma decisão recusada por posse não muda Service Order, Estimate nem estoque e não dispara
  notificação.
- **Na dúvida, recusa:** se o token `CUSTOMER` não tiver um `Customer` vinculado, nenhum recurso é considerado dele.
- **Quem não passa pela checagem de posse:** `MANAGER`, `ADMIN` e `TECHNICIAN`, nas rotas que já acessam hoje, e o
  Gateway externo de aprovação, cuja confiança vem da assinatura HMAC.

### Catálogo de serviços

| Operação | Hoje | Passa a ser |
|---|---|---|
| Criar, renomear, alterar preço-base, arquivar | qualquer papel autenticado | `MANAGER`, `ADMIN` |
| Consultar por ID e listar | qualquer papel autenticado | sem mudança |

- Papel sem permissão recebe `403`, no formato de erro atual; sem token válido, `401`.
- **Quebra de compatibilidade intencional:** `TECHNICIAN` e `CUSTOMER` deixam de alterar o catálogo.

## Fora de escopo

- Listar "minhas Service Orders" ou "meus Estimates": o cliente continua precisando do ID.
- Liberar novas rotas ao `CUSTOMER`, inclusive a consulta completa da Service Order (`GET /api/service-orders/{id}`).
- Posse do `TECHNICIAN` (por exemplo, só mexer em execuções atribuídas a ele).
- Restringir a **consulta** do catálogo.
- Trocar a regra geral para rotas sem permissão explícita (hoje, qualquer papel autenticado). É a causa do problema do
  catálogo, mas afeta todas as rotas e fica como evolução.
- Mudanças na função de login por CPF, no conteúdo do token ou na sua validade.
- Alerta ou bloqueio por tentativas repetidas de acessar recursos alheios.

## Critérios de aceite

- [ ] `CUSTOMER` dono consulta o status da Service Order e consulta e decide o Estimate com o mesmo resultado de hoje.
- [ ] `CUSTOMER` que não é dono recebe `404` nas três operações, com código e texto iguais aos de um ID inexistente
      (só o ID informado na própria chamada pode variar no texto).
- [ ] Decisão sobre Estimate alheio recebe `404` também quando ele já está encerrado ou quando a linha informada não
      pertence a ele.
- [ ] Após uma decisão recusada por posse, Service Order, Estimate e reservas de estoque estão inalterados.
- [ ] A checagem vale igualmente para token do login por CPF e do login por usuário e senha.
- [ ] `MANAGER` e `ADMIN` continuam acessando recursos de qualquer cliente nas rotas que já usam; `TECHNICIAN` continua
      consultando o status de qualquer Service Order.
- [ ] Decisão pelo Gateway externo com assinatura válida continua funcionando.
- [ ] `CUSTOMER` e `TECHNICIAN` recebem `403` ao criar, renomear, mudar o preço e arquivar no catálogo, e nada é
      alterado.
- [ ] `MANAGER` e `ADMIN` continuam alterando o catálogo; todos os papéis continuam consultando.
- [ ] Chamadas sem token válido continuam recebendo `401`.
- [ ] OpenAPI, Postman e `docs/api/manual-testing.md` cobrem os novos casos, e a matriz de autorização da
      `jwt-authentication` e as specs do catálogo refletem a nova regra.

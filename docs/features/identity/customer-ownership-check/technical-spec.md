# Especificação Técnica: Checagem de posse do cliente

| Campo | Valor |
|---|---|
| Feature | `customer-ownership-check` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-18 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-18 |
| Especificação funcional | [`./functional-spec.md`](./functional-spec.md) (`Approved`, 2026-12-18) |

## Contexto e desenho

São duas mudanças independentes:

| Mudança | Onde | Pergunta que responde |
|---|---|---|
| Escrita do catálogo | `identity` (`SecurityConfig`) | "Este **papel** pode usar esta rota?" |
| Posse | `servicelifecycle` (casos de uso) | "Este recurso é **deste cliente**?" |

A segunda não cabe no `SecurityConfig`: para saber o dono é preciso carregar o recurso, e `identity` não pode depender
de `servicelifecycle`. Por isso a regra de posse fica no módulo dono do dado.

Fluxo de `GET /api/estimates/{id}` com token `CUSTOMER`:

1. `JwtAuthenticationFilter` valida o token e cria o `AuthenticatedPrincipal` (sem mudança).
2. `SecurityConfig` confere o papel (sem mudança nesta rota).
3. O controller traduz a autenticação em um **escopo de acesso** (`AccessScope`).
4. O caso de uso carrega o Estimate e descarta o resultado se o escopo não permitir o dono.
5. Resultado descartado segue o mesmo caminho de "não encontrado": `404`.

### Decisões

| # | Decisão | Alternativa descartada |
|---|---|---|
| D1 | Posse conferida no **caso de uso** | No controller: cada rota nova poderia esquecer, e o recurso já teria saído do caso de uso. No `SecurityConfig`: criaria dependência de `identity` para `servicelifecycle` |
| D2 | Caso de uso recebe um `AccessScope` **obrigatório**, sem sobrecarga antiga | Parâmetro opcional ou `UUID` nulo = "sem restrição": esquecer viraria acesso liberado. Assim, quem esquecer não compila |
| D3 | Um único tradutor, em `infrastructure/web`, importa `AuthenticatedPrincipal` (tipo público de `identity`) | `@AuthenticationPrincipal(expression = "linkedDomainId")`, usado no `PurchaseOrderController`: na rota de decisão o gateway HMAC tem um principal `String`, sem esse campo, e a expressão falharia com `500` |
| D4 | Dono do Estimate lido de `Estimate.customerId` | Carregar também a Service Order: consulta extra sem ganho. O campo é copiado da Service Order na geração, é obrigatório no banco e imutável nos dois aggregates |

## Interfaces e fluxo de dados

### `AccessScope` (novo)

Em `servicelifecycle.serviceorder.application.dto`, usado também por `estimate`, que já depende desse pacote. Sem
Spring.

| Criação | `allows(ownerId)` |
|---|---|
| `AccessScope.unrestricted()` | sempre `true` |
| `AccessScope.ownedBy(customerId)` | `true` só se os dois IDs existem e são iguais |
| `AccessScope.none()` | sempre `false` |

`ownedBy(null)` equivale a `none()`. Uma Service Order sem dono (`service_orders.customer_id` aceita nulo no schema) não
pertence a nenhum cliente.

### `AccessScopeResolver` (novo)

Em `servicelifecycle.serviceorder.infrastructure.web`. Recebe o `Authentication` do Spring Security e devolve:

| Autoridade | Escopo |
|---|---|
| `CUSTOMER` | `ownedBy(linkedDomainId)` do `AuthenticatedPrincipal`; `none()` se faltar o vínculo |
| `MANAGER`, `ADMIN`, `TECHNICIAN`, `ESTIMATE_APPROVAL_GATEWAY` | `unrestricted()` |
| Qualquer outra, ou nenhuma | `none()` |

`CUSTOMER` é avaliado primeiro. A lista de quem passa é explícita: um papel novo nasce sem acesso. O `linkedDomainId` é
o ID do `Customer` nos dois tipos de login.

### Casos de uso

| Caso de uso | Nova assinatura | Onde confere |
|---|---|---|
| `GetServiceOrderStatusUseCase` | `execute(UUID id, AccessScope scope)` | após carregar a Service Order |
| `GetEstimateUseCase` | `execute(UUID estimateId, AccessScope scope)` | após carregar o Estimate |
| `DecideEstimateLinesUseCase` | `execute(UUID estimateId, DecideEstimateLinesRequest request, AccessScope scope)` | logo após carregar o Estimate, **antes** de status, linhas e do lock da Service Order |

- O filtro entra na própria busca (`findById(id).filter(...).orElseThrow(...)`). Recurso inexistente e alheio lançam a
  mesma exceção, na mesma linha: a igualdade das respostas não depende de manter dois textos iguais.
- `ApplyExternalStatusUpdateUseCase` (RF40) passa `unrestricted()`: a rota só aceita o gateway HMAC.
- `EstimateController` e `ServiceOrderController` recebem `Authentication` como parâmetro, oculto no OpenAPI.

### Matriz de autorização

Duas regras novas no `SecurityConfig`, nesta ordem:

| Rota | Papéis |
|---|---|
| `GET /api/catalog-services/**` | qualquer papel autenticado |
| `/api/catalog-services/**` (demais métodos) | `MANAGER`, `ADMIN` |

O comentário da rota de status, que hoje diz não haver checagem de posse, é corrigido.

### Contratos e falhas

Nenhum endpoint, request, response ou código de erro novo.

| Situação | Resposta |
|---|---|
| Status de Service Order alheia | `404 NOT_FOUND`, `ServiceOrder not found: <id>` |
| Consulta ou decisão de Estimate alheio | `404 NOT_FOUND`, `Estimate not found: <id>` |
| Corpo que não passa no Bean Validation | `400`, antes de carregar o recurso (como hoje) |
| `CUSTOMER` ou `TECHNICIAN` alterando o catálogo | `403`, pelo `ApiAccessDeniedHandler` |

OpenAPI: `GET /api/estimates/{id}` passa a declarar `200` e `404`; as três rotas explicam que, para `CUSTOMER`, o `404`
inclui recurso de outro cliente; as rotas de escrita do catálogo declaram `401` e `403`.

### Documentos de outras features

- `jwt-authentication/technical-spec.md`: matriz com as linhas do catálogo e a nota de posse.
- `service-catalog-management`: "Segurança atual" e a nota da technical-spec.

Entram como adendo datado que aponta para esta feature. A decisão foi aprovada aqui, então as specs de origem não voltam
para `Draft`.

## Persistência e dados de bootstrap

- **Schema:** nenhuma mudança, nenhuma migration.
- **Classificação de dados:** nenhum seed necessário; os testes usam *fixtures* próprias.
- A conta de demonstração `customer.dev` é vinculada a um ID aleatório. Ela não é dona de nada e passa a receber `404`
  nas três operações. Para testar localmente, cria-se uma conta `CUSTOMER` com o `linkedDomainId` do cliente.

## Segurança e operação

- **Falha fechada:** sem vínculo, sem dono ou com papel desconhecido, o acesso é negado.
- **Entrada:** o cliente da chamada vem só do token assinado; nenhum parâmetro permite informá-lo.
- **Sem efeito na recusa:** a checagem ocorre antes de qualquer escrita, reserva de estoque, evento ou lock.
- **Divulgação:** mesmo corpo para alheio e inexistente. O tempo de resposta pode variar um pouco, mas os IDs são UUIDs
  aleatórios, inviáveis de enumerar. Risco aceito.
- **Logs:** nenhum log novo.
- **Segredos, configuração e dependências:** nenhuma mudança.
- **Módulos:** surge a dependência `servicelifecycle` → `identity`, só pelo tipo público e em uma classe. `identity` não
  importa nenhum módulo, então não há ciclo.
- **Rollout:** deploy comum da aplicação; a Lambda não muda. Quebra intencional: `TECHNICIAN` e `CUSTOMER` perdem a
  escrita do catálogo.
- **Recuperação:** reverter os commits; não há estado a desfazer. Reverter reabre o achado alto.

## Estratégia de testes

| Nível | Cobertura |
|---|---|
| Unitário | `AccessScope`: dono, outro cliente, ID nulo dos dois lados, irrestrito e nenhum |
| Unitário | `AccessScopeResolver`: cada papel, gateway HMAC, `CUSTOMER` sem vínculo, papel desconhecido e autenticação ausente |
| Caso de uso | Os três casos: dono acessa; não dono recebe a mesma exceção de ID inexistente. Na decisão: Estimate alheio encerrado, linha que não pertence a ele, nada salvo, nenhuma reserva e nenhum evento |
| HTTP, com a cadeia de segurança real | Dono `200` e não dono `404` nas três operações, com os dois tipos de token; corpo igual ao de ID inexistente; linha ainda `PENDING` após a recusa; `MANAGER`, `ADMIN`, `TECHNICIAN` e gateway sem regressão |
| HTTP, catálogo | Matriz papel × operação: `403` para `CUSTOMER` e `TECHNICIAN` nas 4 escritas, sem alteração; `MANAGER` e `ADMIN` escrevem; todos consultam; sem token, `401` |
| Contrato | `OpenApiContractTest` com as novas respostas |
| Módulos | `ModuleStructureTest` verde |

**Testes existentes que mudam:** dois de `EstimateControllerGatewayAuthenticationTest` usam um `CUSTOMER` com ID
aleatório e passariam a receber `404`. Eles usarão o dono da Service Order. Isso corrige o cenário, sem enfraquecer o
teste.

**Postman:** pasta nova no fluxo do `make e2e`, sem depender da AWS. Um `ADMIN` cria duas contas `CUSTOMER`, uma
vinculada ao cliente do fluxo e outra a um ID aleatório. A primeira consulta status e Estimate (`200`); a segunda recebe
`404` nas três operações; as duas recebem `403` ao alterar o catálogo. `docs/api/manual-testing.md` acompanha. O login
por CPF contra a AWS será ensaiado no lab de 22/12.

**Gates:** `./mvnw verify` verde e cobertura de no mínimo 80%, sem redução no código alterado.

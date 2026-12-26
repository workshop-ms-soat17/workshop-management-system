# Plano de Implementação: Checagem de posse do cliente

| Campo | Valor |
|---|---|
| Feature | `customer-ownership-check` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-26 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-18 |
| Especificação técnica | [`./technical-spec.md`](./technical-spec.md) (`Approved`, Santiago Silvestre, 2026-12-18) |

## Premissas

- **Branch:** `feat/identity-customer-ownership-check`, só neste repositório, criada a partir da branch do encerramento
  parcial da `customer-cpf-authentication` (CP10). As duas mexem no Postman, no guia de testes manuais e no glossário.
  O PR do CP10 entra primeiro na `dev`; depois dele, o PR desta feature mostra só as próprias mudanças.
- **Git:** cada checkpoint termina com uma mensagem de commit **sugerida**. Branch, commit, push e PR só com pedido
  explícito do Santiago.
- **Ordem:** em cada checkpoint, o teste é escrito primeiro e precisa **falhar pelo motivo certo** antes da correção. É
  a prova de que ele detecta a falha.
- **Ambiente:** CP1 a CP3 usam só Java (testes com H2). O CP4 precisa do Docker Desktop. O CP6 🔌 precisa do Learner Lab.
- Ao fim de cada checkpoint: glossário atualizado e decisões de impacto na lista "🎥 Justificativas para o vídeo".

## Checkpoints

### CP1 — Catálogo: escrita só para `MANAGER` e `ADMIN`

Vem primeiro por ser independente da posse e por fechar o achado alto.

- [x] Teste na `SecurityAuthorizationTest`: matriz papel × operação (criar, renomear, preço, arquivar, consultar e
      listar), incluindo chamada sem token e token da função de CPF. Após um `403`, o serviço continua igual.
- [x] Confirmar a falha antes da correção.
- [x] Duas regras no `SecurityConfig`, com a de `GET` antes da geral.
- [x] `401` e `403` nas anotações das quatro escritas do `CatalogServiceController` e no `OpenApiContractTest`.

Verificação: `./mvnw test -Dtest=SecurityAuthorizationTest,CatalogServiceControllerTest,OpenApiContractTest`

Commit sugerido: `fix(identity): restrict catalog service writes to manager and admin`

### CP2 — Escopo de acesso

- [x] `AccessScope` em `servicelifecycle.serviceorder.application.dto`, com teste unitário (dono, outro cliente, nulo
      dos dois lados, irrestrito e nenhum).
- [x] `AccessScopeResolver` em `servicelifecycle.serviceorder.infrastructure.web`, com teste unitário (cada papel,
      gateway HMAC, `CUSTOMER` sem vínculo, papel desconhecido e autenticação ausente).
- [x] Ajustar o Javadoc do `AuthenticatedPrincipal`, que hoje recomenda não importar o tipo.
- [x] `ModuleStructureTest` verde com a dependência `servicelifecycle` → `identity`.

Verificação: `./mvnw test -Dtest=AccessScopeTest,AccessScopeResolverTest,ModuleStructureTest`

Commit sugerido: `feat(servicelifecycle): add access scope derived from the authenticated principal`

### CP3 — Posse nas três operações

- [x] Testes de caso de uso: dono acessa; não dono recebe a mesma exceção de ID inexistente. Na decisão: Estimate
      encerrado, linha que não pertence a ele, nada salvo, nenhuma reserva e nenhum evento.
- [x] Teste HTTP `CustomerOwnershipTest`, com a cadeia de segurança real: dono e não dono nas três operações, com os
      dois tipos de token; corpo igual ao de ID inexistente; linha ainda `PENDING` após a recusa; `MANAGER`, `ADMIN` e
      `TECHNICIAN` sem regressão.
- [x] Confirmar a falha antes da correção (não dono recebe `200`).
- [x] `AccessScope` obrigatório em `GetServiceOrderStatusUseCase`, `GetEstimateUseCase` e `DecideEstimateLinesUseCase`,
      sem manter a assinatura antiga. `ApplyExternalStatusUpdateUseCase` passa `unrestricted()`.
- [x] Controllers recebem `Authentication`, oculto no OpenAPI; respostas `404` documentadas.
- [x] Os dois testes de `EstimateControllerGatewayAuthenticationTest` com cliente aleatório passam a usar o dono.
- [x] Corrigir o comentário da rota de status no `SecurityConfig`.

Verificação: `./mvnw verify`

Commit sugerido: `feat(servicelifecycle): enforce customer ownership on service order status and estimates`

### CP4 — Postman e teste ponta a ponta local

- [x] Pasta `Customer ownership` no Postman: criar as duas contas `CUSTOMER`, fazer os dois logins, consultar como dono
      (`200`), receber `404` nas três operações como outro cliente e `403` na escrita do catálogo.
- [x] Usernames gerados a cada execução, para poder repetir no mesmo banco.
- [x] Incluir a pasta no `E2E_STEPS` do `Makefile` **antes** de `Decide estimate lines`: se a decisão do outro cliente
      tivesse efeito, o passo seguinte falharia.
- [x] `docs/api/manual-testing.md`: pré-requisitos, ordem, variáveis e resultados esperados.
- [x] Rodar o fluxo completo contra a aplicação real no Docker.

Verificação: `docker compose up -d --build` e os passos do `make e2e`

Commit sugerido: `test(identity): cover customer ownership in the postman e2e flow`

### CP5 — Documentação, segurança e PR

- [x] Adendos datados: matriz da `jwt-authentication` e segurança da `service-catalog-management`.
- [x] Tabela de segurança abaixo preenchida, com status por item.
- [x] Atualizar as linhas "Posse do `CUSTOMER`" e "Permissão no catálogo de serviços" na
      `customer-cpf-authentication`.
- [x] `./mvnw verify` final, com cobertura de no mínimo 80%.
- [x] Descrição do PR para a `dev`.

Commit sugerido: `docs(identity): record customer ownership check evidence`

### CP6 — Ensaio na AWS 🔌

Feito em 2026-12-26, com o código na `main`.

- [x] Login por CPF de dois clientes gerados. Cada um acessa o próprio recurso e recebe `404` no do outro.
- [x] `403` ao alterar o catálogo com o token do login por CPF.
- [ ] Critérios de aceite das duas features conferidos. Com os gates cumpridos, marcar `customer-ownership-check` e
      `customer-cpf-authentication` como `Implemented`.

## Revisão de segurança

Feita em 2026-12-18.

| Item | Achado | Mitigação e evidência | Status |
|---|---|---|---|
| Validação de entrada e *mass assignment* | O cliente da chamada não pode ser informado na requisição | Vem só do token assinado; nenhum DTO mudou | Resolvido (CP3) |
| Permissão por papel | Catálogo aceitava escrita de qualquer papel (alto, pré-existente) | Escrita só para `MANAGER` e `ADMIN`; matriz de papéis testada | Resolvido (CP1) |
| Posse do recurso (IDOR) | `CUSTOMER` lia e decidia recurso alheio (alto, pré-existente) | `AccessScope` obrigatório nos três casos de uso; falha fechada | Resolvido (CP2, CP3) |
| Outras rotas abertas | Regra geral aceita qualquer papel em rota sem regra própria | Varredura local das 63 operações do OpenAPI com token `CUSTOMER`: só as 5 previstas e o login passam pela autorização; as outras 57 respondem `403`. Sem token, só o login | Resolvido; negar por padrão fica como evolução |
| Exposição de dados | `404` de linha errada confirmava a existência de Estimate alheio | Mesma exceção, na mesma linha; corpos comparados em teste | Resolvido (CP3) |
| Resposta da decisão | Devolve ao dono a Service Order completa, com IDs internos de técnico e reserva (pré-existente) | Só o dono recebe; sem dado de terceiros além de UUIDs | Aceito (baixo) |
| Diferença de tempo | Recurso alheio e inexistente podem variar em milissegundos | IDs são UUIDs aleatórios, inviáveis de enumerar | Aceito (baixo) |
| Segredos e logs | Nenhum novo | Senhas das contas de teste do Postman são geradas a cada execução | Resolvido (CP4) |
| SQL, persistência e migrations | Nenhuma mudança de schema ou consulta | — | N/A |
| Dependências novas | Nenhuma | — | N/A |
| Abuso dos endpoints | Troca de ID, decisão alheia e conta sem vínculo | Testes HTTP e pasta `Customer ownership` | Resolvido (CP3, CP4) |

Nenhum achado crítico ou alto em aberto. Confirmado na AWS em 2026-12-26 (CP6).

## Evidências de verificação

Preenchidas ao fim de cada checkpoint, com comandos e saídas resumidas.

### CP1 (2026-12-18)

- **Antes da correção:** `catalogServiceWritesRejectOtherRolesAndLeaveTheServiceUnchanged` falhou com
  `expected:<403> but was:<201>` já na criação. Renomear, alterar preço e arquivar não chegaram a ser exercitados nessa
  execução; `200` e `204` em preço e arquivamento tinham sido provados na revisão da `customer-cpf-authentication`.
- **Depois:** `./mvnw verify` com 965 testes, 0 falhas; cobertura de linhas de 95,36%.

### CP2 (2026-12-18)

- `AccessScopeTest` (5), `AccessScopeResolverTest` (11) e `ModuleStructureTest` (2) verdes: a dependência
  `servicelifecycle` → `identity` não criou ciclo.
- Teste e código foram escritos juntos, sem execução vermelha. Em troca, dois defeitos foram plantados e desfeitos:
  cliente sem vínculo liberado (2 testes falharam) e papel desconhecido liberado (1 teste falhou).
- `./mvnw verify`: 981 testes, 0 falhas; 95,38% de linhas, com as duas classes novas em 100% (linhas e desvios).

### CP3 (2026-12-18)

- **Antes da correção:** `CustomerOwnershipTest` com 4 de 6 testes vermelhos. Outro cliente recebia `200` ao ver o
  status, ver o Estimate e **decidi-lo**. Com uma linha errada, o `404` dizia `ServiceExecution ... is not part of
  estimate ...`, o que confirmava a existência do Estimate alheio.
- **Assinatura obrigatória (D2):** as chamadas antigas, sem `AccessScope`, deixaram de compilar.
- **Depois:** `./mvnw verify` com 994 testes, 0 falhas; cobertura de linhas de 95,38%.

### CP4 (2026-12-18)

- Aplicação real no Docker Compose, com MySQL 8.4 e imagem reconstruída. Os 28 passos do `E2E_STEPS` rodaram pelo
  Newman, um a um e na mesma ordem (o `make` não existe no Windows usado): todos verdes.
- Pasta `Customer ownership`: 11 requests, 20 de 20 asserções; repetida no mesmo banco com o mesmo resultado.
- `Decide estimate lines` respondeu `200` logo depois: a decisão do outro cliente não teve efeito.
- O primeiro `docker compose up` falhou porque o MySQL estava se atualizando de 8.4.11 para 8.4.13 e passou do limite
  do healthcheck. Repetir o comando resolveu.

### CP5 (2026-12-18)

- `./mvnw clean verify`: 994 testes, 0 falhas; cobertura de linhas de 95,38%.
- Varredura das 63 operações do OpenAPI contra a aplicação local, com token `CUSTOMER` e sem token: resultado na tabela
  acima.
- Links relativos dos documentos alterados conferidos, sem quebra.

### CP6 (2026-12-26, Learner Lab)

Pelo API Gateway, com dois clientes de CPF gerado e tokens emitidos pela Lambda:

- Login por CPF dos dois clientes: `200`.
- A lê a própria OS e o próprio orçamento, e B lê o próprio orçamento: `200`.
- A na OS e no orçamento de B, B na OS de A, e A decidindo o orçamento de B: `404`.
- `CUSTOMER` listando clientes ou alterando o preço do catálogo: `403`. O preço continuou o mesmo.

Falta a conferência dos critérios de aceite das duas features pelo Santiago, que decide o status `Implemented`.

## Rollback ou recuperação

Reverter os commits e refazer o deploy. Não há migration nem dado a desfazer. Reverter o CP1 ou o CP3 reabre o achado de
segurança correspondente.

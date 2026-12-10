# RFC-004: autenticação de cliente por CPF (Lambda + API Gateway)

**Status:** Draft — requer validação humana
**Data:** 2026-12-09
**Autor:** Santiago Silvestre (redação assistida)
**Natureza:** RFC de discovery; não autoriza implementação. A mudança no módulo `identity` e a Lambda passam pelo
gate SDD (functional-spec → technical-spec → implementation-plan) no passo 4.

## Objetivo

A fase 3 exige uma função serverless que:

1. recebe o CPF do cliente;
2. valida o CPF;
3. consulta se o cliente existe e está ativo;
4. devolve um JWT que a aplicação aceita.

Tudo isso passa por um API Gateway. Esta RFC compara as formas de encaixar isso no `identity` existente
([ADR-003](../adr/ADR-003-authentication-strategy.md): Spring Security + JWT HS256 com jjwt) e recomenda um caminho.

## Estado atual (checado no código em 2026-12-09)

- `JwtTokenIssuer` emite HS256 com `sub` = ID do `UserAccount`, as claims `role` e `linkedDomainId`, e validade de
  1 h. O segredo vem de `app.security.jwt.secret`.
- `JwtAuthenticationFilter` aceita qualquer token assinado com esse segredo cujo `sub` seja um UUID e cujo `role`
  exista no enum `Role`. O *principal* vira o `sub`.
- O principal (`@AuthenticationPrincipal UUID userAccountId`) só é usado em `PurchaseOrderController` (fechar e
  receber pedido de compra), que é restrito a `MANAGER`/`ADMIN`.
- O papel `CUSTOMER` hoje só acessa `GET /api/service-orders/*/status`, `GET /api/estimates/**` e
  `POST /api/estimates/*/decisions`. **Não há checagem de posse**: um `CUSTOMER` pode ler ou decidir o orçamento de
  qualquer cliente (ver "Riscos").
- `Customer` guarda o CPF/CNPJ só com dígitos em `customers.document`, tem `active` e `findActiveByTaxId` no
  repositório.
- Para obter um token hoje, o cliente precisa de um `UserAccount` (usuário e senha) com `role = CUSTOMER` e
  `linkedDomainId` = ID do cliente.

## Questão 1: de onde vem a identidade do token?

### Opção 1A: a Lambda procura o `UserAccount` vinculado ao cliente

A Lambda acha o cliente pelo CPF e depois o `UserAccount` com `linked_domain_id` = ID do cliente, e emite o token
com `sub` = ID da conta. A app não muda.

- ✅ Zero mudança na app.
- ❌ Todo cliente precisa de uma conta criada antes por um ADMIN, só para poder logar com CPF. Isso contradiz a ideia
  de "entrar só com o CPF".
- ❌ A Lambda passa a ler duas tabelas de dois contextos (`registration` e `identity`).

### Opção 1B: token de cliente sem `UserAccount` ✅ recomendada

A Lambda emite o token com `sub` = ID do `Customer`, `role = CUSTOMER`, `linkedDomainId` = ID do `Customer` e um
emissor próprio (`iss = workshop-customer-auth`). A app passa a reconhecer dois emissores:

- **app** (login por usuário e senha, como hoje): `sub` = ID do `UserAccount`;
- **Lambda** (login por CPF): `sub` = ID do `Customer`, aceito **somente** com `role = CUSTOMER`.

- ✅ Cliente cadastrado e ativo já consegue entrar; não precisa de conta.
- ✅ A mudança na app é pequena e localizada no `identity` (filtro + parser). Hoje nenhum endpoint de `CUSTOMER` usa
  o principal.
- ❌ O principal passa a ter dois significados, conforme o emissor. Mitigação: a technical-spec define um tipo
  explícito para o principal autenticado, e o `@AuthenticationPrincipal UUID userAccountId` atual continua restrito a
  papéis internos.

## Questão 2: quem valida o token?

### Opção 2a: o Gateway só roteia e a app valida (HS256) ✅ recomendada (ponto de partida decidido em 2026-12-08)

O HTTP API encaminha a requisição com o header `Authorization`, e o `JwtAuthenticationFilter` valida como hoje.

- ✅ Reaproveita a validação existente; nenhuma peça nova.
- ❌ Requisições com token inválido ainda chegam à app e consomem recurso dela.

### Opção 2b: Lambda Authorizer

O Gateway chama uma segunda Lambda para validar o token antes de rotear (o resultado pode ficar em cache por alguns
minutos).

- ✅ Barra tráfego inválido na borda.
- ❌ Mais uma função e mais latência na primeira chamada. A app continuaria validando de qualquer forma (defesa em
  profundidade), então a regra ficaria duplicada.

### Opção 2c: RS256 + JWKS com o autorizador JWT nativo do HTTP API

O HTTP API tem um autorizador JWT pronto, mas ele só valida tokens com **chave pública** publicada num endereço JWKS.
Exigiria trocar o HS256 (segredo compartilhado) por RS256 (par de chaves), publicar o JWKS e mudar a app.

- ✅ É o padrão "certo" para vários emissores: só quem tem a chave privada emite, e qualquer um valida com a pública.
- ❌ É a maior mudança das três e cria uma peça nova a hospedar (o JWKS). Fica registrada como **evolução** caso o
  sistema ganhe mais emissores.

## Questão 3: como a Lambda alcança os dados do cliente?

### Opção 3A: lê `customers` direto no RDS

Simples, mas acopla a Lambda ao esquema interno do módulo `registration`: renomear uma coluna quebraria o login sem
nenhum teste da app perceber.

### Opção 3B: lê uma *view* dedicada, com usuário MySQL somente-leitura ✅ recomendada

Uma migration Flyway da app cria uma view só com o necessário (ID, documento, ativo) e um usuário MySQL com `SELECT`
apenas nessa view. A view vira um **contrato explícito** entre a app e a Lambda, versionado junto com o esquema.

- ✅ Menor privilégio: a Lambda não lê nome, e-mail nem telefone.
- ✅ Mudança de esquema da app que quebre a view falha na própria migration.
- ❌ O usuário MySQL precisa ser criado por migration ou script de bootstrap. A technical-spec decide como, sem
  colocar senha em migration versionada.

### Opção 3C: a Lambda chama um endpoint interno da app

Mantém o banco 100% da app, mas a Lambda vira um proxy que depende da app no ar, e o enunciado pede que a função
consulte o cliente. Descartada.

## Questão 4: um segredo HS256 para todos ou um por emissor?

Com um segredo único, quem tiver acesso a ele (a Lambda, por exemplo) consegue emitir token de **qualquer** papel,
inclusive `ADMIN`. A recomendação é usar **um segredo por emissor**: a app aceita o segredo da Lambda apenas para
tokens `CUSTOMER` do emissor `workshop-customer-auth`. Assim, um vazamento do segredo da Lambda fica limitado ao
papel de cliente.

## Fluxo recomendado

1. `POST /auth/customer` chega ao HTTP API com `{ "cpf": "..." }`.
2. O Gateway invoca a Lambda (resource-based policy autorizando o Gateway).
3. A Lambda valida o formato e os dígitos verificadores do CPF; se inválido, responde 400 sem consultar o banco.
4. A Lambda consulta a view no RDS (subnet privada) com o usuário somente-leitura.
5. Se o cliente não existe ou está inativo, responde **401 com a mesma mensagem** nos dois casos, para não revelar
   quais CPFs estão cadastrados.
6. Se está ativo, emite o JWT HS256 (`iss = workshop-customer-auth`, `sub` = ID do cliente, `role = CUSTOMER`, validade
   curta) com o segredo próprio lido do SSM, e responde 200.
7. O cliente chama a app pelo mesmo Gateway (`/api/...`, via VPC Link) com `Authorization: Bearer <token>`, e o
   `JwtAuthenticationFilter` valida.

## Riscos e mitigações

| Risco | Severidade | Mitigação |
|---|---|---|
| **Login só por CPF, sem senha:** CPF não é segredo (aparece em nota fiscal, cadastro etc.); quem souber o CPF entra como o cliente | Alta | Token curto (ex.: 15 min) e só papel `CUSTOMER`; *throttling* no Gateway; resposta 401 idêntica para "não existe" e "inativo"; registrar como **limitação aceita pelo enunciado**, com evolução sugerida (código de uso único por e-mail/SMS) |
| **`CUSTOMER` sem checagem de posse** (pré-existente): qualquer cliente lê ou decide orçamento de outro | Alta (agravada pelo login por CPF) | Fora do escopo desta RFC, mas **deve** ser tratada antes da entrega: checar `linkedDomainId` contra o dono da OS/orçamento. Abrir item no backlog/spec do passo 4 |
| Enumeração de CPFs por força bruta | Média | Throttling por rota no HTTP API; mesma resposta para não encontrado/inativo; log sem o CPF completo |
| Vazamento do segredo de assinatura | Alta | Um segredo por emissor (Questão 4); segredos no SSM `SecureString` e em Secret do K8s, nunca no repositório nem em log |
| CPF em log | Média | Logar apenas os últimos dígitos ou um hash; nunca o corpo da requisição |
| Cliente PJ (CNPJ) não consegue entrar | Baixa | O enunciado fala em CPF; CNPJ fica como exclusão explícita na functional-spec |

## Decisões pendentes (para o Santiago)

1. Aprovar **1B** (token de cliente sem `UserAccount`, com emissor próprio).
2. Confirmar **2a** (Gateway roteia, app valida), com 2b/2c registradas como alternativas.
3. Aprovar **3B** (view + usuário somente-leitura).
4. Aprovar **um segredo por emissor** (Questão 4).
5. Linguagem da Lambda: **Python 3.12** (testado no lab, inicia rápido, pacote pequeno) ou Java 21 (mesma linguagem da
   app, inicialização mais lenta). Recomendação: Python.
6. Validade do token de cliente (sugestão: 15 min) e se a checagem de posse do `CUSTOMER` entra no passo 4.

## Referências

- [ADR-003](../adr/ADR-003-authentication-strategy.md): estratégia de autenticação (HS256).
- [ADR-009](../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md): API Gateway e padrão de comunicação.
- [RFC-003](RFC-003-nuvem-e-limitacoes-do-learner-lab.md): restrições do lab (L2–L8).
- HTTP API JWT authorizers: https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-jwt-authorizer.html
- Lambda authorizers: https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-lambda-authorizer.html

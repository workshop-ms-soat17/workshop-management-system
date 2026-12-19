# RFC 004: Autenticação de cliente por CPF (Lambda + API Gateway)

**Status:** Accepted  
**Date:** 2026-12-09  
**Author:** Santiago Silvestre (redação assistida)  
**Approved by:** Santiago Silvestre, 2026-12-11  
**Affected areas:** `identity`, `registration` (leitura de `Customer`), Lambda de CPF, API Gateway, RDS  
**Related decisions:** ADR-003, ADR-009, RFC-003

---

> **Natureza:** RFC de discovery; não autoriza implementação. A mudança no módulo `identity` e a Lambda passam pelo
> gate SDD (functional-spec → technical-spec → implementation-plan) no passo 4.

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

## Questão 5: em que linguagem escrever a Lambda?

A função é pequena: validar o CPF (dígitos verificadores), fazer um `SELECT` numa view do MySQL, assinar um JWT
HS256 e ler um parâmetro do SSM. Qualquer linguagem resolve isso. A escolha é decidida por estes critérios:

1. **Cold start:** quando a Lambda fica ociosa, a AWS desliga o ambiente dela; a próxima chamada precisa criar um
   ambiente novo e carregar a linguagem antes de executar. Em uma rota de **login**, esse atraso aparece direto
   para o usuário.
2. **Suporte no Lambda e no lab:** runtime gerenciado pela AWS (a AWS mantém a linguagem atualizada) x runtime
   próprio (`provided.al2023`, em que entregamos um binário executável).
3. **Empacotamento e pipeline:** o que o CI precisa compilar e o tamanho do pacote enviado.
4. **Conhecimento do grupo** e custo de introduzir mais um ecossistema no projeto.

| Linguagem | Runtime no Lambda | Cold start típico | Pacote e build | Avaliação |
|---|---|---|---|---|
| **Python 3.12** | Gerenciado | Baixo (centenas de ms) | Código + 2 libs (driver MySQL, JWT) num `.zip`; sem compilação | ✅ **recomendada**: único runtime já testado no lab (L3), menor pipeline |
| **Go** | Próprio (`provided.al2023`); o runtime `go1.x` foi descontinuado | Muito baixo (binário nativo) | Um binário estático compilado no CI | Alternativa forte: mais rápido e tipado, mas exige compilar para Linux e não foi testado no lab |
| **Java 21** | Gerenciado | Alto (JVM: tipicamente 1 s ou mais sem otimização) | JAR com dependências, dezenas de MB | Mesma linguagem da app, mas o cold start pesa em login; otimizar exige SnapStart, não testado no lab |
| **Kotlin** | Gerenciado (roda no runtime Java) | Igual ao Java | Igual ao Java, mais o compilador Kotlin | Mesmo custo do Java sem o benefício de ser a linguagem que o grupo já usa |
| **C# (.NET 8)** | Gerenciado | Médio (menor com Native AOT) | Projeto .NET publicado | Bom runtime, mas adiciona um terceiro ecossistema que ninguém usa no projeto |

**Por que Python, e não as outras:**

- **Java/Kotlin** reaproveitariam o conhecimento do grupo, mas não reaproveitam código, porque a Lambda fica em
  repositório próprio e não importa classes da app. Sobra só o custo: cold start alto numa rota de login e pacote
  grande.
- **C#** não traz nenhuma vantagem específica para este problema e obriga o grupo a aprender um ecossistema novo.
- **Go** é a alternativa tecnicamente mais próxima: cold start ainda menor e tipagem estática. Perde para Python
  porque exige runtime próprio e etapa de compilação no CI, e porque não foi validado no Learner Lab. Fica
  registrado como evolução, se a latência do login virar problema.
- **Python** foi o único runtime exercitado no lab (passo 1a: criar, executar, logar e rodar dentro da VPC), tem
  cold start baixo, não precisa de compilação e tem bibliotecas maduras (`PyJWT` e um driver MySQL) para as três
  tarefas da função.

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
| **`CUSTOMER` sem checagem de posse** (pré-existente): qualquer cliente lê ou decide orçamento de outro | Alta (agravada pelo login por CPF) | Fora do escopo desta RFC, mas **deve** ser tratada antes da entrega: checar `linkedDomainId` contra o dono da OS/orçamento. Abrir item no backlog/spec do passo 4. **Tratado em 2026-12-18** na feature [`customer-ownership-check`](../features/identity/customer-ownership-check/technical-spec.md) |
| Enumeração de CPFs por força bruta | Média | Throttling por rota no HTTP API; mesma resposta para não encontrado/inativo; log sem o CPF completo |
| Vazamento do segredo de assinatura | Alta | Um segredo por emissor (Questão 4); segredos no SSM `SecureString` e em Secret do K8s, nunca no repositório nem em log |
| CPF em log | Média | Logar apenas os últimos dígitos ou um hash; nunca o corpo da requisição |
| Cliente PJ (CNPJ) não consegue entrar | Baixa | O enunciado fala em CPF; CNPJ fica como exclusão explícita na functional-spec |

## Decisões (aprovadas por Santiago Silvestre em 2026-12-11)

1. **Identidade do token: 1B.** Token de cliente sem `UserAccount`, com `sub` = ID do `Customer`, `role = CUSTOMER` e
   emissor próprio `workshop-customer-auth`. Cliente cadastrado e ativo entra só com o CPF, sem conta criada por um
   ADMIN (1A contradiz o "entrar só com o CPF").
2. **Validação do token: 2a.** O HTTP API só roteia e a app valida o HS256, reaproveitando o `JwtAuthenticationFilter`.
   2b (Lambda Authorizer) duplicaria a regra; 2c (RS256 + JWKS) fica como evolução se surgirem mais emissores.
3. **Acesso aos dados: 3B.** View dedicada (ID, documento, ativo), criada por migration Flyway, lida por um usuário
   MySQL somente-leitura. Menor privilégio e contrato explícito entre app e Lambda; 3A acoplaria a Lambda ao esquema
   interno e 3C dependeria da app no ar.
4. **Segredos: um por emissor.** A app aceita o segredo da Lambda apenas para tokens `CUSTOMER` do emissor
   `workshop-customer-auth`; um vazamento fica limitado ao papel de cliente. Segredo da Lambda no SSM `SecureString`
   ([RFC-003](RFC-003-nuvem-e-limitacoes-do-learner-lab.md), decisão 2).
5. **Linguagem: Python 3.12.** Cold start baixo numa rota de login, sem compilação no CI e único runtime validado no
   lab. Go fica registrado como alternativa; Java/Kotlin e C# descartados pelos motivos da Questão 5.
6. **Validade e posse:** token de cliente com validade de **15 minutos**. A **checagem de posse** do `CUSTOMER`
   (comparar `linkedDomainId` com o dono da OS/orçamento) entra no escopo do passo 4.

## Consequências

- O passo 4 abre specs SDD para: (a) a mudança no `identity` (segundo emissor, segredo próprio, tipo explícito do
  principal autenticado); (b) a view e o usuário somente-leitura, sem senha em migration versionada; (c) a Lambda em
  Python no repositório próprio; (d) a checagem de posse do `CUSTOMER`. Nenhuma implementação começa antes da
  aprovação dessas specs.
- O endpoint `POST /auth/customer` passa a fazer parte do contrato público via API Gateway (ADR-009), com resposta
  401 idêntica para cliente inexistente ou inativo e *throttling* na rota.
- O login só por CPF continua sendo uma **limitação aceita pelo enunciado**; a evolução sugerida (código de uso único
  por e-mail/SMS) fica registrada nos riscos.
- Clientes PJ (CNPJ) ficam fora do escopo e são exclusão explícita na functional-spec.

## Referências

- [ADR-003](../adr/ADR-003-authentication-strategy.md): estratégia de autenticação (HS256).
- [ADR-009](../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md): API Gateway e padrão de comunicação.
- [RFC-003](RFC-003-nuvem-e-limitacoes-do-learner-lab.md): restrições do lab (L2–L8).
- HTTP API JWT authorizers: https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-jwt-authorizer.html
- Lambda authorizers: https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-lambda-authorizer.html

---

**Last Updated:** 2026-12-11  
**Status:** Accepted (aprovada em 2026-12-11; antes Draft. Questão 5, linguagem da Lambda, acrescentada no mesmo
dia, antes da aprovação)

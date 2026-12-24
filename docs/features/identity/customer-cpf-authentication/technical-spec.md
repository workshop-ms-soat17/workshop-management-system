# Especificação Técnica: Autenticação de cliente por CPF

| Campo | Valor |
|---|---|
| Feature | `customer-cpf-authentication` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-24 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-14; alteração dos logs da Lambda em 2026-12-24 |
| Especificação funcional | `./functional-spec.md` (Approved, Santiago Silvestre, 2026-12-14) |

## Contexto e desenho

### Estado atual (conferido no código em 2026-12-14)

- `JwtTokenIssuer` (`identity.auth.infrastructure.security`) emite e valida HS256 com um único segredo
  (`app.security.jwt.secret`). Claims: `sub` = ID do `UserAccount`, `role`, `linkedDomainId`, `iat`, `exp` (1 h). Não
  há `iss` nem `kid`.
- `JwtAuthenticationFilter` põe como *principal* um `UUID` (o `sub`). O único consumidor do principal é
  `PurchaseOrderController` (`@AuthenticationPrincipal UUID userAccountId`), em rotas `MANAGER`/`ADMIN`.
- `SecurityConfig`: o `CUSTOMER` acessa `GET /api/service-orders/*/status` (qualquer autenticado),
  `GET /api/estimates/**` e `POST /api/estimates/*/decisions`.
- `customers`: `id BINARY(16)`, `document` (só dígitos, `UNIQUE uk_customers_document`), `active BOOLEAN`.
- Testes usam H2 em modo MySQL; não há Testcontainers.
- `workshop-infra-db`: a app conecta como **usuário master** do RDS (senha `random_password`, Secret `workshop-db`). O
  RDS está em subnet privada: o runner do GitHub **não alcança** o banco, então o Terraform não cria usuários MySQL.
  Outputs atuais: `namespace`, `db_url`, `db_instance_identifier` (sem host, porta nem security group).
- `workshop-infra-k8s`: VPC com subnets privadas e **NAT Gateway**; outputs `vpc_id`, `private_subnet_ids` etc. Ainda
  não existe HTTP API.
- `workshop-auth-lambda`: só README e `dev`.

### Repositórios afetados

| Repositório | Mudança |
|---|---|
| `workshop-management-system` (app) | Segundo emissor aceito no `identity`; principal explícito; view `customer_auth_view` (Flyway); criação do usuário somente-leitura (D3); segredo novo no `cd-aws.yml`; Postman/manual. |
| `workshop-infra-k8s` | Esqueleto do HTTP API (D1): API + stage `$default` com throttling; outputs. |
| `workshop-infra-db` | Senha do usuário somente-leitura (`random_password`) no Secret da app e no SSM; outputs de conexão e do SG do RDS; guarda de destroy (D7). |
| `workshop-auth-lambda` | Código Python, testes, Terraform (função na VPC, SG, regra no SG do RDS, rota/integração/permissão no HTTP API) e pipeline. |

Dependências acíclicas, sempre via `terraform_remote_state` (ADR-010): `infra-k8s` ← `infra-db` ← `auth-lambda`.
Ordem de subida: `infra-k8s` → `infra-db` → `CD AWS` (app, cria a view e o usuário) → `auth-lambda`. Destroy na
ordem inversa: `auth-lambda` → `infra-db` → `infra-k8s`.

### Fronteiras de módulo (app)

Tudo dentro do módulo `identity`; `registration` não muda. A view é um contrato **de banco** com a Lambda (RFC-004,
3B): a app não ganha dependência nova entre módulos. O principal novo fica no pacote raiz `identity` (API pública do
módulo); `PurchaseOrderController` o lê por expressão, sem importar o tipo (ver "Interfaces").

### Decisões desta spec

D1–D4 tinham opções; o Santiago aprovou as recomendações (opção (a) de cada uma) em 2026-12-14.

| # | Decisão | Opções | Escolha |
|---|---|---|---|
| D1 | Como a rota chega ao Gateway antes do passo 5 | **(a)** antecipar só o esqueleto do HTTP API no `infra-k8s` (API + stage + throttling); o passo 5 acrescenta VPC Link, NLB e `/api`. (b) testar só com `aws lambda invoke` e ligar a rota no passo 5 (o repositório da Lambda seria tocado de novo; throttling sem prova). (c) juntar a infra dos passos 4 e 5. | **(a)**: pequeno, cumpre a ADR-010 (HTTP API nasce no `infra-k8s`) e permite provar a rota e o throttling agora |
| D2 | Onde fica o segredo do emissor `workshop-customer-auth` | **(a)** secret `CUSTOMER_AUTH_JWT_SECRET` no environment `hml` da app **e** da Lambda (mesmo valor, gerado uma vez pelo Santiago); a pipeline da Lambda grava no SSM pela CLI (fora do state); o `cd-aws.yml` grava no Secret do K8s. (b) secret da Organization (uma cópia, mas visível aos 4 repositórios e a qualquer job, sem a proteção do environment). (c) `random_password` no Terraform da Lambda e a app lê do SSM no deploy (acopla a ordem app ↔ Lambda e põe o segredo no state). | **(a)**: segue o padrão do `APP_SECURITY_JWT_SECRET`, protegido pelo environment; custo: rotação em 2 lugares, documentada |
| D3 | Quem cria o usuário MySQL somente-leitura | **(a)** a app, num *callback* Java do Flyway que roda depois das migrations, só quando a senha do leitor está configurada: `CREATE USER IF NOT EXISTS`, `ALTER USER ... IDENTIFIED BY`, `GRANT SELECT` só na view. Senha gerada pelo `infra-db`. (b) passo do `cd-aws.yml` com um pod `mysql` temporário (`kubectl run`). (c) migration versionada com placeholder (senha muda o checksum; frágil). | **(a)**: única peça com rota de rede **e** permissão (master) no momento certo; testável; idempotente a cada deploy; nada de senha em arquivo versionado |
| D4 | Como a app escolhe o segredo ao validar | **(a)** cabeçalho `kid` no token da Lambda (`workshop-customer-auth`); um *key locator* do jjwt escolhe a chave antes de verificar; sem `kid` = chave da app (compatível com os tokens atuais). (b) tentar a chave da app e, se a assinatura falhar, a da Lambda. | **(a)**: uma verificação só, escolha explícita, padrão do JWT |
| D5 | Validade e dados do token da Lambda | `exp` = `iat` + 900 s; claims `iss`, `sub` (ID do `Customer`), `role = CUSTOMER`, `iat`, `exp`; cabeçalho `alg = HS256`, `kid` | — (RFC-004) |
| D6 | Formato da resposta da Lambda | sucesso no mesmo formato do `POST /api/auth/login` (`token`, `role`, `expiresAt`); erro no formato `ErrorResponse` (`code`, `message`) | — |
| D7 | Guardas de ordem (como D7/D8 da `terraform-pipeline-delivery`) | `auth-lambda` `apply`/`plan` exige o state do `infra-db` com outputs; `infra-db` `destroy` recusa enquanto o state da Lambda tiver recursos | — |
| D8 | Empacotamento | dependências **puro Python** (`PyMySQL`, `PyJWT`) instaladas com `pip --target` no CI, zip gerado pelo workflow; `boto3` do próprio runtime (não vai no zip) | — |

## Interfaces e fluxo de dados

### Rota de identificação (HTTP API → Lambda)

`POST /auth/customer`, sem autenticação, `Content-Type: application/json`.

| Situação | Status | Corpo |
|---|---|---|
| CPF válido de cliente ativo | `200` | `{"token": "<jwt>", "role": "CUSTOMER", "expiresAt": "2026-12-15T12:15:00Z"}` |
| Corpo não-JSON, sem `cpf`, vazio, formato ou dígitos inválidos, CNPJ | `400` | `{"code": "INVALID_CPF", "message": "Informe um CPF válido."}` |
| CPF válido sem cadastro **ou** cliente inativo | `401` | `{"code": "CUSTOMER_AUTHENTICATION_FAILED", "message": "Não foi possível autenticar o cliente."}` |
| Banco ou SSM indisponível, erro inesperado | `503` | `{"code": "AUTHENTICATION_UNAVAILABLE", "message": "Autenticação indisponível. Tente novamente."}` |
| Limite do Gateway excedido | `429` | corpo padrão do API Gateway (`{"message":"Too Many Requests"}`), fora do controle da Lambda |
| Método diferente de `POST` | `404` | corpo padrão do API Gateway (rota inexistente) |

Entrada: `{"cpf": "123.456.789-09"}` ou `{"cpf": "12345678909"}`, mesmas formas do `TaxId`. O `401` é idêntico nos dois
casos (mesmo corpo, mesmo tempo aproximado: a consulta acontece nos dois).

### Contrato do token (fonte única para a Lambda e a app)

| Parte | Campo | Valor |
|---|---|---|
| Cabeçalho | `alg` | `HS256` |
| Cabeçalho | `kid` | `workshop-customer-auth` |
| Claim | `iss` | `workshop-customer-auth` |
| Claim | `sub` | ID do `Customer` (UUID em texto) |
| Claim | `role` | `CUSTOMER` |
| Claim | `iat` / `exp` | segundos Unix; `exp - iat = 900` |

### Mudanças na app (`identity`)

- **Configuração:** `app.security.customer-auth.jwt-secret=${APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET:<valor local>}`.
  Validação na subida: mínimo de 32 bytes e **diferente** de `app.security.jwt.secret`; senão a app não sobe.
  `src/test/resources/application.properties` ganha um valor só de teste.
- **`JwtTokenIssuer.parse`** passa a usar um *key locator* (D4):
  - sem `kid` → chave da app, regras atuais (tokens existentes continuam válidos);
  - `kid = workshop-customer-auth` → chave da Lambda; depois de verificar, exige `iss = workshop-customer-auth` e
    `role = CUSTOMER`; senão `InvalidTokenException`;
  - qualquer outro `kid` → `InvalidTokenException`.
  - A emissão (`issue`) não muda.
- **`TokenClaims`** vira `TokenClaims(UUID subjectId, SubjectType subjectType, Role role, UUID linkedDomainId,
  Instant expiresAt)`, com `SubjectType { USER_ACCOUNT, CUSTOMER }`. No token da Lambda, `linkedDomainId = sub` (o
  ID do cliente), igual ao que o token de um `UserAccount` `CUSTOMER` já carrega; assim a futura
  `customer-ownership-check` compara sempre `linkedDomainId`.
- **Principal explícito:** `AuthenticatedPrincipal(UUID subjectId, SubjectType subjectType, Role role, UUID
  linkedDomainId)` no pacote raiz `identity`. `JwtAuthenticationFilter` passa a usá-lo como principal.
  `PurchaseOrderController` troca para `@AuthenticationPrincipal(expression = "subjectId") UUID userAccountId`, sem
  importar o tipo (rotas só `MANAGER`/`ADMIN`, então `subjectId` é sempre um `UserAccount`).
- **`SecurityConfig`:** sem mudança de regras.
- **Tradução de falhas:** token inválido continua resultando em `401` pelo `ApiAuthenticationEntryPoint`; nenhum
  código de erro novo na app.

### Lambda (`workshop-auth-lambda`)

```
src/auth/handler.py      # entrada do API Gateway (payload 2.0) → resposta HTTP
src/auth/cpf.py          # normalização e dígitos verificadores (sem I/O)
src/auth/token.py        # monta o JWT conforme o contrato
src/auth/repository.py   # SELECT id, active FROM customer_auth_view WHERE document = %s (PyMySQL, parametrizado)
src/auth/config.py       # lê variáveis de ambiente e os 2 parâmetros SSM no cold start (cache em memória)
tests/                   # pytest
terraform/               # função, SG, regra no SG do RDS, rota/integração/permissão, log group
.github/workflows/       # static (ruff + pytest + fmt/validate) → plan → apply/destroy, como os repos de infra
```

- Runtime `python3.12`, arquitetura `x86_64`, 256 MB, timeout 10 s, role `LabRole` (o lab não deixa criar role; L2
  da RFC-003).
- Variáveis de ambiente (sem segredos): `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `JWT_SECRET_PARAMETER`,
  `DB_PASSWORD_PARAMETER`, `TOKEN_TTL_SECONDS=900`. O emissor `workshop-customer-auth` é constante no código
  (ajuste aceito por Santiago em 2026-12-17; previa a variável `TOKEN_ISSUER`, ver CP6 do plano).
- Rede: subnets privadas do `infra-k8s`; SG próprio com saída só para 3306 (SG do RDS) e 443 (SSM via NAT).
- Conexão MySQL com TLS (`ssl` exigido, como o `sslMode=REQUIRED` da app), reaproveitada entre invocações.
- O ID vem como `BINARY(16)` e é convertido para UUID em texto com a mesma ordem de bytes que o Hibernate grava
  (conferido por teste com um ID conhecido).

### HTTP API (`workshop-infra-k8s`, D1)

`aws_apigatewayv2_api` `workshop-hml` (protocolo HTTP) + stage `$default` com `auto_deploy` e
`default_route_settings` de throttling (proposta: `burst = 10`, `rate = 5` req/s). Outputs: `http_api_id`,
`http_api_execution_arn`, `http_api_endpoint`. A Lambda acrescenta a integração `AWS_PROXY` (payload 2.0), a rota
`POST /auth/customer` e a `aws_lambda_permission` restrita ao `execution_arn` da API.

Limitação registrada: o throttling do HTTP API vale para **a rota inteira**, não por IP (o HTTP API não aceita WAF).
Ele freia força bruta, mas um abuso também atrasa clientes legítimos. Evolução: REST API + WAF ou limite por IP.

## Persistência e dados de bootstrap

- **Migration nova (app):** `V<timestamp UTC>__create_customer_auth_view.sql`:
  `CREATE VIEW customer_auth_view AS SELECT id, document, active FROM customers;`. Classificação: **nenhum seed**
  (só esquema). Compatível com H2 em modo MySQL (startup dos testes cobre).
- **Usuário `customer_auth_reader` (D3):** criado pelo callback Flyway `afterMigrate` da app, só se
  `app.customer-auth.db-reader.password` estiver preenchida **e** o banco for MySQL (testes com H2 e ambiente local
  sem a variável pulam o passo). Comandos idempotentes:
  `CREATE USER IF NOT EXISTS 'customer_auth_reader'@'%' IDENTIFIED BY ?`, `ALTER USER ... IDENTIFIED BY ?` (rotação),
  `GRANT SELECT ON <schema>.customer_auth_view TO 'customer_auth_reader'@'%'`. Classificação: **nenhum seed**
  (configuração operacional; não insere dados).
- **Senha do leitor:** `random_password` no `infra-db` (24 caracteres, sem especiais, como a do master), publicada
  em (1) chave nova `APP_CUSTOMER_AUTH_DB_READER_PASSWORD` no Secret `workshop-db` e (2) parâmetro SSM `SecureString`
  `/workshop/hml/customer-auth/db-reader-password`. A senha também fica no state (S3 privado, criptografado), como a
  do master já fica.
- **Segredo do emissor:** parâmetro SSM `SecureString` `/workshop/hml/customer-auth/jwt-secret`, gravado pela
  pipeline da Lambda (`put-parameter --overwrite`, fora do state; D2).
- **Fixtures de teste:** CPFs **gerados** válidos (não reais) nos testes Python e Java; nenhum seed de demonstração
  novo. Para o teste manual, o cliente é cadastrado pela API (`docs/api/manual-testing.md`).

## Segurança e operação

- **Menor privilégio no banco:** o leitor só tem `SELECT` na view (ID, documento, ativo). Tentativa de `INSERT` ou de
  ler `customers` é negada pelo MySQL (prova no ensaio do lab).
- **Segredos:** nenhum valor em repositório, variável de ambiente da Lambda, log ou output de Terraform sem
  `sensitive`. Segredo do emissor e senha do leitor só em SSM `SecureString`, Secret do K8s e environment `hml`.
  Rotação do emissor: trocar o secret nos 2 environments e re-rodar as 2 pipelines; todos os tokens de cliente caem
  na hora.
- **Escopo do vazamento:** com o segredo da Lambda só se forja `CUSTOMER` (a app recusa outro papel desse `kid`).
- **Logs:** a Lambda registra resultado (`success`, `invalid_cpf`, `not_authenticated`, `unavailable`) e o
  `requestId`. A [especificação de observabilidade](../../platform/observability/technical-spec.md)
  substitui o sufixo de CPF por identificadores de correlação do Gateway e do X-Ray, mantendo CPF,
  corpo, token e senhas fora dos logs. A app não passa a
  logar tokens.
- **SQL:** consulta parametrizada (PyMySQL); o CPF chega normalizado só com dígitos.
- **Erros:** mensagens fixas, sem stack trace, nome de tabela, host ou detalhe de exceção.
- **Logs públicos do GitHub:** a pipeline da Lambda mascara o número da conta como os repositórios de infra (D14) e
  nunca imprime parâmetros SSM.
- **Rollout:** a app aceita o `kid` novo antes de a Lambda existir (sem efeito até haver tokens). Sem a variável do
  leitor, a app sobe normalmente (callback pulado).
- **Recuperação:** Lambda com defeito → `destroy` só do `auth-lambda`, app intacta. Callback com defeito → a app não
  sobe; o rollout do Kubernetes mantém os pods anteriores (fase 2), corrigir e re-deploy.
- **Destroy:** a ENI da Lambda em VPC pode levar dezenas de minutos para ser liberada depois que a função é apagada;
  o `destroy` do `infra-k8s` pode esperar por ela. Registrar o tempo observado no ensaio.

## Estratégia de testes

**App (`./mvnw verify`):**

- `JwtTokenIssuer` (unitário, `Clock` fixo): token da Lambda válido → claims `CUSTOMER`/`SubjectType.CUSTOMER` e
  `linkedDomainId = sub`; expirado; `kid` da Lambda com `role = ADMIN`; `kid` da Lambda com `iss` diferente;
  assinado com o segredo da app mas `kid` da Lambda; `kid` desconhecido; token da app sem `kid` continua válido.
- Validação de configuração: segredo curto ou igual ao da app → falha na subida.
- MockMvc: token da Lambda acessa status da OS e Estimate (consulta e decisão); recebe `403` em `/api/customers`;
  expirado e adulterado → `401`; `PurchaseOrderController` continua recebendo o ID do `UserAccount`.
- Callback do leitor: pulado sem senha e em H2; com senha, emite os 3 comandos com o schema certo (unitário com
  `DataSource`/`Connection` simulados).
- Migration: startup dos testes cria a view (H2).
- `ModuleStructureTest` verde; cobertura do código alterado ≥ 80%.

**Lambda (`pytest`, no job `static`):**

- `cpf.py`: com/sem máscara, dígitos errados, todos iguais (`111.111.111-11`), CNPJ, vazio, `None`, tamanho errado.
- `handler.py` com repositório falso: `200` com contrato do token; `400` **sem** chamar o repositório; `401` idêntico
  para não encontrado e inativo; `503` com exceção do banco/SSM; corpo não-JSON.
- `token.py`: decodifica com o segredo de teste e confere cabeçalho e claims da tabela de contrato.
- Logs: captura e confere que o CPF completo e o token não aparecem.
- Conversão `BINARY(16)` → UUID com um ID conhecido gravado pela app.
- `ruff` (lint) e `terraform fmt -check`/`validate`.

**Ensaio no lab (checkpoint 🔌 do plano):** subida na ordem; `curl` no endpoint do HTTP API para `200`/`400`/`401`
(cadastrado ativo, inválido, inexistente, inativo); token usado no `GET /api/service-orders/{id}/status` (até o
passo 5, chamando a app pelo LB atual); rajada acima do limite → `429`; pod `mysql` temporário com o leitor tentando
`INSERT` e `SELECT` em `customers` → negado; destroy na ordem inversa com conferência no CloudShell.

**Contrato e documentação:** request novo na coleção Postman (variável `cpf`, salva `customerToken`), passos em
`docs/api/manual-testing.md`; contrato da rota no README da Lambda. A rota não é da app, então não entra no OpenAPI
gerado pela app (a app continua fonte de verdade das rotas dela).

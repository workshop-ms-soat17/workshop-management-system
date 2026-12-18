# Plano de Implementação: Autenticação de cliente por CPF

| Campo | Valor |
|---|---|
| Feature | `customer-cpf-authentication` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-14 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-14 |
| Especificação técnica | `./technical-spec.md` (Approved, Santiago Silvestre, 2026-12-14) |

## Premissas

- Uma branch `feat/identity-customer-cpf-authentication` em **cada** um dos quatro repositórios (app,
  `workshop-infra-k8s`, `workshop-infra-db`, `workshop-auth-lambda`), criada a partir da `dev`. Cada repositório tem o
  próprio PR para a `dev`.
- Cada checkpoint termina com uma mensagem de commit **sugerida**. Commit, push e PR só com pedido explícito do
  Santiago.
- O Santiago executa os comandos principais (Terraform, AWS CLI, configuração no GitHub, disparo de workflows,
  instalação do Python) e cola as saídas. O assistente escreve os arquivos, explica cada comando e interpreta a
  saída. Rotinas (`./mvnw verify`, `pytest`, `ruff`, `terraform fmt`) podem ser rodadas pelo assistente.
- Checkpoints com 🔌 precisam do **Learner Lab ligado**; os demais são feitos sem a AWS. Os PRs são abertos e
  mergeados na `dev` **antes** do Start Lab (o `plan` é pulado com aviso, o check obrigatório é o `static`).
- Ao fim de cada checkpoint: glossário atualizado e cada decisão de impacto na lista "🎥 Justificativas para o
  vídeo" do arquivo de continuidade.
- Nunca colar credenciais, segredos, tokens ou CPFs reais no chat. Testes usam CPFs **gerados**.

## Pré-requisitos da máquina local

| Item | Exigência | Verificação |
|---|---|---|
| Python | `3.12` (mesma versão do runtime da Lambda) | `py -3.12 --version` |
| Terraform | `1.16.6` | `terraform version` |
| Java / `./mvnw` | já em uso | `./mvnw -v` |
| `make` / `gh` | não existem no Windows; não são necessários | — |

## Checkpoints

### CP1 — Preparação

**Status: Completed (2026-12-14).**

- [x] Instalar o Python 3.12 (`winget install Python.Python.3.12`) e conferir `py -3.12 --version`.
- [x] `git switch dev` + `git pull` nos três clones (`workshop-infra-k8s`, `workshop-infra-db`,
      `workshop-auth-lambda`, já em `E:\Programas\projeto soat17\`).
- [x] Criar `feat/identity-customer-cpf-authentication` a partir da `dev` nos três (no app ela já existe, criada da
      `origin/dev` = `b6e5a55`).

Verificação: `git -C <repo> status -sb` mostra a branch nova sem mudanças; versão do Python `3.12.x`.

Commit sugerido (app): `docs(identity): add customer cpf authentication specs` (functional-spec, technical-spec,
este plano e glossário).

### CP2 — App: segundo emissor e principal explícito

**Status: Completed (2026-12-14).**

- [x] `application.properties`: `app.security.customer-auth.jwt-secret=${APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET:...}`
      (valor local) e `app.customer-auth.db-reader.password=${APP_CUSTOMER_AUTH_DB_READER_PASSWORD:}`;
      `src/test/resources/application.properties` com valor só de teste. A propriedade do leitor foi para o CP3, junto
      do callback que a usa.
- [x] Validação na subida: segredo do emissor com ≥ 32 bytes e diferente do segredo da app.
- [x] `SubjectType`, `TokenClaims(subjectId, subjectType, role, linkedDomainId, expiresAt)`.
- [x] `JwtTokenIssuer.parse` com *key locator* por `kid` (D4): sem `kid` = regras atuais; `workshop-customer-auth` =
      chave da Lambda + `iss` e `role = CUSTOMER` obrigatórios; outro `kid` = inválido.
- [x] `AuthenticatedPrincipal` no pacote raiz `identity`; `JwtAuthenticationFilter` usa-o como principal.
- [x] `PurchaseOrderController`: `@AuthenticationPrincipal(expression = "subjectId") UUID userAccountId`.
- [x] Testes unitários do `JwtTokenIssuer` (casos da technical-spec), da validação de configuração e MockMvc
      (`CUSTOMER` da Lambda nas rotas permitidas, `403` em `/api/customers`, `401` expirado/adulterado; compra
      continua recebendo o ID do `UserAccount`).

Verificação: `./mvnw verify` verde; `ModuleStructureTest` verde; nenhum teste existente alterado para passar.

Evidência (2026-12-14): `./mvnw verify` verde, 952 testes (936 + 16 novos: 12 no `JwtTokenIssuerTest`, 4 no
`SecurityAuthorizationTest`). Testes existentes só adaptados à assinatura nova (construtor e `subjectId`); o
`PurchaseOrderFlowIntegrationTest` foi **reforçado** (`closedByUserAccountId` igual ao `sub` do token, antes só
`notNull`). Achado extra corrigido: token sem `exp`, `sub` ou `role` estourava `NullPointerException` (500); agora é
`401`.

Commit sugerido: `feat(identity): accept customer tokens from the cpf authentication issuer`.

### CP3 — App: view, usuário somente-leitura e deploy

**Status: Completed (2026-12-14).**

- [x] Migration `V20261215015651__create_customer_auth_view.sql` (`id`, `document`, `active`).
- [x] Callback Flyway `afterMigrate` (Java): pula sem senha ou fora do MySQL; senão `CREATE USER IF NOT EXISTS`,
      `ALTER USER ... IDENTIFIED BY`, `GRANT SELECT` só na view, no schema da conexão (D3).
- [x] Testes: startup cria a view (H2); callback pulado sem senha/em H2; com senha emite os 3 comandos (unitário com
      `DataSource` simulado); log do callback sem a senha.
- [x] `cd-aws.yml`: `APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET` do environment `hml` em `secrets.env`;
      `secrets.env.example` atualizado. A senha do leitor chega pelo Secret `workshop-db` (`envFrom`), sem mudança no
      Deployment.
- [x] `docs/setup/aws-academy.md`: secret novo no environment `hml`. A ordem de subida com a Lambda entra no CP7,
      quando o repositório da Lambda existir (documentar agora descreveria um passo que ainda não funciona).

Verificação: `./mvnw verify` verde; cobertura do código alterado ≥ 80% (`./mvnw verify` gera o JaCoCo).

Evidência (2026-12-14): `./mvnw verify` verde, 961 testes (952 + 9: 7 no `CustomerAuthReaderCallbackTest`, 2 no
`CustomerAuthViewMigrationTest`, que prova a view com 3 colunas e o callback registrado no Flyway pelo Spring Boot 4).
JaCoCo: `CustomerAuthReaderCallback` 100% linhas / 92% ramos; `JwtTokenIssuer` 100% / 100%. Extras: o `cd-aws.yml`
para com mensagem clara se o secret novo faltar no environment (em vez de *crash loop*); `.env.example`,
`docker-compose.yml`, `docs/setup/configuration.md` e `docs/operations/ci-cd.md` atualizados. **Atenção:** criar
`APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET` no environment `hml` (CP8) **antes** do próximo `CD AWS`.

Commit sugerido: `feat(identity): add customer auth view and read-only database user`.

### CP4 — `workshop-infra-k8s`: esqueleto do HTTP API

**Status: Completed (2026-12-14).**

- [x] `aws_apigatewayv2_api` `workshop-hml` (HTTP) + `aws_apigatewayv2_stage` `$default` com `auto_deploy` e
      `default_route_settings` (`throttling_burst_limit = 10`, `throttling_rate_limit = 5`).
- [x] Outputs `http_api_id`, `http_api_execution_arn`, `http_api_endpoint`.
- [x] README: o HTTP API nasce aqui; a rota de autenticação vem do `workshop-auth-lambda`; o passo 5 acrescenta VPC
      Link, NLB e `/api`.

Verificação: `terraform fmt -check`, `terraform validate` (sem backend) verdes.

Evidência (2026-12-14, sem lab): `http_api.tf` novo; limites como variáveis com `validation`
(`http_api_throttling_burst_limit`, `http_api_throttling_rate_limit`); `terraform fmt -check -recursive` e
`terraform init -backend=false` + `terraform validate` verdes (Terraform 1.16.6, provider sem mudança no lock).
Resumo do `apply` continua só com nomes (decisão da `terraform-pipeline-delivery`); no CP9 a URL vem dos outputs
impressos pelo `terraform apply` ou de `aws apigatewayv2 get-apis` no CloudShell.

Commit sugerido: `feat(platform): add http api skeleton for customer authentication`.

### CP5 — `workshop-infra-db`: credencial do leitor e contrato de conexão

**Status: Completed (2026-12-14).**

- [x] `random_password.customer_auth_reader` (24, sem especiais).
- [x] Chave `APP_CUSTOMER_AUTH_DB_READER_PASSWORD` no Secret `workshop-db`.
- [x] `aws_ssm_parameter` `SecureString` `/workshop/hml/customer-auth/db-reader-password`.
- [x] Outputs `db_address`, `db_port`, `database_name`, `rds_security_group_id`, `db_reader_username`,
      `db_reader_password_parameter` (nome, não o valor).
- [x] Guarda do `destroy` (D7 da technical-spec): recusa enquanto o state do `auth-lambda` tiver recursos.
- [x] README: senha do leitor, parâmetro SSM e a ordem `auth-lambda` → `infra-db` no destroy.

Verificação: `terraform fmt -check`, `terraform validate` verdes; nenhum output com valor secreto sem `sensitive`.

Evidência (2026-12-14, sem lab): `fmt -check` e `init -backend=false` + `validate` verdes. Nenhum output carrega
segredo (o da senha publica só o **nome** do parâmetro). Guarda nova "Check that the authentication Lambda is gone" no
job `destroy`, no padrão da D8 (`head-object` + `jq`, state nunca impresso; state ausente = Lambda nunca aplicada =
liberado). Resumo do `apply` aponta o próximo passo (app → Lambda). README: diagrama, contrato com a Lambda e ordem de
destroy (Lambda → banco → cluster).

Commit sugerido: `feat(platform): publish read-only database credential for customer authentication`.

### CP6 — `workshop-auth-lambda`: código e testes

**Status: Completed (2026-12-14).**

- [x] `src/auth/{cpf,token,repository,config,handler}.py` conforme a technical-spec; `requirements.txt` (`PyMySQL`,
      `PyJWT`, versões fixadas); `requirements-dev.txt` (`pytest`, `ruff`, `boto3`).
- [x] Testes: CPF (tabela de casos), handler (`200`/`400` sem consulta/`401` idêntico/`503`/não-JSON), contrato do
      token, logs sem CPF completo nem token, conversão `BINARY(16)` → UUID com ID conhecido.
- [x] `pyproject.toml` com configuração do `ruff` e do `pytest`.

Verificação: `py -3.12 -m pytest` e `ruff check` verdes no PC.

Evidência (2026-12-14, sem lab): 49 testes verdes; `ruff check` (regras E, W, F, I, B, UP, S, BLE) e
`ruff format --check` verdes; cobertura 99% (`coverage` 7.18; descoberta só a criação do cliente `boto3`, que existe
apenas na AWS). Os testes acharam um defeito antes de virar produção: `\d` do Python aceita dígitos Unicode
(`１２３…` de largura cheia), que o `TaxId` da app recusa; corrigido com `re.ASCII`. CPFs dos testes são gerados pelo
algoritmo. TLS com `SSLContext` explícito (com dicionário vazio o PyMySQL cairia para texto puro se o servidor não
oferecesse TLS; conferido no fonte da versão instalada). **Desvio menor da technical-spec, registrado:** o emissor
`workshop-customer-auth` é constante no código, não a variável `TOKEN_ISSUER`; a app só aceita esse valor, então a
variável só poderia quebrar o login. O CP7 não define `TOKEN_ISSUER`. **Desvio aceito por Santiago em 2026-12-17.**
Justificativa: o emissor faz parte do contrato entre a Lambda e a app, não é configuração de ambiente (não muda de um
ambiente para outro nem é segredo). Mudar o valor exige alterar os dois lados juntos, por código e PR.

Commit sugerido: `feat(identity): add cpf authentication lambda`.

### CP7 — `workshop-auth-lambda`: Terraform e pipeline

**Status: Completed (2026-12-14); workflow revisado com o Santiago em 2026-12-17, com 3 correções (abaixo).**

- [x] `terraform/`: backend S3 chave `auth-lambda/terraform.tfstate`; `terraform_remote_state` do `infra-k8s` e do
      `infra-db`; SG da Lambda (saída 3306 → SG do RDS, 443); `aws_vpc_security_group_ingress_rule` no SG do RDS;
      `aws_lambda_function` (`python3.12`, `LabRole`, subnets privadas, 256 MB, 10 s, variáveis sem segredos);
      log group com retenção curta; integração `AWS_PROXY` 2.0, rota `POST /auth/customer`, `aws_lambda_permission`
      restrita ao `execution_arn`; lock file para as 3 plataformas.
- [x] `.github/workflows/terraform.yml` no padrão dos repos de infra: `static` (ruff + pytest + fmt/validate) →
      `plan` (pulado sem credencial) → `apply` (push na `main` e dispatch) / `destroy` (dispatch com `confirm`);
      guarda D7 (`infra-db` aplicado); empacotamento com `pip --target` (D8); `put-parameter --overwrite` do
      `CUSTOMER_AUTH_JWT_SECRET` no SSM sem eco; máscara do número da conta; concorrência `terraform-hml`.
- [x] README: propósito, contrato da rota, segredos e rotação, ordem de subida/destroy, como testar.

Verificação: `terraform fmt -check`/`validate` verdes; workflow revisado pelo Santiago.

Evidência (2026-12-14, sem lab): `terraform fmt -check -recursive` e `init -backend=false` + `validate` verdes; lock
com `aws` 6.69.1 e `archive` 2.7.1 para `linux_amd64`, `windows_amd64` e `darwin_arm64` (6 hashes `h1:`); YAML do
workflow carregado sem erro (jobs `static`, `plan`, `apply`, `destroy`); `scripts/build-package.sh` rodado no PC
(pacote com `auth`, `jwt`, `pymysql`); linhas ≤ 120 (exceto tabelas e links do README, como nos outros repos).
Decisões de implementação (dentro da technical-spec, registradas para o vídeo):
- **Versão do segredo como configuração:** `JWT_SECRET_VERSION` (versão do parâmetro SSM) é variável de ambiente da
  função, não lida pelo código; uma rotação muda a configuração e a AWS descarta os ambientes quentes que guardavam
  o segredo antigo. O `apply` só grava no SSM quando o valor mudou, para a versão não subir a cada execução.
- **Empacotamento** num script único (`--only-binary`, `--platform manylinux2014_x86_64`, `--no-compile`), usado
  por `plan`, `apply` e `destroy` (o `archive_file` é lido até no destroy); sem `.pyc`, o hash do zip só muda com
  código ou dependência.
- **Python do runner** (3.12 da imagem `ubuntu-24.04`, conferido no job) em vez de uma action a mais; venv por
  causa da PEP 668.
- **Guardas:** `plan`/`apply` exigem os outputs `http_api_id` (infra-k8s) e `db_reader_password_parameter`
  (infra-db), o que também pega um `infra-db` antigo; o `destroy` exige que os dois states existam e apaga o
  parâmetro SSM do segredo (criado pela CLI, fora do Terraform).
- O job obrigatório mantém o nome `Terraform static checks` (o ruleset da Organization espera esse nome) e roda
  também `ruff` e `pytest`.

Correções da revisão (2026-12-17):
- **Smoke test no `apply`:** CPF válido e não cadastrado → `401`, que só sai depois de ler o SSM e consultar o banco.
  Antes, o `apply` ficava verde mesmo com o login em `503`. Não prova que a app aceita o token (CP9).
- **Guarda do `destroy`:** confere os outputs dos dois states, não só a existência do arquivo (um stack destruído deixa
  o objeto no bucket, vazio).
- **Remoção do segredo no SSM:** só `ParameterNotFound` é tolerado; outro erro deixa o job vermelho, em vez de afirmar
  que o segredo foi removido.

Commit sugerido: `feat(platform): deploy cpf authentication lambda through the pipeline`.
Commit sugerido (correções): `fix(platform): verify sign-in after apply and harden lambda destroy`.

### CP8 — Configuração no GitHub e PRs (sem lab)

**Status: Not started.**

- [ ] Gerar o segredo do emissor (`RandomNumberGenerator`, 48 bytes em Base64) e gravar `CUSTOMER_AUTH_JWT_SECRET`
      no environment `hml` do `workshop-auth-lambda` e `APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET` no da app (mesmo
      valor). Nunca no chat.
- [ ] Ruleset `protect-dev-main` do `workshop-auth-lambda` exigindo `Terraform static checks` (ou o nome do job).
- [ ] PRs nos 4 repositórios → `static` verde, `plan` pulado com aviso → merge na `dev` (ordem: `infra-k8s`,
      `infra-db`, app, `auth-lambda`).

Verificação: links dos PRs; selo **Required** no PR da Lambda.

### CP9 — 🔌 Ensaio de ponta a ponta

**Status: Not started.**

- [ ] Start Lab; atualizar os 3 secrets `AWS_*` da Organization.
- [ ] Dispatch `apply` do `auth-lambda` antes do `infra-db` → recusado pela guarda D7.
- [ ] `apply` `infra-k8s` → `apply` `infra-db` → `CD AWS` (app cria a view e o leitor) → `apply` `auth-lambda`.
- [ ] `curl` no `http_api_endpoint`: cliente ativo → `200`; CPF inválido → `400`; CPF válido inexistente e cliente
      inativo → `401` idênticos; rajada acima do limite → `429`.
- [ ] Token usado em `GET /api/service-orders/{id}/status` e `GET /api/estimates/...` pela URL atual da app → `200`;
      em `/api/customers` → `403`.
- [ ] Pod `mysql` temporário com `customer_auth_reader`: `SELECT` na view funciona; `INSERT` na view e `SELECT` em
      `customers` → negados.
- [ ] CloudWatch Logs da Lambda: só os 2 últimos dígitos do CPF; nenhum token.
- [ ] `destroy` `infra-db` com a Lambda viva → recusado; `destroy` `auth-lambda` → `infra-db` → `infra-k8s`; anotar o
      tempo de liberação da ENI; conferência no CloudShell (Lambda, ENIs, RDS, EKS, NAT, LB, HTTP API vazios).

Verificação: saídas sem dados pessoais (`<conta>` no lugar do número), links dos runs.

### CP10 — Segurança, documentação e encerramento

**Status: Not started.**

- [ ] Postman: request `POST /auth/customer` (variáveis `authBaseUrl`, `cpf`; salva `customerToken`) e uso do token;
      `docs/api/manual-testing.md` com pré-requisitos, ordem e resultados esperados.
- [ ] Revisão de logs dos runs por amostragem de risco (como no CP11 da `terraform-pipeline-delivery`).
- [ ] Tabela de segurança preenchida; achados críticos/altos resolvidos.
- [ ] Glossário, lista do vídeo e arquivo de continuidade; README dos 4 repositórios coerentes.
- [ ] `./mvnw verify` verde; status `Implemented`.

## Revisão de segurança

| Item | Achado | Mitigação | Status |
|---|---|---|---|
| Validação de entrada | CPF de origem externa | Normalização + dígitos verificadores antes de qualquer consulta; corpo inválido = `400` | Pendente |
| Autenticação e autorização | Login só por CPF (limitação aceita) | Token de 15 min, só `CUSTOMER`, throttling, `401` idêntico | Pendente |
| Forja de token | Segredo da Lambda vazado | `kid` + segredo por emissor: só forja `CUSTOMER`; rotação documentada | Pendente |
| Posse do `CUSTOMER` | Cliente lê/decide OS e Estimate de outro (pré-existente, agravado) | Feature `customer-ownership-check`, obrigatória antes da entrega | Pendente (fora desta feature) |
| Exposição de dados | Lambda lê o cadastro | View com 3 colunas; leitor só com `SELECT` na view | Pendente |
| Segredos e logs | Segredo do emissor, senha do leitor, CPF, token | SSM `SecureString`, environment `hml`, Secret do K8s; logs com 2 dígitos; máscara da conta | Pendente |
| SQL e migrations | Consulta da Lambda; callback com `CREATE USER` | Consulta parametrizada; callback idempotente, sem senha em arquivo, só no MySQL | Pendente |
| Respostas de erro | `400`/`401`/`503` | Mensagens fixas, sem detalhe interno | Pendente |
| Dependências novas | `PyMySQL`, `PyJWT`, `ruff`, `pytest` | Versões fixadas; dependências puras; scan no CI quando disponível | Pendente |
| Abuso do endpoint | Enumeração e força bruta | `401` idêntico, throttling por rota; limitação sem WAF registrada | Pendente |

## Evidências de verificação

Preenchidas ao fim de cada checkpoint (comandos, saídas resumidas, links dos runs).

## Rollback ou recuperação

- **App:** reverter os commits do CP2/CP3; a view e o usuário ficam no banco sem efeito (o banco é recriado a cada
  sessão do lab). Callback com defeito impede a subida, e o rollout do Kubernetes mantém os pods anteriores.
- **Lambda com defeito:** `destroy` só do `auth-lambda`; app e banco intactos; corrigir e `apply` de novo.
- **Segredo vazado:** gerar um novo, atualizar os 2 environments e re-rodar `CD AWS` e o `apply` da Lambda; todos os
  tokens de cliente caem na hora.
- **Destroy preso na ENI da Lambda:** esperar e re-rodar o `destroy` do `infra-k8s`; se persistir, conferir ENIs
  `available` no console e apagá-las antes da VPC.

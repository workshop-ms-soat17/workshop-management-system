# Plano de Implementação: API Gateway como única entrada da aplicação

| Campo | Valor |
|---|---|
| Feature | `api-gateway-application-routing` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-26 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-19 |
| Especificação técnica | [`./technical-spec.md`](./technical-spec.md) (`Approved`, Santiago Silvestre, 2026-12-19) |

## Premissas

- **Branch:** `feat/platform-api-gateway` na app (já criada), no `workshop-infra-k8s` e no `workshop-infra-db`.
- **Git:** cada checkpoint termina com uma mensagem de commit **sugerida**. Branch, commit, push e PR só com pedido
  explícito do Santiago.
- **Ambiente:** só CP1 e CP8 (🔌) precisam do Learner Lab. O CP2 ao CP6 não dependem do resultado do CP1 para começar,
  mas o CP4 só é encerrado depois dele.
- Ao fim de cada checkpoint: glossário atualizado e decisões de impacto na lista "🎥 Justificativas para o vídeo".

## Checkpoints

### CP1 🔌 — Teste curto no lab

Confirma, antes do ensaio, o que nunca foi criado no lab.

- [x] NLB interno com security group próprio, target group e listener.
- [x] HTTP API com log de acesso no CloudWatch, e uma chamada encontrada no log pelo identificador da resposta.
- [x] Limite próprio por rota aceito pelo stage.
- [x] Limpeza conferida.

Se o lab negar o NLB ou o log, parar e devolver a technical-spec para `Draft`.

### CP2 — App: senha do `admin`

- [x] Testes primeiro, falhando pelo motivo certo: domínio, caso de uso, inicializador e login por HTTP.
- [x] `UserAccount.changePasswordHash`, `EnsureBootstrapAdminPasswordUseCase`, `BootstrapAdminPasswordInitializer` e as
      duas propriedades.
- [x] Teste de que `/api/../v3/api-docs` é recusado.
- [x] `ModuleStructureTest` verde.

Verificação: `./mvnw verify`

Commit sugerido: `feat(identity): set the bootstrap admin password from configuration`

### CP3 — App: manifestos da AWS

- [x] Service `NodePort` em `30080`; remoção do `allowed-cidr.yaml` (exemplo, `.gitignore` e referências).
- [x] Senha obrigatória no overlay `aws` e chave nova no `secrets.env.example`.
- [x] `newTag` sem imagem válida (acrescentado na execução): a tag versionada era da fase 2, sem a troca de senha.

Verificação: `kubectl kustomize k8s/overlays/aws` mostra `NodePort`, a senha obrigatória e nenhum `LoadBalancer`.

Commit sugerido: `feat(platform): expose the application to the internal load balancer only`

### CP4 — `workshop-infra-k8s`: NLB, VPC Link, rotas e log

- [x] Security groups encadeados, NLB, target group, listener e associação com o Auto Scaling Group.
- [x] VPC Link, duas integrações, três rotas, limites por rota e log de acesso.
- [x] Corrigir a descrição das variáveis de limite, que hoje diz que elas somam todas as rotas.
- [x] Guarda do destroy ignorando só o NLB da stack; README.

Verificação: `terraform fmt -check` e `terraform validate`.

Commit sugerido: `feat(platform): route the application through the http api and an internal load balancer`

### CP5 — App: pipeline

- [x] `build-image.yml` reutilizável, usado pelo `cd.yml` sem mudar o comportamento dele.
- [x] `cd-aws.yml`: gatilho na `main`, `preflight`, build, deploy e smoke test pelo Gateway.
- [x] Remoção dos passos de liberação de IP.
- [x] Leitura do `cd-aws.yml` pelo Santiago.

Verificação: leitura do workflow pelo Santiago; CD da `dev` verde depois do merge (prova o workflow reutilizável).

Commit sugerido: `feat(platform): deploy to aws automatically from main through the api gateway`

### CP6 — Documentação e revisão de segurança

- [x] Collection Postman e `docs/api/manual-testing.md`.
- [x] `aws-academy.md`, `ci-cd.md`, `TD-003`, teste de carga de dentro do cluster e textos do `workshop-infra-db`.
- [x] Tabela de segurança abaixo preenchida.

Verificação: collection executada contra a app local; `./mvnw verify`.

Commit sugerido: `docs(platform): document the api gateway entry point`

### CP7 — Segredo e PRs para a `dev`

- [x] Santiago cria `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD` no environment `hml` da app (16 a 72 letras e números).
- [x] PRs dos três repositórios para a `dev`, com checks verdes.
- [ ] Remover o secret `AWS_ALLOWED_CIDR` depois do merge.

### CP8 🔌 — Ensaio no lab (previsto para 22/12, feito em 26/12)

- [x] Promoção `dev` → `main`, esperando cada etapa: `infra-k8s` → `infra-db` → app → `auth-lambda`.
- [x] Os dez itens do ensaio da technical-spec, com evidência.
- [x] Na mesma subida: CP6 da `customer-ownership-check` e teste de permissão do `nri-bundle`.
- [x] Destroy completo e conferido.

### CP9 — Encerramento

- [ ] Evidências, revisão dos logs públicos e item do NLB marcado na ADR-009.
- [ ] Decisão do Santiago sobre os riscos do Grupo 5 da TD-003.
- [ ] Aceite do Santiago e status `Implemented`.

Commit sugerido: `docs(platform): record api gateway rehearsal evidence`

## Revisão de segurança

Preenchida no CP6 (2026-12-19) com base em código, testes e configuração. Os itens que dependem da AWS são confirmados
no CP8.

| Item | Resultado |
|---|---|
| Validação de entrada e mass assignment | Nenhum contrato da aplicação mudou. A senha do `admin` vem só de configuração, com formato validado na pipeline e na subida; nenhum endpoint a recebe |
| Autenticação e autorização | O Gateway não autentica: JWT, papéis e HMAC continuam na aplicação. A senha publicada é trocada antes da readiness, e a aplicação não sobe na AWS sem a senha própria |
| Exposição de dados de clientes e operação | Só `/auth/customer`, `/api/**` e `/health` são publicados. NLB interno e security groups encadeados. `/health` mostra só o status agregado |
| Segredos e logs | Senha só no secret do environment `hml` e no Secret do Kubernetes. O log de acesso não grava IP, parâmetros da URL, cabeçalhos nem corpo. No teste de carga, a senha aparece na definição do pod até ele terminar |
| SQL, persistência e migrations | Sem migration nem seed. A troca altera um único registro pelo repositório JPA e não repete quando a senha já é a atual |
| Respostas de erro | `404`, `429` e `5xx` do Gateway têm corpo próprio, sem detalhe interno. Os erros da aplicação não mudaram |
| Dependências novas | Nenhuma na aplicação |
| Casos de abuso dos endpoints | Tentativa de senha: limite próprio no login da equipe e senha de ao menos 16 caracteres. Caminho com `..`: recusado. O `400` do Spring Security vale nos testes MockMvc; pelo Gateway, em 2026-12-26, a resposta foi `404` |

**Achados do CP6:** a request `Create user account` da collection criava um `MANAGER` com `changeme123`. Com a API
pública, quem a executasse na AWS abriria uma conta com senha conhecida. Corrigido: a senha é aleatória a cada execução.

**Riscos residuais:** quatro, registrados no Grupo 5 da
[TD-003](../../../tech-debt/TD-003-achados-de-seguranca-aceitos-sem-correcao.md), com justificativa, mitigação e gatilho de
correção. O aceite do responsável está pendente e é decidido no CP9.

## Evidências de verificação

### CP1 (2026-12-19, CloudShell do Learner Lab)

- NLB `network internal` criado com security group, target group HTTP e listener TCP 80.
- HTTP API com log de acesso: a chamada foi achada pelo `apigw-requestid` da resposta, e o parâmetro da URL não apareceu.
- Limite próprio por rota (rajada 10, 5 req/s) aceito na criação do stage. O bloqueio em si (`429`) fica para o CP8.
- Rota não publicada respondeu `404`, mas **não gerou linha no log**, nem minutos depois. As specs foram
  ajustadas para registrar só as rotas publicadas e reaprovadas pelo Santiago em 2026-12-19.
- A chamada de teste recebeu `400`, com causa não investigada; o destino era um site público, fora do desenho. O caminho
  até a app só é provado no CP8.
- Limpeza: todos os comandos de exclusão terminaram sem erro, e as cinco consultas finais vieram vazias.

### CP2 (2026-12-19)

- Testes antes da implementação: 18 falhas em 59, entre elas o login com a senha publicada respondendo `200` onde se
  esperava `401`. Os três casos de caminho com `..` já passavam: o firewall do Spring Security responde `400`.
- Depois: `./mvnw clean verify` com 1018 testes, 0 falhas, 0 ignorados, `ModuleStructureTest` incluído.
- Cobertura de linhas das classes alteradas (`UserAccount`, caso de uso e inicializador): 100%.
- O teste de integração usa um banco H2 próprio, porque o padrão é compartilhado entre os testes e outros dependem da
  senha da migration.

### CP3 (2026-12-19)

- `kubectl kustomize k8s/overlays/aws`: Service `NodePort` 30080, nenhum `LoadBalancer`,
  `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD_REQUIRED: "true"`, perfil `default` e seeds desligados.
- `kubectl kustomize k8s/overlays/local`: saída idêntica à anterior.
- Pendência para o CP5: o `cd-aws.yml` ainda grava o `allowed-cidr.yaml` e lê o endereço do load balancer.

### CP4 (2026-12-19, `workshop-infra-k8s`)

- `terraform fmt -check` e `terraform validate` sem erros.
- `terraform test` com provider simulado, fora do repositório: três rotas, limites por rota, caminho do `/health`,
  `X-Request-Id`, NLB interno, security groups encadeados e log sem IP. Com o limite do login removido de propósito, o
  teste falhou, como esperado.
- Não provado aqui: criação real e tráfego, que ficam para o CP8; a guarda do destroy só roda com o lab ligado.

### CP5 (2026-12-19)

- `actionlint` 1.7.7 sem achados nos workflows. Os jobs de teste e de imagem foram movidos para o `build-image.yml` sem
  alteração.
- Smoke test real executado contra um Gateway falso: passa no cenário correto, depois de um `503` inicial; falha se a
  senha publicada for aceita; falha se `/actuator/health` responder `200`.
- Validação do segredo: recusa vazio, `changeme123` e valor com espaço; aceita 21 letras e números.
- Não provado aqui: execução no GitHub (CD da `dev` no CP7) e deploy automático na `main` (CP8).

### CP8 (2026-12-26, Learner Lab)

Runs, na ordem (horário de Brasília):

| Etapa | Run | Resultado |
|---|---|---|
| `infra-k8s`, merge na `main` | [51979251521](https://github.com/workshop-ms-soat17/workshop-infra-k8s/actions/runs/51979251521) | 14:00 a 14:17; `36 added, 0 changed, 0 destroyed` |
| Guarda da Lambda sem banco | [51982358061](https://github.com/workshop-ms-soat17/workshop-auth-lambda/actions/runs/51982358061) | Falhou como esperado: `workshop-infra-db (with the reader credential) is not applied` |
| Guarda da app sem banco | [51982390330](https://github.com/workshop-ms-soat17/workshop-management-system/actions/runs/51982390330) | Falhou como esperado: `ConfigMap workshop-db not found` |
| `infra-db`, merge na `main` | [51982649836](https://github.com/workshop-ms-soat17/workshop-infra-db/actions/runs/51982649836) | Verde em 7 min |
| App, merge na `main` | [51985408661](https://github.com/workshop-ms-soat17/workshop-management-system/actions/runs/51985408661) | Deploy automático (evento `push`): verde em 4 min 21 s, com build e smoke test |
| `auth-lambda`, merge na `main` | [51986088342](https://github.com/workshop-ms-soat17/workshop-auth-lambda/actions/runs/51986088342) | Verde; smoke test com `401` |
| Segundo deploy da app | [51991678313](https://github.com/workshop-ms-soat17/workshop-management-system/actions/runs/51991678313) | Verde, com `Build image` pulado. Disparado pela `dev`, com a mesma árvore de arquivos da `main` |
| Destroy da Lambda | [51999193442](https://github.com/workshop-ms-soat17/workshop-auth-lambda/actions/runs/51999193442) | 19 min |
| Destroy do banco | [52002046987](https://github.com/workshop-ms-soat17/workshop-infra-db/actions/runs/52002046987) | 2 min |
| Destroy do cluster | [52002413448](https://github.com/workshop-ms-soat17/workshop-infra-k8s/actions/runs/52002413448) | 12 min; a guarda ignorou o NLB da própria stack |

Itens do ensaio da technical-spec. O script local de verificação terminou com 38 de 38 verificações certas.

| Item | Evidência |
|---|---|
| 1. Subida na ordem | Tabela acima |
| 2. Posse no mesmo endereço | Dono `200`; OS e orçamento de outro cliente `404`, nos dois sentidos |
| 3. HMAC | Assinatura válida `200`; inválida `401`. Repetido no Postman com o segredo salvo |
| 4. Caminhos não publicados | `/`, `/v3/api-docs`, `/swagger-ui.html` e `/actuator/health`: `404`. `/api/../v3/api-docs` com `--path-as-is`: `404` |
| 5. Load balancer público | 0 NLB/ALB e 0 Classic |
| 6. Limite do login da equipe | 60 tentativas juntas: 39 com `429` e 21 com `401`. `/api/service-orders` respondeu `200` logo depois |
| 7. Identificador | Linha achada no log pelo `apigw-requestid`. O pod de eco recebeu em `X-Request-Id` o mesmo valor da resposta; o valor forjado foi descartado |
| 8. Documento fora do log | A busca por documento está no log, sem o CPF |
| 9. App em zero réplicas | `/health` e `/api/**`: `503` em cerca de 9 s. Login por CPF: `400` para corpo vazio, ou seja, a Lambda respondeu |
| 10. Segundo deploy e destroy | Tabela acima. As 14 consultas finais de recursos na AWS voltaram vazias |

- **Desvio:** a `LabRole` não tem `xray:PutTraceSegments` (`implicitDeny` no `simulate-principal-policy`, com
  `logs:PutLogEvents` permitido como controle). O tracing da Lambda passou de `Active` para `PassThrough` antes do deploy,
  no [PR #5 da `auth-lambda`](https://github.com/workshop-ms-soat17/workshop-auth-lambda/pull/5).
- **Não executado:** o teste de carga do HPA no EKS, opcional, cortado por tempo.
- **Em aberto no CP7:** remoção do secret `AWS_ALLOWED_CIDR`, ainda não conferida.

## Rollback ou recuperação

- **App:** se a versão nova não fica pronta, os pods anteriores continuam atendendo. Depois de corrigir, novo deploy; ou
  execução manual do `CD AWS` com o SHA de uma imagem anterior **que já tenha a troca de senha**.
- **Senha perdida:** trocar o secret e repetir o deploy.
- **Infra:** reverter por PR e aplicar; ou destruir e recriar, já que o ambiente é descartável.
- **Migrations:** `N/A`, não há mudança de schema.

### CP6 (2026-12-19)

- Ambiente: pilha Docker isolada com a imagem desta branch, MySQL vazio, perfil `default`, senha do `admin` obrigatória
  e gerada na hora. Na frente, um processo local imitou as rotas do Gateway; o API Gateway real fica para o CP8.
- Collection: 27 de 27 passos verdes (os do `make e2e`, sem as duas probes, mais `Create user account`), com o login
  usando `adminPassword`.
- Pasta `API Gateway (AWS only)`: 4 requests, 6 verificações, 0 falhas. `changeme123` respondeu `401`.
- `load-test/hpa-load.js` lido pela entrada padrão do k6, em versão encurtada: 290 requisições, 0 falhas. O
  `kubectl run` no EKS fica para o CP8.
- `./mvnw clean verify`: sem falhas, com a meta de cobertura atendida.

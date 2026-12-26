# Plano de Implementação: Terraform da infraestrutura AWS executado na pipeline

| Campo | Valor |
|---|---|
| Feature | `terraform-pipeline-delivery` |
| Status | Implemented |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-14 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-12 |
| Especificação técnica | `./technical-spec.md` (Approved, Santiago Silvestre, 2026-12-12) |

## Premissas

- Uma branch `feat/platform-terraform-pipeline` em **cada** um dos três repositórios (app, `workshop-infra-k8s`,
  `workshop-infra-db`), criada a partir da `dev`. Cada repositório tem o próprio PR para a `dev`.
- Cada checkpoint termina com uma mensagem de commit **sugerida**. Commit, push e PR só acontecem com pedido
  explícito do Santiago.
- O Santiago executa os comandos principais (`git clone`, `terraform`, AWS CLI, configuração no GitHub, disparo de
  workflows) e cola as saídas. O assistente escreve os arquivos, explica cada comando e interpreta a saída. Rotinas
  (`./mvnw verify`, `terraform fmt`) podem ser rodadas pelo assistente.
- Os checkpoints marcados com 🔌 precisam do **Learner Lab ligado**. Os demais são feitos sem a AWS. O assistente avisa
  antes de cada checkpoint 🔌.
- Ao fim de cada checkpoint, o `docs/learning/glossario.md` é atualizado com os conceitos novos. Cada decisão de
  impacto entra na lista "🎥 Justificativas para o vídeo" do arquivo de continuidade.
- Nunca colar credenciais do lab no chat. Saídas com número da conta, ARN ou e-mail são coladas com esses valores
  trocados por `<conta>`.

## Pré-requisitos da máquina local

| Item | Exigência | Verificação |
|---|---|---|
| Terraform | `1.16.6`, a mesma versão da pipeline (D18) | `terraform version` |
| Git | já instalado | `git --version` |
| AWS CLI | só para o `bootstrap` e o `force-unlock` (o CloudShell também serve) | `aws --version` |
| `make` / `gh` | não existem no Windows; não são necessários | — |

## Checkpoints

### CP1 — Preparação dos repositórios

**Status: Completed (2026-12-12).**

- [x] Clonar `workshop-infra-k8s` e `workshop-infra-db` ao lado do app, em `E:\Programas\projeto soat17\`.
- [x] Criar a branch `feat/platform-terraform-pipeline` a partir da `dev` nos dois clones.
- [x] Conferir a versão do Terraform no PC.

Verificação: `git -C <repo> status -sb` mostra a branch nova sem mudanças; `terraform version` mostra `1.16.6`.

Evidência: branch no mesmo commit da `origin/dev` (`c5c2319` no `infra-k8s`); `Terraform v1.16.6`.

Commit sugerido: nenhum (só preparação).

### CP2 — `workshop-infra-k8s`: código Terraform

**Status: Completed (2026-12-12).**

- [x] `variables.tf`: `availability_zones` → `availability_zone_ids`, padrão `["use1-az1", "use1-az2"]` (D13).
- [x] `main.tf`: subnets com `availability_zone_id`; tags `Name` com o ID da zona.
- [x] `versions.tf`: chave `infra-k8s/terraform.tfstate` (D11); comentários citando `bootstrap/README.md`.
- [x] `bootstrap/README.md`: movido do app, com a chave nova, a variable `TF_STATE_BUCKET` da Organization e a nota
      de que o sufixo aleatório não é trocado pelo número da conta (D12).
- [x] `.gitignore`: regras de Terraform do app.
- [x] `.terraform.lock.hcl` com hashes de `linux_amd64`, `windows_amd64` e `darwin_arm64`
      (`terraform providers lock`, rodado pelo Santiago) (D16).
- [x] `terraform fmt -check -recursive` e `terraform init -backend=false` + `terraform validate` no PC.

Verificação: `validate` → `Success! The configuration is valid.`; `fmt -check` sem saída; o lock passa a ter os
hashes das 3 plataformas.

Evidência: `providers lock` → `linux_amd64` e `windows_amd64` já estavam no lock (o hash Linux veio do `cd-aws.yml` da
fase 2); só `darwin_arm64` foi acrescentado (+1 linha). `init -backend=false -lockfile=readonly` e `validate` →
sucesso. Extra: bloco `validation` em `availability_zone_ids` (exatamente 2 zonas, nunca `use1-az3`), para falhar no
`plan` em vez de ~10 min depois na AWS.

Commit sugerido: `refactor(platform): select availability zones by id and move state key`

### CP3 — `workshop-infra-k8s`: pipeline e README

**Status: Completed (2026-12-12; revisado pelo Santiago).** O primeiro run real acontece no CP6.

- [x] `.github/workflows/terraform.yml` com os jobs `static`, `plan`, `apply` e `destroy` (D1–D6, D8, D10, D14,
      D15, D17, D18).
- [x] SHAs de `actions/cache` (v6.1.0, `55cc834…`) e `actions/upload-artifact` (v7.0.2, `cf430e0…`) conferidos na API
      oficial do GitHub.
- [x] `README.md`: propósito, tecnologias, recursos criados, ordem de provisionamento, atualização dos secrets da
      Organization, deploy, destroy, `force-unlock`, custo por hora e link para a documentação de arquitetura no app.
- [ ] Revisão do workflow: inputs só por `env:`, `permissions: contents: read`, nenhum `echo` de valor sensível.

Verificação: o YAML é aceito pelo GitHub (o PR do CP7 mostra os jobs). Revisão linha a linha com o Santiago.

Commit sugerido: `feat(platform): run terraform plan, apply and destroy in the pipeline`

### CP4 — `workshop-infra-db`: código, pipeline e README

**Status: Completed (2026-12-12).**

- [x] `versions.tf`: chave `infra-db/terraform.tfstate`.
- [x] `main.tf`: `terraform_remote_state` lendo `infra-k8s/terraform.tfstate`.
- [x] `variables.tf`: `database_name` padrão `workshop_hml` (D19).
- [x] `.gitignore`, lock multi-plataforma, `fmt` e `validate` (como no CP2). Evidência: `darwin_arm64` acrescentado
      para `aws`, `kubernetes` e `random` (+3 linhas); `init -backend=false -lockfile=readonly` e `validate` → sucesso.
- [x] `terraform.yml` igual ao do `infra-k8s`, com a pré-condição D7 no lugar da guarda D8. Extra: o `destroy`
      confere que o cluster ainda existe, porque sem ele o provider `kubernetes` não apaga o namespace.
- [x] `README.md`, com a dependência do `infra-k8s` e o contrato `workshop-db` (ConfigMap/Secret) consumido pela app.

Verificação: `validate` verde; diff entre os dois `terraform.yml` mostra só as checagens de pré-condição e os nomes.

Commit sugerido: `feat(platform): run database terraform in the pipeline after the cluster stack`

### CP5 — App: remover `infra/aws` e consumir a infraestrutura

**Status: Completed (2026-12-12).**

- [x] Apagar `infra/aws/` (o `bootstrap/README.md` já foi movido no CP2). Também foram apagados os itens locais
      ignorados (`.terraform/` e `terraform.tfvars`, com o bucket da conta antiga, que não existe mais).
- [x] `cd-aws.yml`: environment `hml`; remover `Set up Terraform`, `Deploy database` e `TF_STATE_BUCKET`; checar o
      ConfigMap `workshop-db` depois do `update-kubeconfig`; comentários atualizados. **Achado:** o
      `update-kubeconfig` imprime o ARN do cluster, com o número da conta. O step `Check AWS credentials` agora
      mascara o número (D14 aplicado também ao app). `timeout-minutes` 40 → 20 (sem a criação do RDS).
- [x] `k8s/overlays/aws/kustomization.yaml`: imagem `ghcr.io/workshop-ms-soat17/workshop-management-system`. O
      `newTag` continua o da fase 2; o guia manda trocá-lo por um SHA da Organization antes de um deploy manual (o
      `cd-aws.yml` sempre sobrescreve).
- [x] `ci.yml` e `cd.yml`: cache de `~/.m2/wrapper` (D17).
- [x] Documentação: `docs/setup/aws-academy.md`, `docs/operations/ci-cd.md`, `docs/architecture/overview.md` e
      `README.md`. Extra: 5 links do `docs/learning/glossario.md` que apontavam para `infra/aws/` passaram a apontar
      para os repositórios de infra; comentários `aws-academy` → `hml` nos `.example` do overlay.
- [x] ADR-010: nota de correção sobre o nome do bucket (D12).
- [x] `./mvnw verify` verde.

Verificação: `git grep -n "infra/aws"` só aponta para specs históricas da fase 2 e para esta feature; `./mvnw verify`
→ `BUILD SUCCESS`.

Evidência: `./mvnw -B verify` → 936 testes, 0 falhas, 0 erros, 0 ignorados, `BUILD SUCCESS` em 2m47s. `git grep
"infra/aws"` fora de `docs/features`, `docs/adr` e `docs/rfc` só encontra o verbete histórico do `subtree split` no
glossário.

Commits sugeridos: `refactor(platform): consume aws infrastructure from the infra repositories` e
`docs(platform): point aws setup and ci-cd guides to the infra repositories`

### CP6 — PRs com o lab desligado

**Status: Completed (2026-12-12).**

Fica **antes** do Start Lab de propósito: é a única forma de provar o pulo do plano (D3).

- [x] Push e PR das três branches para a `dev` (com pedido do Santiago). Push feito em 2026-12-12: commits
      `b46d387`/`d0c6f7e` (`infra-k8s`, do Santiago), `27175ca` (`infra-db`, do Santiago), `9157c53`/`724d6c1` (app).
      PRs: `workshop-infra-k8s#1`, `workshop-infra-db#1`, `workshop-management-system#3`.
- [x] `infra-k8s` e `infra-db`: `Terraform static checks` verde; `plan` verde com o aviso "plano pulado".
      Evidência: runs `49006412575` (`infra-k8s`) e `49006478931` (`infra-db`): static `success`, plan `success` com
      o aviso de pulo (conferido pelo Santiago no Summary), `apply` e `destroy` `skipped` (evento `pull_request`).
- [x] PR de teste no `infra-k8s` com um erro de `fmt` → `static` vermelho; fechar sem merge. Feito em 2026-12-12
      durante o CP8 (branch `test/platform-fmt-check`, alinhamento do `=` removido em `variables.tf`), PR fechado e
      branch apagada.
- [x] App: `CI` (`Quality gate`) verde. Evidência: run `49006517567`.

Verificação: links dos runs e print do aviso de pulo no resumo da execução.

### CP7 — 🔌 Configuração da Organization

**Status: Completed (2026-12-12).** Evidência do último item: re-run do `plan` no `infra-k8s#1` → `Plan: 17 to add,
0 to change, 0 to destroy.`, artefato `terraform-plan` com `<conta>` no ARN da `LabRole` e `***` no log; re-run do
`plan` no `infra-db#1` → vermelho em `Check that workshop-infra-k8s was applied` (D7 provada no `plan`). Conferido
pelo Santiago.

- [x] Start Lab; credenciais em AWS Details (nunca no chat).
- [x] Bucket do state pelo `bootstrap/README.md`; nome registrado na variable `TF_STATE_BUCKET` da Organization.
      Bucket criado no CloudShell em 2026-12-12: `workshop-tfstate-d3e51927`.
- [x] Secrets da Organization `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` e `AWS_SESSION_TOKEN`, visíveis aos 4
      repositórios; conferir a variable `AWS_REGION`. Achado: no plano Free, o *Repository access* oferece
      **Public repositories** (não "All repositories"), porque secrets da Organization não chegam a repositórios
      privados; os 4 são públicos. Texto corrigido no CP11 (README e `bootstrap/README.md` do `infra-k8s`,
      `docs/setup/aws-academy.md`; o README do `infra-db` só aponta para o do `infra-k8s`).
- [x] **Precedência:** conferir que nenhum dos 4 repositórios tem `AWS_*` no nível do repositório ou do environment.
      Conferido pelo Santiago: nenhum `AWS_*` sobrando.
- [x] Environment `hml` do app: `APP_SECURITY_JWT_SECRET`, `APP_SECURITY_ESTIMATE_GATEWAY_HMAC_SECRET` e
      `AWS_ALLOWED_CIDR` (segredos novos gerados com `RandomNumberGenerator`; HMAC guardado pelo Santiago para o
      Postman).
- [x] Re-executar o job `plan` do PR do `infra-k8s` → plano com o resumo e o artefato `plan.txt`, sem o número da
      conta.

Verificação: telas de secrets e variables (só os nomes aparecem); `plan.txt` baixado e conferido.

### CP8 — 🔌 Ensaio de provisionamento e deploy

**Status: Completed (2026-12-12).**

- [x] Merge dos PRs de infra na `dev`.
- [x] Ordem errada: dispatch de `apply` do `infra-db` → erro D7, sem recursos criados.
- [x] Dispatch a partir de uma branch de teste → recusado pelo environment `hml` (`feat/platform-terraform-pipeline`,
      `action = destroy` com `confirm` errado, para que nada fosse tocado mesmo se o environment falhasse).
- [x] Dispatch de `apply` do `infra-k8s` a partir da `dev` → verde (cerca de 15 min).
- [x] Dois dispatches seguidos → o segundo espera o primeiro (concorrência): segundo run em espera no grupo
      `terraform-hml`.
- [x] Dispatch de `apply` do `infra-db` a partir da `dev` → verde (depois da correção).
      **Defeito encontrado (2026-12-12):** o primeiro run falhou com `No value for required variable "state_bucket"`. O workflow configurava o bucket do backend,
      mas não a variável lida pelo `terraform_remote_state` (a technical-spec previa o `-var`; faltou na
      implementação). O `plan` do PR não pegou porque a D7 o parou antes do Terraform. Correção: `TF_VAR_state_bucket`
      no `env` do workflow (commit `b6cec47`, branch `fix/platform-db-state-bucket-var`).
- [x] Merge do PR do app na `dev`; dispatch do `cd-aws.yml` → smoke test verde. Evidência: `Check database contract`
      encontrou o `workshop-db`; ARN do cluster mascarado no `update-kubeconfig`; smoke test (readiness, login, `GET
      /api/service-orders` = 200) verde; `Revoke runner access` verde.
- [x] Promoção `dev` → `main` dos dois repositórios de infra → `apply` automático verde, sem mudanças. Evidência:
      PRs `main` ← `dev` com `plan` = `No changes`; `apply` automático (push na `main`) com `0 added, 0 changed, 0
      destroyed` no `infra-k8s` e depois no `infra-db`.

Verificação: links dos runs; `No changes` no `apply` da `main`.

### CP9 — 🔌 Destruição e falhas

**Status: Completed (2026-12-14).**

- [x] `destroy` com `confirm` errado → recusado no primeiro passo.
- [x] `destroy` do `infra-k8s` com o banco vivo → recusado pela guarda D8.
- [x] `destroy` do `infra-db` → verde (namespace, app e load balancer removidos).
- [x] `destroy` do `infra-k8s` → verde.
- [x] Console: EKS, RDS, NAT Gateway, Elastic IP e load balancers vazios. Evidência (CloudShell, 2026-12-12):
      `eks list-clusters` → `{"clusters": []}`; RDS, NAT, EIP, instâncias EC2 e ELB clássico → `[]`. Bucket
      `workshop-tfstate-d3e51927` mantido de propósito.
- [x] Depois de encerrar a sessão do lab: dispatch de **`destroy`** (`confirm = hml`) → erro de credenciais no passo
      2. `destroy`, e não `apply`, porque com a credencial ainda válida um `apply` recriaria o ambiente inteiro; um
      `destroy` sem recursos não faz nada. Evidência (2026-12-14, `infra-k8s`, `dev`, secrets de 12/12 vencidos):
      `TF_STATE_BUCKET` passou; `Check configuration and credentials` falhou em 3 s com "Lab credentials expired or
      missing: Start Lab and update the organization secrets"; nenhum passo do Terraform executou.

Verificação: links dos runs e prints do console sem dados pessoais.

### CP10 — Rulesets com check obrigatório

**Status: Completed (2026-12-14).**

- [x] Ruleset `protect-dev-main` do `infra-k8s` e do `infra-db` exigindo `Terraform static checks` (2026-12-14, sem
      *Require branches to be up to date*: trabalho solo, só forçaria rebase a cada PR).
- [x] PR `docs/platform-org-secrets-access` do `infra-k8s` mostra `Terraform static checks` como **Required**
      (2026-12-14, conferido pelo Santiago). No `infra-db`, a configuração é idêntica; a prova visual fica para o
      próximo PR natural (passo 4), sem PR artificial só para testar.

Verificação: print do ruleset; um PR novo mostra o check como `Required`.

### CP11 — Segurança, documentação e encerramento

**Status: Completed (2026-12-14).**

- [x] *Repository access* = **Public repositories** documentado (achado do CP7) e linha > 120 do CP8 quebrada.
- [x] Revisão de logs: buscar o número da conta, `arn:aws`, o e-mail e o IP nos logs dos runs dos CP6–CP9.
      Feita **por amostragem de risco** (2026-12-14): o número da conta só aparece nos ARNs que o `plan` imprime
      (reimpressos pelo `apply`/`destroy`) e no `update-kubeconfig`; todos os runs passam pelo mesmo `add-mask`
      (`terraform.yml` dos dois repositórios, nos jobs que tocam a AWS) e descartam a saída do
      `get-caller-identity`. Amostra: `plan` do `infra-k8s#1` (re-run do CP7) → `arn:aws:iam::***:role/LabRole`,
      30 máscaras, 0 números de 12 dígitos, 0 e-mails, IPs só em CIDRs da VPC/`0.0.0.0/0`; `CD AWS` do app (run
      `49019023292`) → `arn:aws:eks:us-east-1:***:cluster/workshop`, 0 números de conta/e-mails, hostname do
      load balancer exposto (ver tabela). Somada ao `plan.txt` do CP7. Os demais runs não foram lidos linha a linha
      (risco residual aceito).
- [x] Tabela de revisão de segurança (abaixo) preenchida (2026-12-14): nenhum achado crítico/alto em aberto.
- [x] Glossário (drift, teste com pior caso inofensivo, revisão por amostragem de risco), lista de justificativas do
      vídeo e arquivo de continuidade atualizados.
- [x] `./mvnw verify` verde no app (2026-12-14, branch `docs/platform-terraform-pipeline-closure`, 936 testes).
- [x] Status da feature `Implemented` (2026-12-14).

## Revisão de segurança

| Item | Achado | Mitigação | Status |
|---|---|---|---|
| Validação de entrada e mass assignment | Inputs do `workflow_dispatch` (`action`, `confirm`) | Valores fixos validados no primeiro passo; chegam ao script só por `env:` | Resolvido (CP9: `confirm` errado recusado) |
| Autenticação e autorização | Quem pode aplicar ou destruir | Environment `hml` só para `dev`/`main`; PRs de fork sem secrets; sem `pull_request_target` | Resolvido (CP8: dispatch de branch de teste recusado) |
| Exposição de dados de cliente/veículo/operação | — | N/A: a pipeline não lê nem grava dados de negócio | N/A |
| Segredos, credenciais e logs sensíveis | Número da conta no `role_arn` do plano e do `apply`; state com a senha do RDS | `add-mask` (D14); `sed` no artefato (D15); sem `tfplan` binário (D4); state lido só via `jq`; revisão de logs no CP11 | Resolvido (CP11: amostragem por risco; residual aceito) |
| Hostname do load balancer no log público | `<nome>.us-east-1.elb.amazonaws.com` no smoke test do `CD AWS` | Não identifica a conta; acesso restrito ao `AWS_ALLOWED_CIDR`; LB destruído ao fim de cada sessão; no passo 5 a app sai da internet (NLB interno, ADR-009) | Aceito (baixo) |
| Precedência de secrets | Um `AWS_*` antigo no repositório ou environment esconderia o da Organization | Conferência no CP7; regra documentada nos READMEs e no guia | Resolvido (CP7: nenhum `AWS_*` sobrando) |
| SQL, persistência e migrations | Banco renomeado para `workshop_hml` | Banco recriado a cada sessão; o Flyway cria o schema; sem migration nova | Resolvido (CP8: smoke test verde) |
| Respostas de erro | Mensagens dos guards | Mensagens dizem o que fazer, sem ARN, endpoint ou número da conta | Resolvido (CP9: "Lab credentials expired or missing", D7, D8) |
| Dependências novas | `actions/cache`, `actions/upload-artifact` | Actions oficiais fixadas por SHA; Terraform e providers fixados pelo lock | Resolvido |
| Abuso de endpoints | — | N/A: nenhum endpoint novo ou alterado | N/A |
| Destruição acidental | `destroy` disparado por engano | Só manual, com `confirm == "hml"`, e guarda de ordem (D8) | Resolvido (CP9: D8 recusou o destroy com o banco vivo) |

## Evidências de verificação

Preenchidas ao fim de cada checkpoint (comandos, saídas resumidas, links dos runs).

## Rollback ou recuperação

- **Pipeline com defeito:** o PR não é mergeado (as branches `dev`/`main` dos repositórios de infra continuam sem
  workflow), ou um PR de correção é aberto. O Terraform ainda pode rodar no PC, com o mesmo bucket e a mesma chave,
  enquanto a pipeline é corrigida.
- **Lock preso:** `terraform force-unlock <ID>` no PC com as credenciais da sessão (README de cada repositório).
- **`apply` interrompido:** rodar o `apply` de novo. O Terraform retoma a partir do state.
- **`destroy` interrompido ou recurso órfão:** rodar o `destroy` de novo. Se ainda sobrar algo, apagar no console na
  ordem da fase 2 (load balancer → NAT → EIP → IGW → VPC).
- **App:** a remoção de `infra/aws/` é revertida com `git revert` do commit do CP5. O código continua nos repositórios
  de infra de qualquer forma.

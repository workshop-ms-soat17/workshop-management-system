# Especificação Técnica: Terraform da infraestrutura AWS executado na pipeline

| Campo | Valor |
|---|---|
| Feature | `terraform-pipeline-delivery` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-12 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-12 |
| Especificação funcional | `./functional-spec.md` |

## Contexto e desenho

### Estado atual (conferido em 2026-12-12)

- `workshop-infra-k8s` e `workshop-infra-db` (branch `dev`) contêm só `main.tf`, `variables.tf`, `outputs.tf`,
  `versions.tf` e `.terraform.lock.hcl`, com conteúdo idêntico a `infra/aws/cluster` e `infra/aws/database` do app
  (a diferença é só o fim de linha). Não têm `.github/workflows/`, `.gitignore` nem `README.md`.
- O `.terraform.lock.hcl` traz só dois hashes `h1:` por provider, gerados no PC. Com `-lockfile=readonly`, o runner
  Linux pode recusar o provider se o hash de `linux_amd64` não estiver lá.
- As chaves de state são `aws/cluster.tfstate` e `aws/database.tfstate`. O bucket da conta atual ainda não existe
  (conta nova, passo 1a).
- O subnet usa `availability_zone` (nome), com o padrão `["us-east-1a", "us-east-1b"]`.
- O app mantém `infra/aws/{bootstrap,cluster,database}`. O `cd-aws.yml` aplica a stack `database` e usa o environment
  `aws-academy`, que existia no fork da fase 2 e não existe no repositório da Organization. O overlay
  `k8s/overlays/aws` aponta para `ghcr.io/santiagosilvestre/...`.
- Os pipelines do app usam `setup-java` com `cache: maven`, que guarda só `~/.m2/repository`. A distribuição do Maven
  baixada pelo Maven Wrapper (`~/.m2/wrapper`) não entra no cache, e foi esse download que falhou em 09/12.

### Escopo arquitetural

Nenhum bounded context é afetado: não há mudança em código Java, endpoints, migrations ou fronteiras Modulith. A
mudança é de plataforma, em três repositórios:

| Repositório | Mudança |
|---|---|
| `workshop-infra-k8s` | AZ ID, nova chave de state, `.gitignore`, README, `bootstrap/README.md` e pipeline `terraform.yml` |
| `workshop-infra-db` | Nova chave de state e leitura da chave do `infra-k8s`, banco `workshop_hml`, `.gitignore`, README e pipeline |
| `workshop-management-system` | Remove `infra/aws/`, o `cd-aws.yml` passa a só implantar a app, GHCR da Organization, cache do Maven Wrapper e documentação |

A ordem de dependência continua a da ADR-010: `infra-k8s` → `infra-db` → app.

### Estrutura de pastas

```
workshop-infra-k8s/                     workshop-infra-db/
├── .github/workflows/terraform.yml     ├── .github/workflows/terraform.yml
├── .gitignore                          ├── .gitignore
├── README.md                           ├── README.md
├── bootstrap/README.md   (movido)      ├── terraform.tfvars.example
├── main.tf  variables.tf               ├── main.tf  variables.tf
├── outputs.tf  versions.tf             ├── outputs.tf  versions.tf
└── .terraform.lock.hcl                 └── .terraform.lock.hcl
```

Os dois `terraform.yml` têm a mesma estrutura. O que muda entre eles são as checagens de pré-condição (D7 e D8).
Não há action reutilizável compartilhada entre os repositórios: com duas cópias pequenas, ela seria uma abstração
prematura.

### Decisões desta spec

| # | Decisão | Motivo |
|---|---|---|
| D1 | Um workflow `terraform.yml` por repositório de infra, com 4 jobs: `static`, `plan`, `apply` e `destroy` | Um arquivo por repositório é fácil de ler no vídeo. Os jobs separam o que precisa do lab do que não precisa |
| D2 | O check obrigatório é o job `static` (nome exibido `Terraform static checks`): `fmt -check`, `init -backend=false` e `validate`, sem credenciais | Um PR nunca fica bloqueado com o lab desligado (regra da spec funcional) |
| D3 | O job `plan` roda só em PR. Se `sts get-caller-identity` falhar, ele grava um `::warning::` e um resumo "plano pulado: lab desligado" e termina sem rodar o plano. O status fica verde, mas o pulo aparece no resumo e no aviso | O plano é informativo. Um job vermelho a cada PR fora do lab treinaria a ignorar falhas |
| D4 | Não há plano salvo (`-out`) reaproveitado no `apply`: o `apply` recalcula o plano | O arquivo de plano contém os mesmos valores sensíveis do state (senha do RDS). Num repositório público, ele não pode virar artefato. O risco de divergência entre o plano do PR e o `apply` é aceito, porque há um desenvolvedor e um ambiente |
| D5 | Gatilhos: `pull_request` (`dev`, `main`) → `static` + `plan`; `push` na `main` → `static` + `apply`; `workflow_dispatch` com `action` (`apply` ou `destroy`) e `confirm` → `apply` ou `destroy` | Option C da ADR-010 |
| D6 | `apply` e `destroy` usam o environment `hml`, que só aceita as branches `dev` e `main`, e o grupo de `concurrency` fixo `terraform-hml`, com `cancel-in-progress: false` | O environment recusa outras branches. A concorrência enfileira, em vez de cancelar, um `apply` em andamento (um cancelamento deixa lock e recursos pela metade) |
| D7 | Pré-condição do `infra-db` (`plan` e `apply`): ler `infra-k8s/terraform.tfstate` do bucket e exigir o output `cluster_name` (`jq -e`). Sem ele, a execução falha com "aplique workshop-infra-k8s primeiro" | O erro nativo do `terraform_remote_state` ("Unsupported attribute") não diz o que fazer. A leitura vai direto para o `jq` e não é impressa |
| D8 | Guarda do `destroy` do `infra-k8s`: recusar se o state do `infra-db` ainda tiver recursos ou se houver load balancer (ELB clássico ou `elbv2`) na VPC do projeto | Um RDS ou um load balancer criado pelo Kubernetes que sobre impede apagar a VPC e deixa recursos órfãos (lição da fase 2) |
| D9 | O `destroy` do `infra-db` remove a app: o namespace `workshop` pertence a essa stack, e apagá-lo apaga o Service `LoadBalancer`. O finalizer do Service só libera a exclusão depois que o load balancer da AWS some. Por isso, "aplicação → banco" é uma única execução | Evita um workflow de *undeploy* só para isso. A guarda D8 cobre um load balancer que ainda esteja sendo apagado |
| D10 | `destroy` exige `confirm == "hml"`, validado no primeiro passo, antes de qualquer credencial ser usada | Regra da spec funcional |
| D11 | Chaves de state novas: `infra-k8s/terraform.tfstate` e `infra-db/terraform.tfstate` | Uma chave por repositório (ADR-010). O bucket é novo, então não há state a migrar |
| D12 | O nome do bucket continua com **sufixo aleatório** (`workshop-tfstate-<8 hex>`), guardado na variable da Organization `TF_STATE_BUCKET` | Desvio da ADR-010, que diz "nome derivado do número da conta": variables aparecem sem máscara nos logs públicos, e o número da conta não pode aparecer. A ADR-010 recebe uma nota de correção na implementação |
| D13 | Subnets por `availability_zone_id` com o padrão `["use1-az1", "use1-az2"]`. A variável muda de `availability_zones` para `availability_zone_ids` | O ID da zona é igual em todas as contas, e o nome não (RFC-003). `use1-az3` não aceita EKS nem VPC Link |
| D14 | Máscara de identificadores: antes de qualquer comando Terraform com credencial, o número da conta é obtido com `sts get-caller-identity --query Account` dentro de uma variável e registrado com `::add-mask::` | O plano e o `apply` do cluster mostram o `role_arn` da `LabRole`, que contém o número da conta. Com a máscara, o GitHub troca o valor por `***` em todo o log |
| D15 | O plano do PR vai para o resumo da execução (contagem "X to add, Y to change, Z to destroy") e para um artefato `plan.txt` (`terraform show -no-color`), com o número da conta trocado por `<conta>` via `sed`, retenção de 7 dias | O `add-mask` só vale para o log, não para artefatos. Artefatos de repositório público podem ser baixados por qualquer usuário logado |
| D16 | Lock file com hashes de `linux_amd64`, `windows_amd64` e `darwin_arm64` (`terraform providers lock -platform=...`), e `init -lockfile=readonly` na pipeline | A pipeline usa exatamente as versões revisadas e nunca reescreve o lock silenciosamente |
| D17 | Cache dos providers: `TF_PLUGIN_CACHE_DIR` com `actions/cache`, chave = hash do `.terraform.lock.hcl`. No app, `actions/cache` de `~/.m2/wrapper`, chave = hash de `.mvn/wrapper/maven-wrapper.properties`, em `ci.yml` e `cd.yml` | Foram 3 falhas de rede em 09/12 (download do Maven e timeout no Terraform Registry) |
| D18 | Terraform `1.16.6` e actions fixadas por SHA de commit, com a versão em comentário, como já é feito nos workflows do app | Mesma regra da fase 2. Os SHAs de `actions/cache` e `actions/upload-artifact` são conferidos no repositório oficial na implementação |
| D19 | Banco `workshop_hml` (`database_name` padrão) | ADR-010 e spec funcional. O banco é recriado a cada sessão, então não há dado a migrar |
| D20 | No app, o `cd-aws.yml` continua só com `workflow_dispatch` nesta feature. O gatilho automático na `main` e o smoke test pela URL do Gateway entram no passo 5 (ADR-009) | O smoke test muda de endereço no passo 5 (o Service deixa de ser público). Ligar o gatilho agora faria o mesmo trabalho duas vezes. A exigência "deploy automático na `main`" já é atendida pelos repositórios de infra nesta feature |

## Interfaces e fluxo de dados

### Configuração da Organization e dos repositórios

| Nível | Nome | Tipo | Valor |
|---|---|---|---|
| Organization | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` | Secret | Credenciais da sessão do lab (AWS Details), atualizadas a cada Start Lab |
| Organization | `AWS_REGION` | Variable | `us-east-1` (já existe, confirmar na tela) |
| Organization | `TF_STATE_BUCKET` | Variable | Nome do bucket criado pelo `bootstrap/README.md` |
| App, environment `hml` | `APP_SECURITY_JWT_SECRET`, `APP_SECURITY_ESTIMATE_GATEWAY_HMAC_SECRET`, `AWS_ALLOWED_CIDR` | Secret | Como no `aws-academy` da fase 2 |

**Precedência:** um secret com o mesmo nome no environment ou no repositório **esconde** o da Organization
(environment > repositório > Organization). Nenhum `AWS_*` pode existir nos níveis de repositório ou de environment,
senão uma credencial vencida esconde a nova sem dar erro. Essa conferência faz parte do checkpoint de configuração.

### Contrato entre repositórios (outputs do state)

O `infra-k8s` mantém os outputs atuais, que o `infra-db` consome sem mudança de nome: `region`, `cluster_name`,
`cluster_endpoint`, `cluster_ca_certificate`, `cluster_security_group_id`, `vpc_id` e `private_subnet_ids`. Renomear
um desses outputs quebra o `infra-db`, então qualquer mudança neles é tratada como mudança de contrato e vai no mesmo
PR que ajusta o consumidor.

O `infra-db` lê a chave `infra-k8s/terraform.tfstate` (D11) e continua publicando no cluster o ConfigMap e o Secret
`workshop-db`. Esse é o contrato com a app e não muda de nome.

### Workflow `terraform.yml`

```
pull_request (dev, main) ──▶ static ──▶ plan  (pula com aviso se as credenciais não forem válidas)
push (main) ───────────────▶ static ──▶ apply (environment hml)
workflow_dispatch ─────────▶ action=apply   ──▶ apply   (environment hml; só dev/main)
  inputs: action, confirm    action=destroy ──▶ destroy (confirm == "hml"; environment hml)
```

Passos de `apply` e `destroy`, em ordem:

1. validar os inputs (`confirm`, no `destroy`), sem tocar na AWS;
2. `aws sts get-caller-identity > /dev/null`: se falhar, `::error::` "credenciais do lab vencidas: atualize os secrets
   da Organization";
3. mascarar o número da conta (D14);
4. checar a pré-condição: D7 no `infra-db`; D8 no `destroy` do `infra-k8s`;
5. `terraform init -input=false -lockfile=readonly -backend-config="bucket=$TF_STATE_BUCKET"`;
6. `terraform apply` ou `terraform destroy` com `-auto-approve -input=false -lock-timeout=5m`. O `infra-db` passa
   `-var="state_bucket=$TF_STATE_BUCKET"`;
7. resumo da execução: o que foi feito e os outputs não sensíveis (`cluster_name`, `namespace`). Nunca endpoints,
   ARNs ou o comando `update-kubeconfig` com o número da conta.

Todos os jobs usam `permissions: contents: read`, `shell: bash` (com `-eo pipefail`) e `timeout-minutes` (`static` 10,
`plan` 15, `apply`/`destroy` 40, porque o EKS leva cerca de 12 minutos e o RDS cerca de 6). Inputs do
`workflow_dispatch` chegam aos scripts só por `env:`, nunca interpolados no script (injeção de comando).

### Mudanças no app

- Apagar `infra/aws/` inteiro. O `bootstrap/README.md` vai para o `infra-k8s`, com a chave de state atualizada.
- `cd-aws.yml`:
  - environment `aws-academy` → `hml`;
  - remover os passos `Set up Terraform` e `Deploy database`, e a variável `TF_STATE_BUCKET`;
  - em `Check preconditions`, depois do `update-kubeconfig`, checar `kubectl get configmap workshop-db -n workshop`.
    Sem ele, `::error::` "aplique workshop-infra-db primeiro";
  - o comentário de pré-condição passa a citar os dois repositórios de infra.
- `k8s/overlays/aws/kustomization.yaml`: `newName` → `ghcr.io/workshop-ms-soat17/workshop-management-system`.
- `ci.yml` e `cd.yml`: cache de `~/.m2/wrapper` (D17).
- Documentação: `docs/setup/aws-academy.md`, `docs/operations/ci-cd.md` e `docs/architecture/overview.md`, que
  citam `infra/aws`; `README.md`, com o link para os repositórios de infra; e a nota de correção na ADR-010 (D12). Referências a
  `infra/aws` em specs da fase 2 ficam como estão, porque são registro histórico.

### Tradução de falhas

| Situação | Onde é detectada | Mensagem / efeito |
|---|---|---|
| Código mal formatado ou inválido | `static` | Check obrigatório vermelho, PR bloqueado |
| Lab desligado no PR | `plan`, passo de credenciais | `::warning::` e resumo "plano pulado"; job verde |
| Credenciais vencidas em `apply`/`destroy` | Passo 2 | `::error::` "atualize os secrets da Organization"; nada alterado |
| `TF_STATE_BUCKET` vazio | Validação de inputs | `::error::` "TF_STATE_BUCKET não definido" |
| `infra-db` antes do `infra-k8s` | D7 | `::error::` "aplique workshop-infra-k8s primeiro"; nada alterado |
| `destroy` sem confirmação correta | Passo 1 | `::error::` "digite hml para confirmar"; nada alterado |
| `destroy` do cluster com banco ou load balancer vivo | D8 | `::error::` "destrua workshop-infra-db primeiro" ou "load balancer ainda existe na VPC" |
| Dispatch a partir de outra branch | Environment `hml` | GitHub recusa o job antes de liberar os secrets |
| Lock preso depois de falha | `-lock-timeout=5m` esgotado | Erro do Terraform com o ID do lock; procedimento `force-unlock` no README |
| App sem banco provisionado | `cd-aws.yml`, `Check preconditions` | `::error::` "aplique workshop-infra-db primeiro" |

## Persistência e dados de bootstrap

- Não há migration Flyway nem mudança de schema da aplicação. O banco físico passa a se chamar `workshop_hml` (D19),
  e o Flyway cria as tabelas nele no primeiro start da app, como já faz hoje.
- Classificação de seed: **nenhum seed necessário**. Nenhum dado de negócio é criado pela infraestrutura. O overlay
  AWS continua com `APP_SEED_ENABLED=false`.
- O state do Terraform fica no S3 (versionado, criptografado, sem acesso público), nunca no git. Os `.gitignore` dos
  repositórios de infra reproduzem as regras de Terraform do `.gitignore` do app: `.terraform/`, `*.tfstate*`,
  `*.tfplan` e `*.tfvars` (exceto `*.tfvars.example`). O `.terraform.lock.hcl` é versionado.

## Segurança e operação

- **Credenciais:** só as STS da sessão, como secrets da Organization (D12 e "Precedência"). Sem OIDC e sem chave
  permanente (L2). A `LabRole` é a única role, e nenhuma role de IAM é criada.
- **Fronteira de branches:** `apply` e `destroy` só pelo environment `hml` (`dev` e `main`). PRs de forks não recebem
  secrets, então o `plan` deles é pulado. `pull_request_target` não é usado.
- **Logs e artefatos públicos:** número da conta mascarado (D14) e trocado no artefato (D15); a saída de
  `get-caller-identity` é descartada; o state é lido só via `jq`, nunca impresso; outputs sensíveis continuam
  `sensitive` (a senha vive só no state e no Secret do Kubernetes); nenhum `tfplan` binário vira artefato (D4).
- **Revisão de logs:** depois do ensaio, buscar nos logs das execuções o número da conta, `arn:aws`, o e-mail e o IP.
  Qualquer ocorrência bloqueia o checkpoint até ser corrigida.
- **Custo:** cerca de US$ 0,27/h com cluster e banco ligados (RFC-003). Todo ensaio termina com `destroy` e a
  conferência no console: EKS, RDS, NAT, EIP e ELB vazios.
- **Recuperação:**
  - Lock preso: `terraform force-unlock <ID>` no PC com as credenciais da sessão (documentado no README).
  - Destroy interrompido: rodar o `destroy` de novo (idempotente). Se ainda sobrar algo, apagar manualmente na ordem
    da fase 2 (NAT → EIP → IGW → VPC).
- **Dependências novas:** nenhuma biblioteca. Só as actions oficiais `actions/cache` e `actions/upload-artifact`,
  fixadas por SHA.
- **Rollout:**
  1. PR no `infra-k8s` → merge na `dev` → dispatch de `apply` a partir da `dev`;
  2. o mesmo no `infra-db`;
  3. PR no app → `cd-aws.yml` a partir da `dev`;
  4. promoção `dev` → `main` dos dois repositórios de infra, com o lab ligado (o push na `main` aplica de novo e não
     deve mudar nada);
  5. `destroy` na ordem.

  O check obrigatório só pode ser marcado no ruleset depois de rodar uma vez, por isso entra por último (subpasso
  3.7).

## Estratégia de testes

- **Java:** não há mudança em código Java. `./mvnw verify` continua verde, `ModuleStructureTest` não é afetado e a
  cobertura não muda.
- **Estático (todo PR):** `terraform fmt -check -recursive` e `terraform validate` nos dois repositórios, rodados
  também no PC antes do PR.
- **Ensaio no lab:** cada critério de aceite da spec funcional tem uma evidência:

| Critério | Evidência |
|---|---|
| PR mal formatado reprovado | PR de teste com um espaço fora do `fmt` → `Terraform static checks` vermelho; PR fechado sem merge |
| PR com lab desligado | PR aberto antes do Start Lab → `static` verde, `plan` com aviso de pulo |
| PR com lab ligado | `plan` com resumo e artefato `plan.txt` sem o número da conta |
| Ruleset exige o check | Tela do ruleset dos dois repositórios |
| Dispatch de outra branch recusado | Dispatch a partir de uma branch de teste → recusado pelo environment |
| Ordem errada | Dispatch de `apply` do `infra-db` com o lab recém-aberto → erro D7 sem recursos criados |
| Provisionamento | `apply` do `infra-k8s` e depois do `infra-db` a partir da `dev`, ambos verdes |
| Deploy da app | `cd-aws.yml` verde, com smoke test passando, usando o RDS do `infra-db` |
| Promoção | Merge `dev` → `main` → `apply` automático verde, sem mudanças |
| Destroy sem confirmação | Dispatch com `confirm` errado → recusado no passo 1 |
| Destroy fora de ordem | `destroy` do `infra-k8s` com o banco vivo → recusado pela guarda D8 |
| Destroy completo | `destroy` do `infra-db` e depois do `infra-k8s` → console sem EKS, RDS, NAT, EIP e ELB |
| Credenciais vencidas | Dispatch depois de encerrar a sessão → erro no passo 2 |
| Concorrência | Dois dispatches de `apply` seguidos → o segundo fica `Pending` até o primeiro terminar |
| Logs sem dados sensíveis | Busca nos logs (ver "Revisão de logs") sem ocorrências |

As evidências (links dos runs e prints sem dados pessoais) ficam no `implementation-plan.md`.

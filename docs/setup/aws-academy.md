# Ambiente AWS Academy (EKS + RDS + Terraform)

Este guia leva a mesma imagem e os mesmos manifestos base do [ambiente local](local-kubernetes.md) para a AWS, dentro
do **AWS Academy Learner Lab**. Desde a fase 3, a infraestrutura e a Lambda de login moram em repositórios próprios, e o
Terraform roda nas pipelines deles (ADR-010):

| Repositório | Cria |
| --- | --- |
| [`workshop-infra-k8s`](https://github.com/workshop-ms-soat17/workshop-infra-k8s) | Rede (VPC, subnets, NAT), cluster EKS, node group, `metrics-server`, HTTP API (API Gateway), VPC Link e NLB interno |
| [`workshop-infra-db`](https://github.com/workshop-ms-soat17/workshop-infra-db) | RDS MySQL, namespace `workshop`, ConfigMap/Secret `workshop-db` e a senha do leitor da Lambda |
| Este repositório (`cd-aws.yml`) | A aplicação: Kustomize do overlay `k8s/overlays/aws` e smoke test |
| [`workshop-auth-lambda`](https://github.com/workshop-ms-soat17/workshop-auth-lambda) | Login do cliente por CPF: Lambda e rota `POST /auth/customer` |

A aplicação não tem endereço público: todo acesso externo passa pelo API Gateway, por HTTPS. O desenho está na
[visão geral da arquitetura, seção 4.2](../architecture/overview.md#42-aws-academy-eks--rds). A decisão de ter os dois
ambientes está na [ADR-008](../adr/ADR-008-estrategia-de-ambientes-kind-local-e-aws.md), e a divisão em repositórios,
na [ADR-010](../adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md).

> **Cada hora ligada consome crédito do lab (≈ US$ 0,28/h), e parte dos recursos continua cobrando depois que a
> sessão expira.** Termine sempre com a [etapa 7](#7-destruir) e a conferência. O orçamento do lab é de US$ 50; se ele
> estourar, o ambiente e todo o trabalho dentro dele são perdidos.

## Resumo

| # | Etapa | Onde | Tempo medido |
| --- | --- | --- | --- |
| 0 | Credenciais da sessão | Secrets da Organization (e `~/.aws/credentials`, se for usar `kubectl` no PC) | — |
| 1 | Bucket do state (uma vez por conta) | [`bootstrap/README.md`](https://github.com/workshop-ms-soat17/workshop-infra-k8s/blob/dev/bootstrap/README.md) do `workshop-infra-k8s`, no CloudShell | < 1 min |
| 2 | Criar rede e cluster | `workshop-infra-k8s` → **Actions → Terraform → Run workflow** (`apply`) | ~16 min |
| 3 | Criar o banco | `workshop-infra-db` → **Actions → Terraform → Run workflow** (`apply`) | ~7 min |
| 4 | Implantar a aplicação | Este repositório → **Actions → CD AWS → Run workflow**, ou merge na `main` | ~2 min no disparo manual; na `main`, some testes e imagem |
| 4b | Implantar a Lambda de login | `workshop-auth-lambda` → **Actions → Terraform → Run workflow** (`apply`) | ~5 min |
| 5 | Verificar | `kubectl get pods,svc,hpa -n workshop` | — |
| 6 | Usar | Postman, Swagger, Mailpit, teste de carga | — |
| 7 | Destruir e conferir | `destroy` do `workshop-auth-lambda`, do `workshop-infra-db` e do `workshop-infra-k8s`, nesta ordem | ~35 min |

Tempos medidos em 2026-12-17. Subida ≈ 30 min e destroy ≈ 35 min: reserve pelo menos 2 h de sessão e comece a destruir
com folga, antes de o lab expirar.

## Custo estimado

Estimativa apresentada antes do primeiro `apply` (us-east-1, preços sob demanda):

| Recurso | Para que serve | US$/hora |
| --- | --- | --- |
| Control plane do EKS | A API do Kubernetes do cluster | 0,100 |
| 2 × EC2 `t3.medium` | Os nodes onde os pods rodam | 0,083 |
| NAT Gateway | Saída dos nodes para a internet (puxar a imagem do GHCR) | 0,045 |
| NLB interno | Entrada da API, só a partir do API Gateway | 0,023 |
| RDS `db.t3.micro` | MySQL | 0,017 |
| 1 IPv4 público (NAT) | A AWS cobra cada IPv4 público | 0,005 |
| EBS (2 × 20 GiB dos nodes + 20 GiB do RDS) | Discos | 0,008 |
| S3 (state) | Poucos KB | ~0 |
| Lambda, HTTP API, VPC Link e SSM | Entrada e login por CPF; cobrança por uso, sem custo por hora | ~0 |
| **Total ligado** | | **≈ 0,28** |

Quando a sessão de 4 h expira, o lab **termina as instâncias EC2** (os nodes somem), mas control plane, NAT, load
balancer, RDS, IPs e discos continuam existindo e cobrando (≈ US$ 0,20/h). Esquecido uma semana, o ambiente
consumiria mais da metade do orçamento.

## Pré-requisitos

| Item | Exigência | Como verificar |
| --- | --- | --- |
| Sessão do Learner Lab | **Start Lab** com a bolinha verde | Página do lab |
| Acesso à Organization | Permissão para editar secrets e variables e disparar workflows | **Settings → Secrets and variables** |
| AWS CLI e kubectl | Só para verificar e usar o cluster pelo PC (etapas 5 e 6) | `aws --version`, `kubectl version --client` |
| Secrets do environment `hml` | Inclusive `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD`, a senha do `admin` na AWS | [CI/CD](../operations/ci-cd.md#entrega-na-aws-cd-awsyml) |

O Terraform não precisa estar instalado no PC: ele roda nas pipelines. No PC, ele só é usado em recuperação
(`force-unlock`, nos READMEs dos repositórios de infra).

## 0. Credenciais da sessão

As credenciais do Learner Lab são [temporárias](../learning/glossario.md#credenciais-temporárias-sts): valem só
durante a sessão e mudam a cada **Start Lab**.

1. Na página do lab, **AWS Details → AWS CLI → Show**. Nunca cole esses valores em chats, issues ou commits.
2. Na Organization `workshop-ms-soat17`: **Settings → Secrets and variables → Actions → Secrets**, atualize
   `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` e `AWS_SESSION_TOKEN`. Uma atualização vale para os 4 repositórios.
   Ao criar um secret, escolha *Repository access* = **Public repositories**: no plano Free da Organization, secrets
   e variables não chegam a repositórios privados, e os 4 repositórios são públicos.
3. Para usar `kubectl` no PC, copie o mesmo bloco para `~/.aws/credentials` (`%UserProfile%\.aws\credentials` no
   Windows), defina a região uma vez (`aws configure set region us-east-1`) e confira:

```powershell
aws sts get-caller-identity --query Arn --output text    # ...assumed-role/voclabs/...
```

> Use o PC (ou o **CloudShell** do console). O terminal embutido na página do lab usa outra role, que nega tudo:
> um `AccessDenied` ali **não** significa que o serviço está bloqueado.

Não crie secrets `AWS_*` no nível de um repositório ou de um environment: eles **escondem** os da Organization
(environment > repositório > Organization), e uma credencial vencida passa a ser usada sem aviso. Com a credencial
vencida, toda pipeline falha logo no início, com a mensagem "Start Lab and update the organization secrets", sem
efeito parcial.

## 1. Bucket do state

O state dos três repositórios com Terraform fica num bucket S3, com versionamento e trava por arquivo
([state remoto](../learning/glossario.md#state-remoto-backend-s3-e-use_lockfile)), cada um na sua chave
(`infra-k8s/`, `infra-db/` e `auth-lambda/terraform.tfstate`). O bucket é criado **uma vez por conta do lab** pela
AWS CLI, e não pelo Terraform, porque a SCP do lab nega uma leitura que o provider faz. O passo a passo e o motivo
estão no [`bootstrap/README.md`](https://github.com/workshop-ms-soat17/workshop-infra-k8s/blob/dev/bootstrap/README.md)
do `workshop-infra-k8s`.

Registre o nome impresso na variable `TF_STATE_BUCKET` da Organization (*Repository access* = **Public
repositories**), e confira a variable `AWS_REGION`
(`us-east-1`). O nome do bucket tem sufixo aleatório, e não o número da conta, porque variables aparecem sem máscara
nos logs públicos das pipelines.

## 2. Criar rede e cluster

No repositório [`workshop-infra-k8s`](https://github.com/workshop-ms-soat17/workshop-infra-k8s): **Actions →
Terraform → Run workflow**, branch `dev` (validação) ou `main`, `action` = `apply`. O merge de um PR na `main` faz o
mesmo automaticamente.

**Cria (36 recursos, tag `Stack = aws-cluster`):**

| Recurso | Detalhe |
| --- | --- |
| VPC `10.0.0.0/16` | DNS habilitado (os nodes resolvem o endpoint do RDS) |
| Internet Gateway | Entrada e saída da internet para as subnets públicas |
| 2 subnets públicas | `10.0.0.0/24` (`use1-az1`) e `10.0.1.0/24` (`use1-az2`): NAT |
| 2 subnets privadas | `10.0.10.0/24` e `10.0.11.0/24`: nodes, NLB interno, VPC Link e RDS, sem IP público |
| Elastic IP + NAT Gateway | Um só NAT (em `use1-az1`), para economizar crédito: saída dos nodes para a internet |
| 2 route tables + 4 associações | Pública → Internet Gateway; privada → NAT |
| Cluster EKS `workshop` | Kubernetes `1.35` (mesma versão do kind), endpoint público e privado, `upgrade_policy STANDARD`, acesso de admin para quem criou (access entry) |
| Node group `workshop-nodes` | 2 × `t3.medium` fixos (os **pods** escalam pelo HPA; os nodes não), um por AZ, nas subnets privadas |
| Add-on `metrics-server` | Fonte das métricas de CPU e memória do HPA |
| HTTP API `workshop-hml` + stage `$default` | Única entrada pública, com limite por rota e log de acesso (3 dias) |
| VPC Link + NLB interno + target group | Caminho do HTTP API até a porta `30080` dos nodes; cada security group só aceita o anterior |
| 3 rotas e 2 integrações | `POST /api/auth/login`, `ANY /api/{proxy+}` e `GET /health`; respondem `5xx` até a etapa 4 |

As zonas são escolhidas pelo **ID** (`use1-az1`, `use1-az2`), não pelo nome: a AWS embaralha os nomes por conta, e
`use1-az3` não aceita EKS nem VPC Link ([nome x ID de zona](../learning/glossario.md#nome-x-id-de-zona-de-disponibilidade)).
O cluster e os nodes usam a `LabRole` já existente no lab; a stack não cria roles de IAM (o lab proíbe).

**Verificar:** o resumo da execução mostra o nome do cluster. No PC:

```powershell
aws eks update-kubeconfig --region us-east-1 --name workshop   # grava o contexto em ~/.kube/config
kubectl get nodes -o wide     # 2 nodes Ready, IPs 10.0.10.x e 10.0.11.x, EXTERNAL-IP <none>
kubectl top nodes             # CPU e memória; "metrics not available yet" some em ~1 min
```

## 3. Criar o banco

No repositório [`workshop-infra-db`](https://github.com/workshop-ms-soat17/workshop-infra-db): **Actions → Terraform
→ Run workflow**, `action` = `apply`.

Esta stack lê as saídas do cluster pelo state remoto
([`terraform_remote_state`](../learning/glossario.md#terraform_remote_state)): VPC, subnets privadas, security group dos
nodes e endpoint do EKS. Por isso só funciona depois da etapa 2. Se for disparada antes, a pipeline para no início
com "workshop-infra-k8s is not applied in this lab session", sem criar nada.

**Cria (10 recursos, tag `Stack = aws-database`):**

| Recurso | Detalhe |
| --- | --- |
| Security group `workshop-rds` | Porta 3306 aceita **só** do security group dos nodes do EKS; nenhuma regra por IP |
| DB subnet group `workshop-db` | As 2 subnets privadas |
| Senha | `random_password` de 24 caracteres, sem caracteres especiais |
| RDS `workshop-mysql` | MySQL `8.4`, `db.t3.micro`, 20 GiB `gp3` criptografado, banco `workshop_hml`, sem acesso público, sem backup e sem snapshot final (ambiente descartável) |
| Namespace `workshop` | Do Terraform, não do Kustomize: um `kubectl delete -k` nunca apaga o banco |
| ConfigMap `workshop-db` | `DB_URL` com o endpoint do RDS e `sslMode=REQUIRED` (conexão criptografada) |
| Secret `workshop-db` | `DB_USERNAME=workshop_user`, `DB_PASSWORD` e `APP_CUSTOMER_AUTH_DB_READER_PASSWORD` |
| Senha do leitor + parâmetro SSM | A mesma senha vai para o Secret (a app cria o usuário) e para o SSM (a Lambda a lê) |

Os nomes `DB_URL`, `DB_USERNAME` e `DB_PASSWORD` são os mesmos do kind e do Docker Compose
([Configuração](configuration.md)). O banco se chama `workshop_hml` porque o projeto tem um ambiente único, o `hml`
(RFC-003).

**Verificar:**

```powershell
kubectl get configmap,secret -n workshop     # workshop-db nos dois
aws rds describe-db-instances --query "DBInstances[].[DBInstanceIdentifier,DBInstanceStatus]"   # available
```

## 4. Implantar a aplicação

### Pela pipeline (recomendado)

Com as etapas 2 e 3 concluídas, dispare **Actions → CD AWS → Run workflow** neste repositório. O workflow confere que
a infraestrutura das duas etapas existe, gera os segredos a partir do environment `hml` (inclusive o
`APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET`, segredo do emissor da Lambda de CPF, e a senha do `admin`), aplica o overlay
com a imagem do commit e faz o smoke test pelo API Gateway. O merge de um PR na `main` faz o mesmo, sem disparo manual.
Ele não cria nem altera infraestrutura. Configuração e detalhes:
[CI/CD](../operations/ci-cd.md#entrega-na-aws-cd-awsyml).

### Manualmente

Um arquivo local, ignorado pelo git:

```powershell
# Segredos da AWS: gere valores novos (instruções no próprio .example); nunca reaproveite os do ambiente local
Copy-Item k8s/overlays/aws/secrets.env.example k8s/overlays/aws/secrets.env
```

Sem `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD` nesse arquivo, a aplicação não sobe, de propósito (*fail-safe*): ela nunca
atende a internet com a senha do `admin` publicada no repositório.

```powershell
# Mapeamentos do simulador do fornecedor: criado fora do Kustomize, e não só com --dry-run
kubectl create configmap supplier-simulator-mappings -n workshop --from-file=docker/wiremock/mappings `
    --dry-run=client -o yaml | kubectl apply --server-side -f -

# Manifestos e espera pelo rollout
kubectl apply -k k8s/overlays/aws --server-side
kubectl rollout status deployment/workshop-app -n workshop --timeout=300s
```

- A imagem é a do `newTag` em `k8s/overlays/aws/kustomization.yaml`. O valor versionado,
  `set-by-deploy`, não existe no registry. Antes do deploy manual, troque-o, sem commitar, pelo SHA de um run verde do
  `cd.yml` **neste repositório da Organization** (a imagem precisa existir em `ghcr.io/workshop-ms-soat17` e já incluir
  a troca da senha do `admin`).
- `--server-side` não copia o Secret para a anotação `last-applied-configuration`, como faria o `apply` comum.

**Cria (Kustomize, `k8s/overlays/aws`):**

| Recurso | Detalhe |
| --- | --- |
| Deployment `workshop-app` | Imagem `ghcr.io/workshop-ms-soat17/workshop-management-system:<sha>`, perfil `default` **sem seeds**, mesmas probes e limites do local |
| Service `workshop-app` | `NodePort` fixo em `30080`, alcançado só pelo NLB interno |
| HPA `workshop-app` | 2 a 4 pods (2 sobrevivem à perda de um node), alvo de 70% de CPU, descida após 120 s |
| ConfigMap `workshop-app-config` e Secret `workshop-app` | Configuração e segredos da aplicação |
| Mailpit | Deployment + Service (acesso por túnel, ver etapa 6) |
| Simulador do fornecedor | Deployment + Service ClusterIP |

O load balancer é do `workshop-infra-k8s`, não do Kubernetes: a aplicação não cria nenhum recurso na AWS.

### 4b. Lambda de login por CPF

Só depois do `CD AWS`: é a aplicação que cria, no primeiro start, a view e o usuário somente-leitura usados pela
Lambda. No [`workshop-auth-lambda`](https://github.com/workshop-ms-soat17/workshop-auth-lambda): **Actions → Terraform
→ Run workflow**, `action` = `apply`.

- O environment `hml` daquele repositório precisa do secret `CUSTOMER_AUTH_JWT_SECRET`, com o **mesmo valor** do
  `APP_SECURITY_CUSTOMER_AUTH_JWT_SECRET` daqui. Com valores diferentes, o login responde `200` e a aplicação recusa o
  token com `401`.
- O `apply` termina com um smoke test que espera `401` para um CPF válido e não cadastrado: a resposta só sai depois de
  consultar o banco. `503` indica que a aplicação ainda não foi implantada.
- O resumo da execução mostra a URL da rota. Teste pelo Postman:
  [Login do cliente por CPF](../api/manual-testing.md#login-do-cliente-por-cpf-somente-aws).

## 5. Verificar

```powershell
kubectl get pods,svc,hpa -n workshop
aws apigatewayv2 get-apis --query "Items[?Name=='workshop-hml'].ApiEndpoint | [0]" --output text   # endereço
curl.exe <endereço>/health
```

Resultado esperado:

- 2 pods `workshop-app` em `1/1 Running`, um em cada node; prontos em ~1 min (o Flyway roda mais rápido no RDS do que
  no WSL2).
- `/health` responde `{"status":"UP"}` de qualquer IP. Logo após o deploy pode responder `5xx`, até o NLB aprovar os
  nodes: espere e repita.
- Nenhum load balancer público: `aws elbv2 describe-load-balancers --query "LoadBalancers[].Scheme"` mostra só
  `internal`.

## 6. Usar

| Serviço | Como acessar |
| --- | --- |
| API | `<endereço do API Gateway>/api` (HTTPS) |
| Swagger UI | Não é publicada pelo Gateway: `kubectl port-forward -n workshop service/workshop-app 8080:80` e abrir `http://localhost:8080/swagger-ui.html` |
| Mailpit | `kubectl port-forward -n workshop service/mailpit 8025:8025` e abrir `http://localhost:8025` |

**Postman.** Environment `AWS` com `baseUrl` = endereço do API Gateway, `adminPassword` e segredo HMAC só no *Current
value* e roteiro desde o início (o banco nasce sem seeds): passo a passo em
[Teste manual, "Outros ambientes"](../api/manual-testing.md#outros-ambientes-kind-e-aws).

**Teste de carga.** O mesmo [roteiro do HPA](../operations/load-testing-hpa.md#na-aws), rodando de dentro do cluster:
pela internet, o limite do Gateway barraria a carga antes de a aplicação escalar.

Resultado medido em 2026-10-24, ainda pelo load balancer público da fase 2: CPU média até 118%/70%, réplicas 2 → 3 → 4
(teto), 4887 requisições com 0,00% de falhas e p(95) de 367 ms; sem carga, voltou a 2 em ~2 min.

O `port-forward` prende o tráfego num único pod, o que não é problema para o Mailpit nem para a Swagger UI. Para usar a
API, prefira o Gateway, que distribui entre todos os pods prontos.

## 7. Destruir

A ordem importa: **Lambda → aplicação e banco → cluster**.

1. No `workshop-auth-lambda`: **Actions → Terraform → Run workflow**, `action` = `destroy`, `confirm` = `hml`. Leva
   ~20 min, quase tudo esperando a AWS liberar a interface de rede (ENI) da função. Não cancele: é normal.
2. No `workshop-infra-db`: **Actions → Terraform → Run workflow**, `action` = `destroy`, `confirm` = `hml`. Ele apaga
   o namespace `workshop` e, com ele, a aplicação. Em seguida, o RDS é apagado. A pipeline
   **recusa** o destroy enquanto a Lambda existir.
3. No `workshop-infra-k8s`: o mesmo, com `action` = `destroy` e `confirm` = `hml`. A pipeline **recusa** o destroy
   se o `workshop-infra-db` ainda tiver recursos ou se houver na VPC um load balancer que não seja o dele. O NLB
   interno, o VPC Link e o HTTP API são apagados aqui.

Por que essa ordem ([recurso órfão](../learning/glossario.md#ordem-de-destroy-e-recurso-órfão)):

- A Lambda tem uma regra no security group do RDS e uma ENI nas subnets privadas. Enquanto existirem, o security group
  e a VPC não podem ser apagados.
- A rota da Lambda pertence ao state do `workshop-auth-lambda`, mas fica no HTTP API do `workshop-infra-k8s`. Se a API
  sair antes, esse state aponta para algo que não existe mais.
- A stack do banco usa o cluster para apagar o namespace e os objetos dentro dele. Destruída depois do cluster, ela
  falha e deixa um state órfão, que pode esconder um RDS ainda cobrando.

**Conferência final** (no CloudShell ou no PC; todas as saídas devem ser `[]`):

```powershell
aws eks list-clusters
aws rds describe-db-instances --query "DBInstances[].DBInstanceIdentifier"
aws ec2 describe-nat-gateways --filter Name=state,Values=available,pending --query "NatGateways[].NatGatewayId"
aws ec2 describe-addresses --query "Addresses[].AllocationId"
aws ec2 describe-instances --filters Name=instance-state-name,Values=running,pending --query "Reservations[].Instances[].InstanceId"
aws elbv2 describe-load-balancers --query "LoadBalancers[].LoadBalancerName"
aws apigatewayv2 get-vpc-links --query "Items[].Name"
aws logs describe-log-groups --log-group-name-prefix /aws/apigateway/workshop --query "logGroups[].logGroupName"
aws lambda list-functions --query "Functions[?starts_with(FunctionName, 'workshop')].FunctionName"
aws apigatewayv2 get-apis --query "Items[].Name"
aws ec2 describe-network-interfaces --query "NetworkInterfaces[].NetworkInterfaceId"
aws ssm describe-parameters --query "Parameters[?starts_with(Name, '/workshop')].Name"
```

`aws eks list-clusters` responde `{"clusters": []}`. O bucket do state continua, de propósito (custa centavos);
remova-o só quando não for mais usar a AWS, como descrito no
[`bootstrap/README.md`](https://github.com/workshop-ms-soat17/workshop-infra-k8s/blob/dev/bootstrap/README.md).

## Problemas comuns

| Sintoma | Causa provável | O que fazer |
| --- | --- | --- |
| Pipeline falha em "Lab credentials expired or missing" | Sessão do lab expirou ou secrets da Organization não atualizados | Etapa 0 |
| Credencial atualizada, mas a pipeline continua com `ExpiredToken` | Um secret `AWS_*` antigo no repositório ou no environment esconde o da Organization | Apagar o secret do nível do repositório/environment |
| "Organization variable TF_STATE_BUCKET is not set" | Etapa 1 não registrou a variable | Etapa 1 |
| "workshop-infra-k8s is not applied in this lab session" | Banco disparado antes do cluster | Etapa 2, depois a etapa 3 |
| `CD AWS` falha em "ConfigMap workshop-db not found" | Banco não aplicado | Etapa 3 |
| `apply` da Lambda falha no smoke test com `503` | `CD AWS` ainda não rodou nesta sessão | Etapa 4, depois a 4b |
| Destroy da Lambda parado por vários minutos | A AWS libera a ENI devagar (~20 min) | Esperar; se falhar, rodar o `destroy` de novo |
| "workshop-auth-lambda still has resources" | Destroy do banco antes da Lambda | Etapa 7, passo 1 |
| `Error acquiring the state lock` | Uma execução cancelada deixou o lock | `force-unlock`, no README do repositório de infra |
| `AccessDenied` no terminal da página do lab | Esse terminal usa uma role que nega tudo | Use o PC ou o CloudShell do console |
| Pod reiniciando, log com "bootstrap-admin.password is required" | Senha do `admin` ausente no `secrets.env` (fail-safe) | Etapa 4, deploy manual |
| Pod em `ImagePullBackOff` com a tag `set-by-deploy` | Deploy manual sem trocar o `newTag` | Etapa 4, deploy manual |
| `CD AWS` falha em "The API Gateway has no route to the application" | `workshop-infra-k8s` não aplicado, ou numa versão sem as rotas | Etapa 2 |
| WireMock em `ContainerCreating`, evento `FailedMount` | ConfigMap `supplier-simulator-mappings` não foi aplicado (só o `--dry-run`) | Rodar o comando completo, com `\| kubectl apply`; o pod sobe sozinho |
| `/health` ou `/api` com `5xx` | Nenhum pod pronto, banco indisponível ou NLB ainda aprovando os nodes | Esperar ~1 min; depois `kubectl get pods -n workshop` |
| `429` na API | Limite da rota no Gateway | Esperar alguns segundos e repetir |
| `404` com `{"message":"Not Found"}` | Caminho não publicado pelo Gateway | Usar `/api/**`, `/auth/customer` ou `/health` |
| Destroy do cluster recusado por load balancer | Há na VPC um load balancer que não é do `workshop-infra-k8s` | Apagar no console EC2 → Load Balancers e repetir |
| Pods `Pending` depois de uma pausa longa | A sessão expirou e o lab terminou os nodes | Start Lab e `kubectl get nodes`; se os nodes não voltarem `Ready` em alguns minutos, destrua e recrie |
| Workflow não aparece em Actions | `workflow_dispatch` só aparece com o arquivo na branch padrão (`dev`) | Ver [CI/CD](../operations/ci-cd.md#entrega-na-aws-cd-awsyml) |

## Segurança

- `~/.aws/credentials` e `secrets.env` são locais e ignorados pelo git. O state com a senha do
  banco fica no bucket S3 privado e criptografado, nunca num repositório.
- Os repositórios são públicos, e os logs também. As pipelines mascaram o número da conta (que aparece no ARN da
  `LabRole` e do cluster), descartam a saída de `sts get-caller-identity` e nunca publicam o plano binário do
  Terraform, que contém a senha do banco.
- A conta `admin`, criada por migration, existe também na AWS, mas com a senha do secret do environment `hml`. A
  aplicação a troca antes de ficar pronta, e o smoke test exige `401` para `changeme123`.
- A API é pública. Protegem-na o JWT, a assinatura HMAC, os limites por rota e a lista de rotas publicadas.
- A aplicação usa o usuário master do RDS (criar um usuário restrito exigiria acesso do Terraform à subnet privada).
  Aceito para um ambiente descartável e registrado na revisão de segurança da fase 2.
- O endpoint da API do EKS é público, mas exige credencial da conta; também aceito e registrado.
- Na gravação de vídeos, corte as saídas locais que mostram o ARN (`sts get-caller-identity`, `update-kubeconfig`),
  que contém o número da conta.

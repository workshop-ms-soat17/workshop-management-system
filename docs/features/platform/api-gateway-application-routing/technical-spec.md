# Especificação Técnica: API Gateway como única entrada da aplicação

| Campo | Valor |
|---|---|
| Feature | `api-gateway-application-routing` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-19 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-19 (reaprovada no mesmo dia, com o ajuste do log de acesso) |
| Especificação funcional | `./functional-spec.md` (Approved, Santiago Silvestre, 2026-12-19) |

## Contexto e desenho

### Estado atual (conferido no código em 2026-12-19)

- `workshop-infra-k8s`: HTTP API `workshop-hml`, stage `$default` com `auto_deploy` e throttling padrão de rajada 10 e
  5 req/s. Não há VPC Link, load balancer nem log de acesso.
- `workshop-auth-lambda`: acrescenta ao HTTP API a rota `POST /auth/customer`.
- App, overlay `aws`: Service `LoadBalancer` (Classic LB público, criado pelo Kubernetes) com
  `loadBalancerSourceRanges`. Sem o arquivo `allowed-cidr.yaml`, o overlay não é gerado, o que evita expor a senha
  publicada.
- `cd-aws.yml`: só manual. Abre e fecha o IP do runner no load balancer e faz login com `admin`/`changeme123`.
- `cd.yml`: testa, publica a imagem no GHCR e implanta no kind, **só em push na `dev`**. O commit de merge na `main` não
  tem imagem.
- Senha do `admin`: hash fixo na migration `V20260824120001`, que é imutável. Não há caso de uso de troca de senha.
- Readiness da app inclui o banco (`readinessState,db`), sem detalhes na resposta.
- A verificação HMAC assina o caminho da requisição, que precisa chegar à app sem alteração.
- Destroy do `workshop-infra-k8s`: é recusado se houver **qualquer** load balancer na VPC.

### Caminho de uma requisição

```
internet ──HTTPS──> HTTP API ──POST /auth/customer──> Lambda
                       │
                       └──/api/**, GET /health──> VPC Link ──> NLB interno:80 ──> nodes:30080 ──> pod pronto:8080
```

O trecho dentro da VPC é HTTP, sem TLS. Ele só passa por rede privada e é limitado por security groups.

### Repositórios afetados

| Repositório | Mudança |
|---|---|
| `workshop-infra-k8s` | NLB interno, target group, security groups, VPC Link, integrações, rotas da app, limites por rota, log de acesso e ajuste da guarda do destroy |
| `workshop-management-system` (app) | Troca da senha do `admin` na subida; Service `NodePort`; `cd-aws.yml` automático na `main`; build reutilizável; Postman e guias |
| `workshop-infra-db` | Só textos: o destroy deixa de remover um load balancer |
| `workshop-auth-lambda` | Nenhuma. O limite atual do login por CPF continua valendo |

A ordem de subida não muda: `infra-k8s` → `infra-db` → `CD AWS` → `auth-lambda`. Entre a primeira etapa e o deploy da
app, `/api/**` e `/health` respondem `5xx`.

### Decisões desta spec

D1 a D3 tinham alternativas reais; o Santiago aprovou a opção (a) de cada uma em 2026-12-19. As demais decorrem do
desenho.

| # | Decisão | Opções | Escolha |
|---|---|---|---|
| D1 | Quem cria o NLB interno | **(a)** Terraform no `infra-k8s`, com target group nos nodes em NodePort fixo. (b) Kubernetes, por anotação no Service. | **(a)** |
| D2 | Como trocar a senha do `admin` | **(a)** Caso de uso do `identity`, executado na subida da app. (b) SQL num callback do Flyway. (c) Chamada HTTP da pipeline depois do deploy. | **(a)** |
| D3 | Como a `main` obtém a imagem | **(a)** O `cd-aws.yml` testa e gera a imagem do commit, com um workflow reutilizável. (b) Reaproveitar a imagem do commit da `dev`. (c) Encadear com `workflow_run`. | **(a)** |
| D4 | Limite das rotas | Padrão do stage continua restrito. `/api/{proxy+}` recebe um limite maior, e o login da equipe, um próprio | — |
| D5 | Identificador da requisição | `$context.requestId` do Gateway, repassado em `X-Request-Id` e devolvido em `apigw-requestid` | — |
| D6 | Proteção contra deploy sem senha | O overlay `aws` exige a senha, e a app não sobe sem ela | — |
| D7 | Guarda do destroy do `infra-k8s` | Ignora só o NLB da própria stack. Qualquer outro load balancer ainda bloqueia | — |

**D1.** Na opção (b), o ARN do NLB só existe depois do deploy da app. A rota do Gateway dependeria de um recurso que o
Terraform não conhece, e a app passaria a criar infraestrutura, o que contraria a ADR-010. Além disso, o controlador
embutido do Kubernetes só recebe correções críticas, e o substituto exige uma role que o lab não permite criar. Na opção
(a), tudo nasce numa stack só. O custo é fixar a porta `30080` como contrato entre os dois repositórios. A ADR-009 previa
testar a anotação primeiro e usar Terraform como alternativa; com a aprovação desta spec, ela recebe uma nota com a
escolha e o motivo.

**D2.** Na opção (c), a senha publicada funcionaria pela internet entre o deploy e a chamada, o que a spec funcional
proíbe. A (b) também fecha esse intervalo, mas altera a tabela por fora do modelo de domínio. Na (a), a troca termina
antes de o pod ficar pronto, e só pods prontos recebem tráfego.

**D3.** A (b) é mais rápida e promove a mesma imagem já testada, mas depende de merge sem *squash* e de a `main` nunca
ter commit próprio. A (c) executa no contexto da branch padrão (`dev`), o que confunde a regra do environment. A (a) gasta
alguns minutos a mais e vale para qualquer forma de merge.

## Interfaces e fluxo de dados

### Rotas do Gateway

| Rota | Destino | Rajada | Req/s |
|---|---|---|---|
| `POST /auth/customer` (já existe) | Lambda | 10 (padrão do stage) | 5 (padrão do stage) |
| `POST /api/auth/login` | App, mesmo caminho | 10 | 5 |
| `ANY /api/{proxy+}` | App, mesmo caminho | 100 | 50 |
| `GET /health` | App, em `/actuator/health/readiness` | 10 (padrão do stage) | 5 (padrão do stage) |
| Qualquer outra | Nenhum (`404` do Gateway) | — | — |

- O limite soma todos os chamadores da rota. Não há limite por IP no HTTP API.
- O padrão do stage fica restrito de propósito: rota nova nasce limitada até alguém decidir o contrário. O limite da
  rota da Lambda não pode ser declarado no `infra-k8s`, porque a rota só passa a existir depois.
- A documentação da AWS consultada não afirma que o padrão é contado por rota. O ensaio comprova que um login esgotado
  não afeta as demais rotas.
- As rotas e o stage têm dependência explícita no Terraform, porque um limite só pode citar rota existente.

### Integração com a app

- `HTTP_PROXY`, `connection_type = VPC_LINK`, URI = ARN do listener do NLB, timeout de 29 s.
- `/api/**`: `overwrite:path = $request.path`, para a app receber o caminho original, do qual a assinatura HMAC depende.
- `/health`: `overwrite:path = /actuator/health/readiness`.
- As duas: `overwrite:header.X-Request-Id = $context.requestId`. O uso de `overwrite` descarta um valor forjado.
- `Authorization` e os cabeçalhos HMAC passam sem mapeamento.

### Falhas

| Situação | Resposta | Origem |
|---|---|---|
| Caminho não publicado | `404` `{"message":"Not Found"}` | Gateway |
| Acima do limite | `429` `{"message":"Too Many Requests"}` | Gateway |
| Nenhum pod pronto, ou banco indisponível em `/health` | `5xx` | Gateway ou app |
| App sem resposta em 29 s | `504` | Gateway |
| `400`, `401`, `403`, `404` e `409` de negócio | `ErrorResponse`, como hoje | App |

O contrato OpenAPI da app não muda.

### Rede (`workshop-infra-k8s`)

| Security group | Entrada | Saída |
|---|---|---|
| VPC Link (novo) | Nenhuma | Porta 80 para o SG do NLB |
| NLB (novo) | Porta 80, do SG do VPC Link | Porta 30080 para o SG do cluster |
| Cluster (criado pelo EKS) | Regra nova: porta 30080, do SG do NLB | Sem mudança |

- NLB `workshop-app`: interno, subnets privadas, `cross-zone` ligado, listener TCP 80. O security group precisa ser
  associado na criação, pois a AWS não permite acrescentá-lo depois.
- Target group: tipo `instance`, porta 30080, verificação HTTP em `/actuator/health/readiness`. Os nodes entram por uma
  associação com o Auto Scaling Group do node group, então um node substituído é registrado sozinho.
- VPC Link nas subnets privadas (`use1-az1` e `use1-az2`, restrição da RFC-003).

### App: troca da senha do `admin` (`identity`)

- Propriedades:
  - `app.security.bootstrap-admin.password=${APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD:}`
  - `app.security.bootstrap-admin.password-required=${APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD_REQUIRED:false}`
- Domínio: `UserAccount.changePasswordHash(String)`, com a mesma validação da criação.
- Aplicação: `EnsureBootstrapAdminPasswordUseCase`, transacional. Busca a conta `admin`; se a senha configurada já
  confere com o hash, não grava; senão, grava o novo hash. É seguro com duas réplicas e em deploys repetidos.
- Infraestrutura: `BootstrapAdminPasswordInitializer` (`ApplicationRunner`), executado antes de a app se declarar pronta.

| Configuração | Comportamento |
|---|---|
| Sem senha, não exigida (local e testes) | Nada muda; `changeme123` continua valendo |
| Sem senha, exigida (AWS) | A app não sobe |
| Senha fora de `[A-Za-z0-9]{16,72}` (o que exclui a publicada) | A app não sobe, e a mensagem não traz o valor |
| Conta `admin` inexistente, com senha configurada | A app não sobe |
| Senha válida | Aplicada, se for diferente da atual |

O máximo de 72 é o limite de bytes do BCrypt.

### App: manifestos

- Overlay `aws`: Service `NodePort` fixo em `30080`, a mesma porta do overlay local. `allowed-cidr.yaml`, o exemplo e a
  entrada no `.gitignore` são removidos.
- Overlay `aws`: ConfigMap com `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD_REQUIRED=true` (D6). Isso substitui a proteção que o
  `allowed-cidr.yaml` dava também aos deploys feitos à mão.

### App: pipeline

- `build-image.yml` (novo, `workflow_call`): `./mvnw clean verify`, build e push da imagem. É usado pelo `cd.yml` e pelo
  `cd-aws.yml`.
- `cd-aws.yml`: gatilhos `push` na `main` e `workflow_dispatch`.

| Etapa | `push` na `main` | Manual |
|---|---|---|
| 1. `preflight`: segredo da senha presente e válido, credenciais, cluster, Gateway e contrato do banco | Sim | Sim |
| 2. `build`: testes e imagem do commit | Sim | Não; usa a imagem já publicada |
| 3. `deploy`: segredos, `kubectl apply`, rollout e smoke test | Sim | Sim |

- O `preflight` vem antes do build para falhar em segundos com o lab desligado.
- O endereço vem da AWS CLI (`get-apis`, filtrando por `workshop-hml`). A app não lê o state da infra.
- Smoke test pelo Gateway: `/health` com novas tentativas; login com a senha do ambiente = `200`; login com a senha
  publicada = `401`; `GET /api/service-orders` = `200`; `/actuator/health` = `404`.
- Saem os passos que abrem e fecham o IP do runner e o secret `AWS_ALLOWED_CIDR`.

### Guarda do destroy (`workshop-infra-k8s`)

A verificação desconta o NLB cujo ARN está no state da própria stack. Sem esse ajuste, o destroy nunca terminaria,
porque a guarda encontraria sempre o NLB novo.

## Persistência e dados de bootstrap

- Nenhuma migration e nenhuma mudança de schema.
- Classificação: **nenhum seed novo**. A conta `admin` continua sendo dado de referência obrigatório da migration
  existente. A feature só atualiza `password_hash` quando há senha configurada.
- Testes usam valores próprios, sem depender dos seeds de desenvolvimento.

## Segurança e operação

### Segredos e acesso

- `APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD`: secret do environment `hml`, gerado pelo responsável e nunca colado em chat.
  Chega ao pod pelo Secret `workshop-app`. No smoke test, vai no corpo da requisição, montado com `jq`, sem ser impresso.
- Rotação: trocar o secret e executar o deploy. Tokens já emitidos valem até expirar (1 h).
- Na AWS, a senha publicada deixa de funcionar, e o item correspondente da `TD-003` é atualizado.

### Log de acesso

- Log group `/aws/apigateway/workshop-hml`, retenção de 3 dias, em JSON: `requestId`, `requestTime`, `httpMethod`,
  `routeKey`, `path`, `status`, `responseLatency`, `integrationLatency` e `integrationErrorMessage`.
- Só entram chamadas a rotas publicadas. No teste do CP1, o `404` de rota inexistente não gerou linha. Uma rota
  "pega-tudo" só para registrá-lo foi descartada: abriria mais uma porta no Gateway sem ganho para o passo 6.
- Ficam fora: IP, parâmetros da URL, cabeçalhos e corpo. Os caminhos da API levam só UUIDs, não CPF.

### Riscos

| Risco | Tratamento |
|---|---|
| Criação de NLB pelo lab não havia sido testada | Resolvido: criado e apagado no CP1 (2026-12-19) |
| Log de acesso exige `logs:CreateLogDelivery` e `logs:PutResourcePolicy`, não testadas no lab | Resolvido: log ligado e conferido no CP1 (2026-12-19) |
| Caminho com `..` para alcançar rota não publicada | O firewall do Spring Security deve recusar; coberto por teste e pelo ensaio (`curl --path-as-is`) |
| Login com caminho codificado (`/api/auth/%6Cogin`) cai no limite maior | Aceito: 50 req/s no total, BCrypt e senha aleatória de 16+ no `admin`. Limite por IP exige WAF (evolução) |
| Abuso de uma rota consome o limite dos usuários legítimos | Limitação do HTTP API já aceita na `customer-cpf-authentication` |
| HTTP sem TLS entre o Gateway e o pod | Aceito: só rede privada e security groups encadeados |

### Operação

- **Teste de carga do HPA:** passa a rodar de dentro do cluster, contra o Service. Pela internet, o limite do Gateway
  barraria a carga antes de a app escalar. `hpa-load.js` já aceita a senha por variável.
- **Custo:** NLB de cerca de US$ 0,0225/h, no lugar do Classic LB.
- **Destroy:** mesma ordem (`auth-lambda` → `infra-db` → `infra-k8s`). NLB e VPC Link saem com o `infra-k8s`.
- **Recuperação:** se a versão nova não fica pronta, os pods anteriores continuam atendendo. Se a senha for inválida, o
  `preflight` barra antes de alterar o ambiente.

## Estratégia de testes

**App (`./mvnw verify`):**

- `UserAccount`: troca de hash válida; hash vazio recusado.
- `EnsureBootstrapAdminPasswordUseCase`: troca; repetição sem gravar; conta ausente.
- Inicializador: cada linha da tabela de configuração; a mensagem de erro não contém a senha.
- Integração: com senha configurada, o login publicado responde `401` e o novo, `200`; sem senha, o comportamento atual
  permanece.
- MockMvc: `/api/../v3/api-docs` é recusado.
- `ModuleStructureTest` verde; cobertura do código alterado de pelo menos 80%.

**Infra:** `terraform fmt -check` e `validate` (check obrigatório), leitura do `plan` e `kubectl kustomize` do overlay
`aws`, conferindo `NodePort` e ausência de load balancer.

**Teste curto no lab:** criar e apagar um NLB interno e um HTTP API com log de acesso, na VPC padrão.

**Ensaio no lab:**

1. Subida na ordem, com merge na `main` e smoke test automático.
2. Cliente por CPF consulta a própria OS no mesmo endereço e recebe `404` na de outro.
3. Chamada HMAC válida aceita e inválida recusada.
4. Rotas não publicadas respondem `404`; `curl --path-as-is` com `..` é recusado.
5. Nenhum load balancer `internet-facing` na conta.
6. Rajada no login da equipe recebe `429` enquanto `/api/service-orders` responde `200`.
7. `X-Request-Id` forjado não aparece na app; o identificador da resposta localiza a linha no log. A chegada à app é
   comprovada com um pod de eco temporário, pois a app só registrará o valor no passo 6 do cronograma.
8. Busca com `?document=` não deixa o documento no log.
9. App em zero réplicas: `/health` e `/api/**` respondem `5xx` em até 30 s; o login por CPF continua respondendo.
10. Segundo deploy verde; destroy completo e conferido.

**Documentação:** collection Postman (variáveis `adminPassword` e `requestId`, pasta do Gateway),
`docs/api/manual-testing.md`, `docs/setup/aws-academy.md`, `docs/operations/ci-cd.md`, `TD-003`, ADR-009 e os READMEs dos
repositórios de infra.

## Fontes externas

- [Integração privada do HTTP API](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-develop-integrations-private.html)
- [Mapeamento de parâmetros](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-parameter-mapping.html)
- [Throttling](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-throttling.html)
- [Log de acesso e permissões](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-logging.html)
- [Security groups do NLB](https://docs.aws.amazon.com/elasticloadbalancing/latest/network/load-balancer-security-groups.html)
- [Controladores de load balancer no EKS](https://docs.aws.amazon.com/eks/latest/userguide/network-load-balancing.html)

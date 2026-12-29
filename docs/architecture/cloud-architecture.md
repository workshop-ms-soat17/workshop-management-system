# Arquitetura na nuvem e fluxos principais

Responde a duas perguntas: **quais componentes formam a solução na AWS** e **o que acontece, passo a passo, na
autenticação e na abertura de uma ordem de serviço (OS)**. Redes, subnets e nodes estão na
[visão geral](overview.md#42-aws-academy-eks--rds); as tabelas, no [modelo de dados](data-model.md).

## 1. Diagrama de componentes

```mermaid
flowchart TB
    customer(["Cliente da oficina"])
    staff(["Equipe da oficina"])
    partner(["Sistema externo<br/>de aprovação"])

    subgraph aws["AWS us-east-1"]
        gateway["API Gateway (HTTP API)<br/>entrada única, limite por rota"]
        ssm["SSM Parameter Store<br/>segredos da Lambda"]
        cw["CloudWatch Logs<br/>Gateway e Lambda"]
        subgraph vpc["VPC, subnets privadas"]
            lambda["Lambda workshop-auth-lambda<br/>Python 3.12"]
            nlb["VPC Link + NLB interno"]
            subgraph eks["Cluster EKS"]
                app["workshop-app: 2 a 4 pods (HPA)<br/>Spring Boot + agente OpenTelemetry"]
                sims["Mailpit e simulador<br/>do fornecedor"]
                bundle["nri-bundle<br/>métricas do cluster"]
            end
            rds[("RDS MySQL 8.4<br/>banco gerenciado")]
        end
    end

    subgraph nr["New Relic"]
        data["Métricas, logs e traces"]
        dash["Dashboards e alertas"]
        synth["Monitor externo"]
    end

    customer & staff & partner -->|"HTTPS"| gateway
    gateway -->|"POST /auth/customer"| lambda
    gateway -->|"/api/** e GET /health"| nlb
    nlb --> app
    lambda -->|"lê segredos"| ssm
    lambda -->|"só a view<br/>customer_auth_view"| rds
    app -->|"leitura e escrita"| rds
    app -->|"e-mail e pedido de compra"| sims
    gateway -.->|"log de acesso"| cw
    lambda -.->|"log JSON"| cw
    app -.->|"OTLP/HTTPS"| data
    bundle -.-> data
    data --> dash
    synth --> dash
    synth -.->|"GET /health"| gateway
```

As linhas tracejadas são o monitoramento. As contínuas são o caminho das requisições e,
dentro do New Relic, o dos dados.

| Componente | Papel | Repositório |
| --- | --- | --- |
| API Gateway | Único endereço público. Encaminha as rotas publicadas e limita as chamadas | [`workshop-infra-k8s`](https://github.com/workshop-ms-soat17/workshop-infra-k8s) |
| Lambda | Valida o CPF, consulta o cliente e emite o token | [`workshop-auth-lambda`](https://github.com/workshop-ms-soat17/workshop-auth-lambda) |
| VPC Link + NLB interno | Levam a requisição do Gateway aos pods, sem endereço público | `workshop-infra-k8s` |
| `workshop-app` | Todas as regras da oficina. Valida o token em cada chamada | [`workshop-management-system`](https://github.com/workshop-ms-soat17/workshop-management-system) |
| RDS MySQL | Dados da oficina | [`workshop-infra-db`](https://github.com/workshop-ms-soat17/workshop-infra-db) |
| SSM Parameter Store | Segredo de assinatura do token e senha do banco usados pela Lambda | `workshop-auth-lambda` e `workshop-infra-db` |
| New Relic | Métricas, logs, traces, dashboards, alertas e monitor de disponibilidade | Configuração em [`docs/operations/new-relic`](../operations/new-relic/README.md) |
| CloudWatch Logs | Logs JSON do Gateway e da Lambda | `workshop-infra-k8s` e `workshop-auth-lambda` |

No ambiente de homologação, o Mailpit recebe os e-mails e um simulador faz o papel do fornecedor. Nenhuma mensagem sai
para um cliente real.

**Decisões por trás do desenho:** entrada única e comunicação síncrona
([ADR-009](../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md)), login por CPF
([RFC-004](../rfc/RFC-004-autenticacao-de-cliente-por-cpf.md)), observabilidade
([RFC-005](../rfc/RFC-005-observabilidade-com-new-relic.md)) e escala por HPA
([ADR-011](../adr/ADR-011-escala-automatica-com-hpa-por-cpu.md), em revisão).

## 2. Quem se autentica e como

Existem dois logins, porque cliente e equipe têm permissões diferentes. **O cliente não abre OS:** ele acompanha a
própria OS e decide o orçamento. Quem abre a OS é a equipe.

| Quem | Login | Token emitido por | O que pode fazer |
| --- | --- | --- | --- |
| Cliente | `POST /auth/customer`, só com o CPF | Lambda, válido por 15 min | Ver o status da própria OS, ver e decidir o próprio orçamento |
| Equipe | `POST /api/auth/login`, com usuário e senha | Aplicação, válido por 1 h | Conforme o papel: `TECHNICIAN`, `MANAGER` ou `ADMIN` |
| Sistema externo | Assinatura HMAC em cada chamada, sem token | Não se aplica | Decidir orçamento e atualizar status ([ADR-007](../adr/ADR-007-external-gateway-hmac-authentication.md)) |

## 3. Sequência: autenticação do cliente por CPF

```mermaid
sequenceDiagram
    autonumber
    actor C as Cliente
    participant G as API Gateway
    participant L as Lambda
    participant S as SSM
    participant D as RDS MySQL
    participant A as App no EKS

    C->>G: POST /auth/customer (CPF)
    alt Limite de chamadas excedido
        G-->>C: 429
    else Dentro do limite
        G->>L: Encaminha com o ID da requisição
        opt Primeira execução do ambiente da Lambda
            L->>S: Lê segredo do token e senha
            S-->>L: Valores decifrados
        end
        L->>L: Valida os dígitos do CPF
        alt CPF inválido
            L-->>C: 400 INVALID_CPF, sem consultar o banco
        else CPF válido
            L->>D: SELECT id, active FROM customer_auth_view
            alt Banco indisponível
                L-->>C: 503
            else Cliente inexistente ou inativo
                D-->>L: Nenhuma linha ou active = false
                L-->>C: 401, mesma resposta nos dois casos
            else Cliente ativo
                D-->>L: ID do cliente
                L->>L: Assina o JWT (CUSTOMER, 15 min)
                L-->>C: 200 com o token
            end
        end
    end

    Note over C,A: Uso do token em GET /api/service-orders/{id}/status
    C->>G: GET .../{id}/status (Bearer)
    G->>A: VPC Link e NLB interno
    A->>A: Confere assinatura, emissor e validade
    A->>D: Busca a OS
    D-->>A: OS
    alt A OS é do cliente
        A-->>C: 200 com o status
    else A OS é de outro cliente
        A-->>C: 404, sem revelar que ela existe
    end
```

Para simplificar, as respostas aparecem indo direto ao cliente. Na prática, todas voltam pelo Gateway.

- **Mesma resposta para CPF desconhecido e cliente inativo:** quem tenta adivinhar não descobre quais CPFs estão
  cadastrados.
- **O Gateway não valida o token:** quem valida é a aplicação, que aceita o emissor da Lambda só com o papel `CUSTOMER`.
- **Um token inválido ou vencido** recebe `401` da aplicação.

## 4. Sequência: abertura de ordem de serviço

O diagrama mostra `POST /api/service-orders/intake`, a abertura completa, usada por `MANAGER` e `ADMIN`.

```mermaid
sequenceDiagram
    autonumber
    actor E as Equipe (MANAGER)
    participant G as API Gateway
    participant A as App no EKS
    participant D as RDS MySQL
    participant M as E-mail (Mailpit)
    participant N as New Relic

    E->>G: POST /api/auth/login
    G->>A: VPC Link e NLB interno
    A->>D: Busca a conta
    D-->>A: Conta e hash da senha
    A-->>E: 200 com o token (1 h) ou 401

    E->>G: POST .../intake (Bearer)
    G->>A: Encaminha e grava o X-Request-Id
    A->>A: Valida o token e o papel
    alt Token ausente ou inválido
        A-->>E: 401
    else Papel sem permissão
        A-->>E: 403
    else Autorizado
        rect rgb(235, 243, 255)
            Note over A,D: Uma única transação
            A->>D: Identifica ou cadastra cliente e veículo
            A->>D: Grava a OS (RECEIVED)
            opt Pedido com serviços
                A->>D: Registra o diagnóstico com os preços atuais
                A->>D: Gera o orçamento
            end
            alt Dado inválido ou conflito
                A->>D: Rollback, nada é gravado
                A-->>E: Erro 4xx com código estável
            else Tudo certo
                A->>D: Commit
            end
        end
        A-->>E: 201 com a OS e o orçamento
        par Depois do commit
            A--)M: Envia o orçamento ao cliente
        and
            A--)N: Evento service_order.opened, log e trace
        end
    end
```

- **Uma transação:** se o orçamento falhar, a OS também não é gravada. Não existe abertura pela metade.
- **E-mail e telemetria depois do commit:** uma falha no e-mail não desfaz a OS. Ela vira um evento de erro, que
  alimenta o painel de integrações e o alerta.
- **Abertura simples:** `POST /api/service-orders` recebe os IDs de cliente e veículo já cadastrados, grava só a OS e
  também aceita `TECHNICIAN`. Essa rota não confere o cliente (lacuna M1 da
  [RFC-006](../rfc/RFC-006-banco-de-dados-e-modelo-relacional.md)).

## 5. Como rastrear uma requisição

O Gateway gera um ID para cada chamada e o devolve ao cliente no cabeçalho `apigw-requestid`. O mesmo ID aparece em três
lugares:

| Onde | Campo |
| --- | --- |
| Log de acesso do Gateway (CloudWatch) | `requestId` |
| Log da Lambda (CloudWatch) | `gatewayRequestId` |
| Log da aplicação (New Relic) | `gatewayRequestId`, junto ao ID do trace |

O Gateway sobrescreve o `X-Request-Id` enviado por quem chama, então o valor não pode ser forjado. A Lambda não gera
trace no X-Ray, porque a `LabRole` do laboratório não tem essa permissão.

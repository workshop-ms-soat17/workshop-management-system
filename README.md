# Workshop Management System

API REST para a gestão de uma oficina mecânica: cadastro de clientes e veículos, abertura e acompanhamento de ordens
de serviço, orçamento com aprovação pelo cliente, execução, estoque e compras. É um monólito modular em Java 21 e
Spring Boot 4, com MySQL, empacotado em uma única imagem que roda no Docker Compose, em Kubernetes local (kind) e na
AWS (EKS + RDS).

Projeto do Tech Challenge FIAP (pós-graduação em Software Architecture, turma 17SOAT).

## Repositórios do projeto

O sistema é dividido em 4 repositórios, cada um com a própria pipeline
([ADR-010](docs/adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md)):

| Repositório | Responsabilidade |
| --- | --- |
| **`workshop-management-system`** (este) | Aplicação, migrations do banco, manifestos Kubernetes e documentação de arquitetura |
| [`workshop-infra-k8s`](https://github.com/workshop-ms-soat17/workshop-infra-k8s) | Rede, cluster EKS e API Gateway |
| [`workshop-infra-db`](https://github.com/workshop-ms-soat17/workshop-infra-db) | Banco gerenciado RDS MySQL |
| [`workshop-auth-lambda`](https://github.com/workshop-ms-soat17/workshop-auth-lambda) | Login do cliente por CPF (função serverless) |

## O que a fase 3 acrescenta

- **API Gateway:** entrada única, com limite de chamadas por rota. A aplicação não tem mais endereço público;
- **Login por CPF:** uma Lambda confere o cliente e emite um token de 15 minutos. O cliente só acessa as próprias OS;
- **Entrega automática:** o merge na `main` testa, gera a imagem e implanta no EKS, com smoke test pelo Gateway;
- **Observabilidade:** métricas, logs JSON e traces com OpenTelemetry e New Relic, com dashboards e alertas.

## Arquitetura

```mermaid
flowchart TB
    client(["Cliente, equipe e<br/>sistema externo"])
    gateway["API Gateway<br/>(workshop-infra-k8s)"]
    lambda["Lambda de CPF<br/>(workshop-auth-lambda)"]

    subgraph eks["EKS: namespace workshop"]
        subgraph app["workshop-app, 2 a 4 pods (HPA)"]
            identity["identity<br/>contas e tokens"]
            lifecycle["servicelifecycle<br/>OS, orçamento e execução"]
            registration["registration<br/>clientes, veículos e catálogo"]
            stock["stockprocurement<br/>estoque e compras"]
        end
        sims["Mailpit e simulador<br/>do fornecedor"]
    end
    rds[("RDS MySQL 8.4<br/>(workshop-infra-db)")]
    nr["New Relic"]

    client -->|"HTTPS"| gateway
    gateway -->|"/api/**"| app
    gateway -->|"/auth/customer"| lambda
    lambda -->|"só leitura"| rds
    lifecycle --> registration
    lifecycle --> stock
    app --> rds
    app -->|"e-mail e compras"| sims
    app -.->|"métricas, logs e traces"| nr
```

A aplicação é um monólito modular: um só deploy, com fronteiras entre módulos verificadas nos testes. Mais detalhes:

- [Arquitetura na nuvem e fluxos](docs/architecture/cloud-architecture.md): componentes e sequências de autenticação e
  de abertura de OS;
- [Visão geral](docs/architecture/overview.md): módulos, camadas, ambientes e pipelines;
- [Modelo de dados](docs/architecture/data-model.md): diagramas ER e relacionamentos.

## APIs

| O que | Onde |
| --- | --- |
| Swagger UI | `http://localhost:8080/swagger-ui.html`, com a aplicação rodando localmente |
| Postman | [Collection](docs/api/postman/workshop-management-system.postman_collection.json) e [roteiro de teste](docs/api/manual-testing.md) |
| Autenticação e recursos | [Guia da API](docs/api/README.md) |

Na AWS, o endereço muda a cada criação do ambiente, porque o laboratório é destruído ao fim de cada sessão. O valor
atual é o output `http_api_endpoint` do `workshop-infra-k8s`. O Gateway não publica o Swagger.

## Início rápido

Escolha como deseja testar antes de executar os comandos:

| Objetivo | Caminho |
| --- | --- |
| Testar as APIs e o fluxo de negócio com menos recursos | [Opção A: Docker Compose](#opção-a-docker-compose) |
| Testar a implantação Kubernetes, probes, rolling update e escala automática (HPA) | [Opção B: Kubernetes local](#opção-b-kubernetes-local-kind--terraform) |

Cada opção sobe seu próprio ambiente completo. Para ir direto ao Kubernetes, siga a opção B desde a preparação
das dependências. Execute um ambiente por vez: ambos usam as portas 8080 e 8025.

### Opção A: Docker Compose

Pré-requisito: Docker com Docker Compose.

```bash
docker compose up -d --build                              # API, MySQL, Mailpit e simulador do fornecedor
curl http://localhost:8080/actuator/health/readiness      # {"status":"UP"} quando estiver pronta (~3 min)
```

Depois que a readiness responder `{"status":"UP"}`, abra o Swagger em `http://localhost:8080/swagger-ui.html`,
faça login em `POST /api/auth/login` com a conta de bootstrap `admin` / `changeme123` e use o token no botão
**Authorize**. Os e-mails enviados aparecem no Mailpit, em `http://localhost:8025`.

> A conta `admin` é criada por migration em todos os ambientes. Na AWS, a aplicação troca essa senha antes de aceitar
> requisições.

Detalhes: [execução local com Docker Compose](docs/setup/local-docker-compose.md). Para ativar a
telemetria, consulte [observabilidade no New Relic](docs/setup/local-docker-compose.md#observabilidade-no-new-relic)
e o [dashboard versionado](docs/operations/new-relic/README.md).

### Opção B: Kubernetes local (kind + Terraform)

Siga o [guia completo de Kubernetes local](docs/setup/local-kubernetes.md), desde a preparação das dependências.
Todas as etapas estão lá, em ordem: conferir ferramentas e recursos, criar a infraestrutura, implantar a aplicação,
testar a API e encerrar o ambiente. O guia também inclui comandos para Ubuntu/WSL e solução de problemas.

## Deploy na AWS

A ordem importa, porque cada etapa usa o que a anterior criou:

```text
workshop-infra-k8s  →  workshop-infra-db  →  esta aplicação (cd-aws.yml)  →  workshop-auth-lambda
```

1. Aplique os dois repositórios de infraestrutura pela aba **Actions** de cada um.
2. Faça o merge na `main` deste repositório: o [`cd-aws.yml`](.github/workflows/cd-aws.yml) testa, gera a imagem e
   implanta. Para validar a `dev` antes, use **Actions → CD AWS → Run workflow**.
3. Aplique o `workshop-auth-lambda`.

O `destroy` segue a ordem inversa, e o banco remove também a aplicação. Credenciais, secrets, custos e solução de
problemas: [Ambiente AWS Academy](docs/setup/aws-academy.md).

## Testes e qualidade

Pré-requisitos para os testes automatizados: Java 21 e GNU Make. Os comandos usam o Maven Wrapper do projeto.

```bash
make test       # Executa os testes automatizados
make verify     # Executa o quality gate completo
make coverage   # Executa a verificação e gera o relatório JaCoCo
```

O quality gate verifica os testes, as fronteiras Modulith e a cobertura global de linhas, com mínimo de 80%.
O relatório de cobertura fica em `target/site/jacoco/index.html`. Detalhes em [CONTRIBUTING.md](CONTRIBUTING.md).
Para validar as APIs, siga o [roteiro manual pelo Postman](docs/api/manual-testing.md); para carga e escala,
consulte o [teste de carga e HPA](docs/operations/load-testing-hpa.md).

## Documentação

| Quero... | Leia |
| --- | --- |
| Assistir à demonstração da fase 2 (deploy, CI/CD, APIs e HPA) | [Vídeo no YouTube](https://www.youtube.com/watch?v=-1JPvTIRDf8) |
| Entender a arquitetura (contexto, módulos, implantação, ADRs) | [Visão geral da arquitetura](docs/architecture/overview.md) |
| Rodar localmente com Docker Compose | [Execução local com Docker Compose](docs/setup/local-docker-compose.md) |
| Rodar no Kubernetes local com Terraform | [Ambiente Kubernetes local](docs/setup/local-kubernetes.md) |
| Provisionar e implantar na AWS (EKS + RDS) com Terraform nas pipelines | [Ambiente AWS Academy](docs/setup/aws-academy.md); infraestrutura em [`workshop-infra-k8s`](https://github.com/workshop-ms-soat17/workshop-infra-k8s) e [`workshop-infra-db`](https://github.com/workshop-ms-soat17/workshop-infra-db) |
| Validar observabilidade em homologação | [New Relic, Kubernetes, correlação e alertas](docs/operations/new-relic/README.md) |
| Ver o HPA escalar sob carga | [Teste de carga e HPA](docs/operations/load-testing-hpa.md) |
| Configurar variáveis de ambiente e segredos | [Configuração](docs/setup/configuration.md) |
| Entender a pipeline e os workflows | [CI/CD](docs/operations/ci-cd.md) |
| Importar a collection completa das APIs | [Collection Postman](docs/api/postman/workshop-management-system.postman_collection.json) (o contrato OpenAPI fica no Swagger, em `/swagger-ui.html`) |
| Consumir a API e testar o fluxo completo | [API](docs/api/README.md) e [teste manual pelo Postman](docs/api/manual-testing.md) |
| Contribuir com código | [CONTRIBUTING.md](CONTRIBUTING.md) e [AGENTS.md](AGENTS.md) |
| Ver tudo, organizado por público | [Índice da documentação](docs/README.md) |

## Stack

| Camada | Tecnologia |
| --- | --- |
| Aplicação | Java 21, Spring Boot 4.1, Spring Modulith 2.1, Spring Data JPA, Spring Security (JWT e HMAC) |
| Observabilidade | OpenTelemetry (agente Java), New Relic, logs JSON |
| Banco | MySQL 8.4, migrations com Flyway |
| Qualidade | JUnit, MockMvc, JaCoCo (mínimo de 80%), Postman/Newman, OWASP Dependency-Check e ZAP |
| Containers | Docker (build multi-stage, usuário não-root), Docker Compose |
| Kubernetes | kind (local), Amazon EKS (AWS), Kustomize, HPA, metrics-server |
| Infraestrutura | Terraform (providers kind, Helm, Kubernetes e AWS), state remoto em S3 na AWS |
| Nuvem | AWS Academy: API Gateway, Lambda, VPC, NAT Gateway, NLB interno, EKS, RDS MySQL |
| CI/CD | GitHub Actions, GitHub Container Registry (GHCR) |

## Estrutura do repositório

| Caminho | Conteúdo |
| --- | --- |
| `src/` | Código e testes da aplicação |
| `k8s/` | Manifestos Kubernetes: `base/` e `overlays/` por ambiente (Kustomize) |
| `infra/` | Terraform do ambiente local (`local/cluster` e `local/database`). O da AWS fica nos repositórios de infraestrutura |
| `load-test/` | Script k6 do teste de carga |
| `docker/` | Arquivos de apoio dos containers (mapeamentos do simulador do fornecedor) |
| `docs/` | Documentação, ADRs, especificações de features e collection Postman |
| `.github/workflows/` | CI (`ci.yml`), entrega no kind (`cd.yml`), entrega na AWS (`cd-aws.yml`) e scan de segurança |

## Status da fase 3

- [x] API Gateway como entrada única e login do cliente por CPF
- [x] Quatro repositórios com CI/CD, `main` protegida e deploy automático
- [x] Terraform da AWS executado nas pipelines
- [x] Métricas, logs, traces, dashboard e alerta de falha em OS no New Relic
- [ ] Alertas de disponibilidade, erros HTTP 5xx e latência
- [ ] Revisão da [RFC-006](docs/rfc/RFC-006-banco-de-dados-e-modelo-relacional.md) e da
      [ADR-011](docs/adr/ADR-011-escala-automatica-com-hpa-por-cpu.md) pelo grupo
- [ ] Vídeo de demonstração e PDF de entrega

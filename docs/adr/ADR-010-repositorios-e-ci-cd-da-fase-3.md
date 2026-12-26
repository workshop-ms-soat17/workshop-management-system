# ADR 010: Repositórios, CI/CD e local da documentação na fase 3

**Status:** Accepted  
**Date:** 2026-12-09  
**Deciders:** Santiago Silvestre  
**Affected By:** plataforma (repositórios, pipelines, Terraform, environments, documentação); nenhum bounded context
muda de comportamento

---

## Context

Até a fase 2, tudo vivia num repositório só (monorepo): app, `infra/aws/{cluster,database}`, `k8s/`, pipelines
(`ci.yml`, `cd.yml`, `cd-aws.yml`) e `docs/`. O Terraform da AWS rodava no PC do desenvolvedor.

A fase 3 exige:

- **4 repositórios**: Lambda, infraestrutura Kubernetes, infraestrutura do banco e aplicação, cada um com CI/CD;
- `main` protegida, merge só por Pull Request, e **deploy automático**. O enunciado cita homologação e produção, mas
  os avaliadores confirmaram ao Santiago, em 2026-12-09, que **um único ambiente basta** (RFC-003, Opção D);
- **Terraform executado na pipeline**;
- um README por repositório.

Restrições:

- GitHub Organization **gratuita**: branch protection, rulesets e environments só valem em repositório **público**;
- logs de Actions públicos;
- sem OIDC do GitHub no lab (RFC-003, L2): credenciais STS que expiram a cada sessão;
- um único desenvolvedor até a consolidação com o grupo;
- prazo em 2026-12-31.

## Problem Statement

A decisão precisa:

- dividir o monorepo em 4 repositórios **sem dependência circular** entre eles;
- definir a estratégia de branches e de deploy no ambiente único `hml`, permitindo validar uma mudança antes de ela
  chegar à `main`;
- definir como as pipelines recebem credenciais AWS e compartilham o state do Terraform;
- definir onde fica a documentação de arquitetura (RFCs, ADRs, diagramas) quando o código se espalha por 4
  repositórios.

## Considered Options

### Divisão e dependências entre repositórios ✅ SELECIONADO

| Repositório | Conteúdo | Lê o state de |
|---|---|---|
| `workshop-infra-k8s` | VPC, subnets (por AZ ID), NAT, EKS, node group, NLB interno, HTTP API e VPC Link | — |
| `workshop-infra-db` | RDS MySQL, security group do banco, banco `workshop_hml` | `infra-k8s` (VPC, subnets) |
| `workshop-auth-lambda` | Código da Lambda, testes, função, SG da Lambda, regra de entrada no SG do RDS, rota/integração `POST /auth/customer` no HTTP API | `infra-k8s` (subnets, ID do HTTP API), `infra-db` (endpoint, SG do RDS) |
| `workshop-management-system` (app) | Código, Flyway, imagem, manifestos `k8s/` (overlay `hml`), documentação de arquitetura | `infra-k8s` (cluster) |

Ordem de provisionamento: `infra-k8s` → `infra-db` → app e Lambda. O HTTP API nasce no `infra-k8s` e a Lambda só
**acrescenta** a própria rota. Isso evita o ciclo "infra precisa do ARN da Lambda, e a Lambda precisa da VPC da
infra". A regra que libera a Lambda no RDS fica no repositório da Lambda, então o repositório do banco não precisa
saber que a Lambda existe. A dependência entre repositórios é sempre pelo **state remoto** (`terraform_remote_state`
num bucket S3), nunca por cópia de valores.

### Estratégia de branches e promoção

Com um único ambiente (`hml`), a questão é: qual branch faz deploy nele, e como validar uma mudança antes de ela
chegar à `main`.

#### Option A: `dev` → `hml` automático; `main` sem deploy

- ✅ Toda mudança vai para o ambiente assim que entra na `dev`.
- ❌ A `main` protegida não dispara nada, então o "deploy automático" do enunciado não fica ligado à `main`.
- ❌ O lab fica desligado quase sempre: todo merge na `dev` fora de uma sessão daria run vermelho por credencial
  expirada, não por erro de código.

#### Option B: só `main` → `hml` automático

- ✅ Liga diretamente "`main` protegida" a "deploy automático".
- ❌ A única forma de testar no ambiente é fazer merge na `main`: uma mudança quebrada chega à `main` antes de ser
  validada.

#### Option C: `main` → `hml` automático; `dev` → `hml` manual (`workflow_dispatch`) ✅ SELECIONADO

As duas branches são protegidas e só recebem PR. O fluxo:

1. a feature entra na `dev` por PR, com CI (testes ou `plan`), **sem** deploy;
2. com o lab ligado, o Santiago dispara o deploy da `dev` no `hml` pelo botão **Run workflow** e valida;
3. funcionando, o PR `dev` → `main` é a **promoção**, e o merge faz o deploy **automático** no `hml`.

O environment `hml` do GitHub aceita deploy só das branches `dev` e `main`: qualquer outra branch é recusada ao usar
os segredos do ambiente. Um grupo de `concurrency` por ambiente impede dois deploys ao mesmo tempo.

- ✅ Atende "`main` protegida + PR + deploy automático".
- ✅ Valida no ambiente real **antes** de a mudança chegar à `main`.
- ✅ O deploy manual só acontece com o lab ligado, então não há runs vermelhos por credencial expirada na `dev`.
- ✅ Mesmo fluxo `dev`/`main` já usado pelo grupo nas fases 1 e 2.
- ❌ Os dois caminhos usam o mesmo ambiente: um deploy manual da `dev` sobrescreve o que a `main` havia colocado, até
  o próximo merge na `main`. Aceitável com um ambiente e um desenvolvedor.
- ❌ Um merge na `main` fora de uma sessão do lab também falha por credencial. Mitigação: promover para a `main` só
  com o lab ligado.

**Evolução:** se um ambiente `prod` for necessário, a `main` passa a fazer deploy em `prod` e a `dev` em `hml`, sem
mudar repositórios nem topologia (RFC-003, Opção B).

#### Regra de proteção com um desenvolvedor só

O GitHub não deixa o autor aprovar o próprio PR. Até a consolidação, a proteção exige **PR + checks verdes**, com
**0 aprovações obrigatórias**. Na consolidação com o grupo, o mínimo sobe para 1 aprovação.

### Pipelines por tipo de repositório

Em todos os repositórios, o deploy segue a Option C: automático no push para a `main` e manual (`workflow_dispatch`)
a partir da `dev`.

- **Infra (`infra-k8s`, `infra-db`):** no PR, `fmt -check`, `validate` e `plan`, com o plano como artefato. No deploy,
  `apply`. O `destroy` é manual (`workflow_dispatch`), na ordem app → LB → banco → cluster.
- **Lambda:** no PR, testes e empacotamento. No deploy, `terraform apply` da função e da rota.
- **App:** o `ci.yml` atual (`./mvnw verify`). No deploy, build da imagem com tag pelo SHA, `kubectl apply` do overlay
  `hml` e smoke test pela URL do Gateway.

### Credenciais e state

- **Credenciais AWS:** `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` e `AWS_SESSION_TOKEN` como **secrets da
  Organization**, visíveis aos 4 repositórios e atualizados no início de cada sessão do lab. Não há OIDC (L2).
- **State:** um bucket S3 por conta de lab (nome derivado do número da conta, guardado como *variable* da
  Organization), uma chave de state por repositório, e `use_lockfile` para impedir dois `apply` ao mesmo
  tempo.
  > **Nota de implementação (2026-12-12):** o nome do bucket manteve o **sufixo aleatório** da fase 2
  > (`workshop-tfstate-<8 hex>`), e não o número da conta. *Variables* aparecem sem máscara nos logs públicos, e o
  > número da conta não pode aparecer neles (seção "Consequências"). O resto da decisão não muda. Registrado na
  > feature `terraform-pipeline-delivery`, decisão D12.
- **Segredos** (senha do banco, segredos JWT, chave do New Relic), nunca em `tfvars` versionado:
  - **Lambda:** SSM Parameter Store `SecureString`
    ([RFC-003](../rfc/RFC-003-nuvem-e-limitacoes-do-learner-lab.md), decisão 2);
  - **app no EKS:** secrets do environment `hml`, entregues ao pod como Secret do Kubernetes.

  Nenhuma pipeline imprime ARN ou número da conta (logs públicos).

### Local da documentação de arquitetura

#### Option D1: 5º repositório só de documentação

- ✅ Ponto neutro, sem "pertencer" a nenhum dos 4.
- ❌ Mais um repositório para proteger, documentar e dar acesso; foge dos 4 repositórios do enunciado; divide o
  histórico existente (ADR-001 a 008, RFC-001/002). Custo antecipado sem um problema que o justifique.

#### Option D2: documentação transversal no repositório da app; READMEs completos nos demais ✅ SELECIONADO

- **Documentação acoplada ao código** (specs SDD em `docs/features/`, OpenAPI, Postman, `manual-testing.md`) fica
  **sempre** no repositório do código que descreve. Isso preserva a regra do `AGENTS.md` de atualizar contrato e
  spec no mesmo PR que o código.
- **Documentação transversal** (RFCs, ADRs, diagramas de componentes e de sequência, ER) fica em `docs/` do
  repositório da app, que é o centro do sistema: a Lambda autentica para ela, a infra existe para rodá-la e o banco é
  dela.
- Os outros 3 repositórios têm um README completo (propósito, tecnologias, deploy, diagrama da sua parte) e uma seção
  "Arquitetura" com link para `docs/` da app. Uma decisão pequena e local vira uma seção do README, sem ADR própria.

Decidida por Santiago Silvestre em 2026-12-09. É uma decisão reversível: os documentos são Markdown e podem ser
movidos depois (por exemplo, se o grupo decidir publicar um site de documentação).

## Decision

O monorepo será dividido em **4 repositórios públicos** na Organization: `workshop-infra-k8s`, `workshop-infra-db`,
`workshop-auth-lambda` e `workshop-management-system`. As dependências são acíclicas, sempre via state remoto em
S3. Há **um único ambiente, `hml`**, confirmado como suficiente pelos avaliadores em 2026-12-09. Em cada
repositório, `dev` e `main` são protegidas e só recebem PR. O merge na **`main` faz deploy automático** no `hml`, e a
**`dev` faz deploy manual** (`workflow_dispatch`) para validar antes da promoção. O Terraform roda **na pipeline**,
com credenciais STS em secrets da Organization. A documentação transversal fica no repositório da app, e a
documentação acoplada ao código fica no repositório do código.

Fatores decisivos: atender o enunciado (4 repositórios, `main` protegida com deploy automático) com o menor número
de peças novas, validar no ambiente real antes de promover, sem dependência circular e sem duplicar documentação.

## Consequências

### Positivas ✅

- Cada repositório tem um dono claro e uma pipeline que só faz o seu pedaço.
- A ordem de provisionamento é explícita e sem ciclos.
- Credenciais do lab atualizadas uma vez por sessão para os 4 repositórios.
- Documentação sem duplicação e sem drift entre spec e código.

### Negativas ❌

- Mudanças que atravessam repositórios (ex.: view da Lambda criada por migration da app) exigem PRs coordenados, na
  ordem certa.
- Repositórios públicos expõem os logs das pipelines e o código de infraestrutura.
- Com 0 aprovações obrigatórias até a consolidação, a revisão de PR é um compromisso, não uma trava.
- Credenciais STS expiram: uma pipeline fora da sessão do lab falha por credencial, não por código.
- Um bucket de state por conta de lab: cada integrante recria o próprio.
- Sem ambiente de produção separado: o `hml` faz os dois papéis (aceito pelos avaliadores).

### Mitigação de Riscos

- Contratos entre repositórios explícitos e versionados: outputs do Terraform, a view do banco (RFC-004) e a URL do
  Gateway.
- Revisão de logs da pipeline antes de tornar cada repositório público; outputs sensíveis marcados `sensitive`.
- Aprovações obrigatórias sobem para 1 na consolidação com o grupo.
- O README de cada repositório explica como atualizar os secrets da Organization no início da sessão.

## Related ADRs

- **ADR-008:** Estratégia de ambientes. Esta ADR move o Terraform da AWS do PC para a pipeline e divide `infra/` em
  repositórios próprios.
- **ADR-009:** API Gateway e padrão de comunicação. Define os componentes que `infra-k8s` e `auth-lambda`
  provisionam.

## References

- [RFC-003](../rfc/RFC-003-nuvem-e-limitacoes-do-learner-lab.md): restrições do lab e topologia de ambiente único.
- GitHub `workflow_dispatch`: https://docs.github.com/actions/using-workflows/events-that-trigger-workflows#workflow_dispatch
- GitHub environments (deployment branches): https://docs.github.com/actions/deployment/targeting-different-environments/using-environments-for-deployment
- [RFC-004](../rfc/RFC-004-autenticacao-de-cliente-por-cpf.md): contrato da view entre app e Lambda.
- GitHub protected branches: https://docs.github.com/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches
- Terraform `terraform_remote_state`: https://developer.hashicorp.com/terraform/language/state/remote-state-data

## Approval Checklist

- [x] Documentação transversal no repositório da app (Option D2), decidida por Santiago Silvestre em 2026-12-09.
- [x] Divisão em 4 repositórios e dependências aprovadas por Santiago Silvestre em 2026-12-11.
- [x] Nomes de branch `dev`/`main` (os já usados pelo projeto), decididos por Santiago Silvestre em 2026-12-09.
- [x] Ambiente único `hml`: suficiente para a avaliação, confirmado pelos avaliadores ao Santiago Silvestre em
      2026-12-09.
- [x] Deploy automático na `main` e manual na `dev`, decidido por Santiago Silvestre em 2026-12-09.
- [x] Nomes dos repositórios confirmados por Santiago Silvestre em 2026-12-11 (conferidos com os 4 repositórios
      públicos da Organization `workshop-ms-soat17`).

---

**Last Updated:** 2026-12-11  
**Decision Maker:** Santiago Silvestre  
**Status:** Accepted — aprovada por Santiago Silvestre em 2026-12-11 (antes Proposed, com o item D2 já decidido)

# RFC 003: Nuvem da fase 3 e limitações do AWS Learner Lab

**Status:** Accepted  
**Date:** 2026-12-09  
**Author:** Santiago Silvestre (redação assistida)  
**Approved by:** Santiago Silvestre, 2026-12-11  
**Affected areas:** infraestrutura AWS (EKS, RDS, API Gateway, Lambda), pipelines dos 4 repositórios  
**Related decisions:** ADR-008, ADR-009, ADR-010, RFC-004

---

> **Natureza:** RFC de discovery da plataforma; não autoriza implementação. Decisões arquiteturais que dela saírem
> são registradas em ADR (ADR-009, ADR-010) e detalhadas nas specs SDD de cada passo.

## Objetivo

Definir onde e como a fase 3 roda na nuvem: provedor, região, topologia de ambientes, orçamento e as
restrições reais do AWS Academy Learner Lab, confirmadas na prática em 2026-12-08 (passo 1a). A fase 3 exige, além
do que a fase 2 já entregou (EKS + RDS por Terraform, HPA, CI/CD):

- API Gateway na frente da aplicação;
- uma função serverless que autentica o cliente por CPF;
- 4 repositórios com Terraform executado na pipeline;
- `main` protegida com deploy automático (um único ambiente, `hml`, basta para a avaliação: confirmado com os
  avaliadores em 2026-12-09);
- monitoramento com New Relic.

## Provedor e região

**AWS, região `us-east-1`**, no AWS Academy Learner Lab. É a única conta de nuvem disponível sem custo para o grupo,
e a fase 2 já foi validada nela, em `us-east-1`. Alternativas (conta AWS pessoal,
outra nuvem) foram descartadas por custo e por exigirem cartão de crédito de cada integrante.

## Restrições confirmadas do Learner Lab (passo 1a, 2026-12-08)

| # | Restrição | Evidência | Impacto no desenho |
|---|---|---|---|
| L1 | Credenciais temporárias (STS) que expiram a cada sessão (~4 h) | Fase 2 (ADR-008) | Pipelines usam secrets **no nível da GitHub Organization**, atualizados 1 vez por sessão para os 4 repositórios |
| L2 | `iam:CreateRole` negado; só existe a `LabRole` | `AccessDenied` no CloudShell | Lambda e node group usam a `LabRole`; **não há OIDC do GitHub** (exige role própria) |
| L3 | Trust da `LabRole` inclui `lambda.amazonaws.com` | `get-role` | Lambda é viável sem role nova |
| L4 | Lambda dentro de VPC funciona, mas sem IP público | Teste na VPC padrão, HTTP 200 | Lambda nas **subnets privadas** (com NAT) para alcançar RDS e SSM |
| L5 | HTTP API + integração Lambda funcionam | Quick create, `ok fase 3`, HTTP 200 | API Gateway do tipo **HTTP API** |
| L6 | VPC Link existe só em `use1-az1` e `use1-az2`; **`use1-az3` recusa** (mesma AZ que já recusa EKS) | `create-vpc-link` | Subnets definidas por **AZ ID**, não por nome (o nome é embaralhado por conta) |
| L7 | VPC Link do HTTP API só aceita **NLB/ALB**; o Service `LoadBalancer` da fase 2 criou um Classic LB | Documentação + fase 2 | Exposição da app muda no passo 5 (ver RFC-004 e ADR-009) |
| L8 | Secrets Manager e SSM Parameter Store `SecureString` funcionam | Criar/ler/apagar | Segredos da Lambda no SSM (gratuito no nível padrão) |
| L9 | EKS `1.32`–`1.37`, RDS MySQL 8.4 disponíveis | `describe-cluster-versions` | Mantém as versões da fase 2 |
| L10 | Conta nova: bucket `workshop-tfstate-*` não existe; crédito de **US$ 50** | `s3 ls`, painel do lab | Recriar o bucket do state no passo 3 (`infra/aws/bootstrap/`) |
| L11 | CloudShell abre sem região configurada | `aws configure get region` vazio | Roteiros começam com `aws configure set region us-east-1` |
| L12 | A saída do CLI expõe número da conta e e-mail (ARN `voclabs/...`) | `sts get-caller-identity` | Docs usam `<conta>`; logs de Actions públicos não imprimem ARN; desfocar no vídeo |

Cada integrante do grupo tem a **própria** conta de lab. Por isso nada no código pode depender do número da conta ou
do nome de uma AZ: tudo vem de variável, data source ou AZ ID.

## Topologia de ambientes

**Decisão de escopo (2026-12-09):** os avaliadores confirmaram ao Santiago que **um único ambiente basta** para a
avaliação. A fase 3 terá só o ambiente **`hml`** (homologação). As outras opções ficam registradas pelo raciocínio e
como caminho de evolução.

### Opção A: dois clusters EKS e dois RDS (`hml` e `prod`)

Isolamento total, mas cada cluster custa cerca de US$ 0,10/h (plano de controle), mais os nodes e o NAT. Dobra o
consumo de crédito e o tempo de provisionamento (~15–20 min por cluster) e mais que dobra o tempo do `destroy`.
Descartada.

### Opção B: um cluster com namespaces `hml` e `prod`, um RDS com dois bancos

Separação lógica (namespace, banco, usuário, segredo) com o custo de um ambiente só. Era a recomendação enquanto se
supunha que dois ambientes eram obrigatórios. Fica como **evolução**: acrescentar `prod` é criar um namespace, um
banco e um environment, sem mudar a topologia.

### Opção C: só produção na AWS, homologação local (kind)

Não exercita o deploy automático na infraestrutura da AWS. Descartada.

### Opção D: um único ambiente `hml` ✅ recomendada

- **Kubernetes:** namespace `hml` no EKS, com Deployment, HPA, ConfigMap e Secret.
- **Banco:** uma instância RDS com o banco `workshop_hml`, o usuário MySQL da app e o usuário somente-leitura da
  Lambda (RFC-004).
- **API Gateway e Lambda:** um HTTP API e uma Lambda.
- **Deploy:** automático no merge para a `main` e manual (`workflow_dispatch`) a partir da `dev`, para validar antes
  de promover ([ADR-010](../adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md)).

Vantagens: atende à avaliação com o menor custo e o menor número de peças, e simplifica pipelines, secrets e o
`destroy`. Desvantagem: não há ambiente separado de produção. Isso foi aceito pelos avaliadores e fica registrado como
desvio consciente de uma operação real.

## Orçamento estimado

Valores aproximados de `us-east-1`, sob demanda. **Conferir na AWS Pricing Calculator antes do passo 3.**

| Recurso | Quantidade | ≈ US$/h |
|---|---|---|
| EKS (plano de controle) | 1 | 0,10 |
| Nodes `t3.medium` | 2 | 0,083 |
| NAT Gateway | 1 | 0,045 |
| RDS MySQL `db.t3.micro` | 1 | 0,017 |
| NLB interno | 1 | 0,023 |
| HTTP API, Lambda, SSM, CloudWatch | — | ≈ 0 no volume do projeto |
| **Total ligado** | | **≈ 0,27** |

Com US$ 50, dá cerca de **185 h de ambiente ligado**. O calendário (passos 3 a 8) precisa de umas 25 a 35 h de
ambiente, então sobra margem para erros. A regra da fase 2 continua valendo: **`destroy` ao fim de cada sessão**, na
ordem app → LB → banco → cluster. O New Relic é externo à AWS e não consome esse crédito.

## Riscos e mitigações

| Risco | Mitigação |
|---|---|
| Crédito acabar antes do ensaio final (29/12) | `destroy` por sessão; conferir o saldo no início de cada sessão; a estimativa acima é o limite de alerta |
| Credenciais expirarem no meio de um `apply` na pipeline | Atualizar os secrets da Organization **no início** de cada sessão; jobs de Terraform com `use_lockfile` para não corromper o state |
| Outro integrante rodar o Terraform e cair numa AZ sem EKS/VPC Link | `availability_zone_id` (`use1-az1`, `use1-az2`) no Terraform |
| Vazamento de conta/e-mail em logs públicos (repos públicos) | Não imprimir `get-caller-identity` nem ARNs na pipeline; mascarar outputs |
| Lambda dentro da VPC sem saída para APIs da AWS | Subnets privadas com rota para o NAT (L4) |

## Decisões (aprovadas por Santiago Silvestre em 2026-12-11)

1. **Topologia:** Opção D, um único ambiente `hml`, conforme a confirmação dos avaliadores (2026-12-09).
2. **Cofre de segredos da Lambda:** SSM Parameter Store `SecureString`, nível padrão, em vez do AWS Secrets Manager.
   - Os dois criptografam com KMS e funcionam no lab (L8). A diferença real é que o Secrets Manager oferece rotação
     automática e integração com o RDS, cobrando US$ 0,40 por segredo/mês mais as leituras.
   - A rotação não traz ganho aqui: o ambiente é recriado a cada sessão do lab (`destroy` ao fim de cada uma), e a
     rotação gerenciada exige uma Lambda de rotação com role própria, que o lab não permite criar (L2).
   - Cada segredo novo (por exemplo, um por emissor de token, RFC-004) não custa nada a mais no SSM.
   - **Evolução futura:** migrar para o Secrets Manager se houver um ambiente de produção duradouro ou exigência de
     rotação periódica. A troca é local à Lambda e ao Terraform do parâmetro, sem efeito em domínio ou contratos.
   - Os segredos da aplicação no EKS continuam em Secret do Kubernetes, alimentado pelo environment `hml`
     ([ADR-010](../adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md)).
3. **Restrições L1–L12:** ficam documentadas de forma permanente nesta RFC, que é o registro de discovery; a ADR-008
   não recebe apêndice.

## Consequências

- A pipeline e o Terraform da fase 3 são desenhados para um único ambiente `hml`. Acrescentar `prod` segue a Opção B.
- O Terraform da Lambda cria parâmetros `SecureString` no SSM; nenhum segredo vai para `tfvars` versionado nem para
  log.
- A Lambda precisa de rota de saída (NAT, L4) para ler o SSM a partir das subnets privadas.
- Mudanças nas restrições do lab (por exemplo, numa conta nova) atualizam a tabela L1–L12 desta RFC.

## Referências

- [ADR-008](../adr/ADR-008-estrategia-de-ambientes-kind-local-e-aws.md): estratégia de ambientes da fase 2.
- [ADR-009](../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md) e
  [ADR-010](../adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md): decisões que consomem esta RFC.
- [RFC-004](RFC-004-autenticacao-de-cliente-por-cpf.md): autenticação por CPF.
- AWS Pricing Calculator: https://calculator.aws/
- AZ IDs: https://docs.aws.amazon.com/ram/latest/userguide/working-with-az-ids.html

---

**Last Updated:** 2026-12-11  
**Status:** Accepted (aprovada em 2026-12-11; antes Draft)

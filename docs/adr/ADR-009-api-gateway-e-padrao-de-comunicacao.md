# ADR 009: API Gateway e padrão de comunicação da fase 3

**Status:** Accepted  
**Date:** 2026-12-09  
**Deciders:** Santiago Silvestre  
**Affected By:** plataforma (borda HTTP, exposição da app no EKS, Lambda de autenticação); `identity` (validação de
token, ver RFC-004); nenhum outro bounded context muda de comportamento

---

## Context

Na fase 2, a app ficava exposta diretamente na internet por um Service `LoadBalancer` do Kubernetes, que no EKS do
lab criou um Classic Load Balancer público, restrito por `loadBalancerSourceRanges`. A fase 3 exige:

- um **API Gateway** na frente da aplicação;
- uma **função serverless** de autenticação por CPF, também atrás do Gateway;
- a definição do padrão de comunicação entre os componentes (cliente, Gateway, Lambda, app, banco).

Restrições confirmadas no lab (RFC-003, passo 1a):

- o HTTP API funciona com integração Lambda;
- o VPC Link funciona só em `use1-az1`/`use1-az2`;
- o VPC Link do HTTP API só aceita **NLB ou ALB**, não Classic LB;
- a Lambda dentro da VPC não tem IP público.

## Problem Statement

A decisão precisa:

- colocar **todo** acesso externo atrás de um ponto único (Gateway), sem a app exposta diretamente;
- rotear `/auth/...` para a Lambda e `/api/...` para a app no EKS;
- funcionar com as permissões do lab (sem roles novas, ou seja, sem IRSA para controladores do cluster);
- servir o ambiente único `hml` (RFC-003, Opção D), sem impedir um `prod` futuro;
- ser síncrona e simples: o fluxo de autenticação e as APIs são requisição/resposta.

## Considered Options

### Option 1: HTTP API + VPC Link + NLB interno ✅ SELECIONADO

Um HTTP API (um por ambiente; hoje só `hml`) com duas rotas principais: `POST /auth/customer` → integração Lambda,
e `ANY /api/{proxy+}` (mais a rota de health) → VPC Link → **NLB interno** na frente do Service da app no namespace do ambiente. A app
deixa de ter endereço público.

- ✅ Mais barato e simples dos tipos de API Gateway; testado no lab.
- ✅ A app só é alcançável pelo Gateway (o NLB é interno, dentro da VPC).
- ❌ Exige trocar o Classic LB da fase 2 por um NLB interno. Como criar o NLB (anotação do Service ou Terraform
  apontando para um NodePort) depende de teste no passo 5, porque o AWS Load Balancer Controller precisa de uma role
  própria, e o lab não permite criar roles.

### Option 2: REST API + VPC Link + NLB

O tipo mais antigo, com validação de requisição, cache e planos de uso.

- ✅ Mais recursos de borda.
- ❌ Mais caro e mais complexo; nenhum dos recursos extras é exigido. Também exige NLB.

### Option 3: Gateway na frente do LB público atual (integração HTTP pública)

O HTTP API encaminha para a URL pública do Classic LB da fase 2.

- ✅ Nenhuma mudança na exposição da app.
- ❌ A app continua pública: dá para chamar o LB direto, sem passar pelo Gateway, o que esvazia o propósito.
  Descartada.

### Option 4: Ingress controller (NGINX) no cluster, sem API Gateway da AWS

- ❌ Não atende "API Gateway" como serviço gerenciado pedido no enunciado, e a Lambda ficaria fora do mesmo ponto de
  entrada. Descartada.

### Padrão de comunicação

| De → para | Estilo | Observação |
|---|---|---|
| Cliente → Gateway | HTTPS síncrono | URL pública do HTTP API (stage `$default`) |
| Gateway → Lambda | Invocação síncrona (proxy) | Autorizada por resource-based policy |
| Gateway → app | HTTP síncrono via VPC Link → NLB interno | Header `Authorization` repassado sem alteração |
| Lambda → RDS | MySQL (TCP 3306) na subnet privada | Usuário somente-leitura numa view (RFC-004, 3B) |
| App → RDS | MySQL (TCP 3306) | Como na fase 2 |
| Módulos internos da app | Chamadas Java + eventos Spring Modulith | Sem mudança ([ADR-005](ADR-005-inter-module-integration-contract.md)) |

Não há comunicação assíncrona entre Lambda e app; nenhuma fila (SQS) ou barramento é introduzido, porque nenhum
requisito pede.

## Decision

Será adotado um **API Gateway HTTP API por ambiente**, com rota de autenticação integrada à **Lambda** e rotas da
aplicação encaminhadas por **VPC Link a um NLB interno** na frente do Service da app no EKS. Toda a comunicação
externa é **síncrona, por requisição/resposta**. A app deixa de ter endereço público. A validação do JWT continua na
app (RFC-004, opção 2a), e o Gateway só roteia e aplica throttling.

Fatores decisivos: é a opção mais simples e barata que torna o Gateway de fato o único ponto de entrada, e todos os
seus componentes já foram validados no lab, exceto a criação do NLB, que fica como risco do passo 5.

## Consequências

### Positivas ✅

- Ponto único de entrada para Lambda e app, com throttling na borda.
- A app sai da internet: reduz a superfície de ataque em relação à fase 2.
- Desenho replicável: um `prod` futuro seria outro HTTP API e outro NLB, com custo zero do Gateway parado.

### Negativas ❌

- O token inválido ainda chega à app (a validação não é feita na borda).
- Troca de Classic LB por NLB interno muda os manifestos da fase 2 e o smoke test da pipeline (que hoje chama o LB).
- Um NLB interno (~US$ 0,0225/h enquanto existir).
- VPC Link e NLB só nas AZs `use1-az1`/`use1-az2`.

### Mitigação de Riscos

- No passo 5, testar primeiro a anotação de NLB interno no Service. Se o controlador do EKS não criar o NLB com a
  `LabRole`, criar o NLB por Terraform, com target group nos nodes (NodePort).
  **Nota (2026-12-19):** escolhido direto o Terraform, no `workshop-infra-k8s`, sem testar a anotação. Pela anotação, o
  ARN do NLB só existiria depois do deploy da app, que passaria a criar infraestrutura (contra a ADR-010). Ver a
  decisão D1 da [technical-spec](../features/platform/api-gateway-application-routing/technical-spec.md).
- O smoke test passa a chamar a URL do Gateway.
- Lambda Authorizer e RS256 + JWKS ficam registrados na RFC-004 como evolução, se a validação precisar ir para a
  borda.

## Related ADRs

- **ADR-003:** Authentication Strategy. A validação HS256 continua na app; esta ADR só muda o caminho de rede.
- **ADR-005:** Inter-module integration contract. A comunicação interna entre módulos não muda.
- **ADR-007:** External gateway HMAC authentication. O callback externo com HMAC passa a entrar pelo API Gateway,
  sem mudar a verificação.
- **ADR-008:** Estratégia de ambientes. Substitui a exposição por Classic LB público na AWS.
- **ADR-010:** Repositórios e CI/CD. Define em qual repositório o Gateway e a Lambda são provisionados.

## References

- [RFC-003](../rfc/RFC-003-nuvem-e-limitacoes-do-learner-lab.md): restrições L5–L7 do lab.
- [RFC-004](../rfc/RFC-004-autenticacao-de-cliente-por-cpf.md): autenticação por CPF.
- HTTP API private integrations: https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-develop-integrations-private.html

## Approval Checklist

- [x] HTTP API + VPC Link + NLB interno aprovado por Santiago Silvestre em 2026-12-11.
- [x] Criação do NLB interno por Terraform validada no lab em 2026-12-26 (CP8 da `api-gateway-application-routing`).

---

**Last Updated:** 2026-12-26  
**Decision Maker:** Santiago Silvestre  
**Status:** Accepted — aprovada por Santiago Silvestre em 2026-12-11; o NLB interno será criado por
Terraform (nota de 2026-12-19), e foi validado no lab em 2026-12-26; a decisão não muda

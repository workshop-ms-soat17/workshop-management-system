# ADR 011: Escala automática da aplicação com HPA por CPU

**Status:** Proposed  
**Date:** 2026-12-29  
**Deciders:** a definir na revisão do grupo  
**Affected By:** plataforma (`k8s/`, `workshop-infra-k8s`); nenhum bounded context muda de comportamento

---

## Context

A oficina se expandiu para várias unidades, e a fase 3 pede escalabilidade e alta disponibilidade. A carga não é
constante: há pico na abertura da oficina e quase nada à noite.

O HPA (Horizontal Pod Autoscaler) já existe desde a fase 2 e foi definido na especificação da infraestrutura. Esta ADR
registra a decisão e o motivo, porque ela afeta o custo, a disponibilidade e a forma de escrever o código: qualquer
requisição pode cair em qualquer pod.

Restrições:

- o cluster tem 2 nodes `t3.medium` (2 vCPU e 4 GiB cada), em quantidade fixa;
- o Learner Lab não permite criar roles de IAM (RFC-003, L2);
- o crédito é de US$ 50.

## Problem Statement

A decisão precisa:

- aumentar a capacidade no pico e reduzir depois, sem ação manual;
- manter o serviço no ar se um pod falhar;
- não perder requisições durante a escala;
- caber nos 2 nodes e usar só o que o lab oferece.

## Considered Options

### Option 1: HPA por CPU ✅ PROPOSTA

O Kubernetes ajusta o número de pods para manter o uso médio de CPU perto de 70% do reservado.

- ✅ Nativo do Kubernetes. Só precisa do metrics-server, já instalado como add-on do EKS.
- ✅ Testado nos dois ambientes, sem requisições perdidas (ver "Evidências").
- ❌ A CPU é um sinal indireto: uma fila causada por banco lento não aumenta a CPU, e o HPA não reage.
- ❌ Um pod novo leva dezenas de segundos para ficar pronto, então um pico muito curto acaba antes da ajuda chegar.

### Option 2: HPA por CPU e memória

Era o desenho original. No teste de 2026-10-18, a escala desceu de 3 para 2 pods e parou, sem voltar ao mínimo de 1. A
JVM não devolve a memória depois do pico, e o HPA entende que ainda há demanda. Descartada por medição.

### Option 3: número fixo de pods

- ✅ É a opção mais simples e previsível.
- ❌ Ou sobra capacidade o dia todo, ou falta no pico. Também não atende ao requisito de escalabilidade.

### Option 4: HPA por requisições ou latência

- ✅ Mede o que o usuário sente, e não um sinal indireto.
- ❌ Exige um componente a mais no cluster para entregar essas métricas ao HPA (Prometheus Adapter ou KEDA).

É a evolução mais provável, se a CPU se mostrar um sinal ruim com carga real.

### Option 5: escala vertical (VPA)

Em vez de mais pods, dá mais CPU e memória a cada pod. Não melhora a disponibilidade, porque continua dependendo de
poucos pods, e entra em conflito com o HPA quando os dois usam a CPU. Descartada.

## Decision

Propõe-se manter o **HPA por CPU**, com estes parâmetros:

| Parâmetro | Local (kind) | AWS | Motivo |
| --- | --- | --- | --- |
| Alvo de CPU | 70% de 250m | 70% de 250m | Deixa folga enquanto o pod novo sobe |
| Mínimo de pods | 1 | 2 | Na AWS, o serviço continua se um pod cair |
| Máximo de pods | 3 | 4 | Cabe nos 2 nodes e limita o custo e as conexões com o banco |
| Espera para reduzir | 60 s | 120 s | Evita remover pods em uma queda breve da carga |

A decisão tem duas condições:

- **A aplicação não guarda estado no pod.** A autenticação usa JWT, sem sessão, e os dados ficam no MySQL.
- **O número de pods pertence ao HPA.** O Deployment não declara `replicas`, para um deploy não desfazer a escala.

O número de nodes continua fixo. A escala automática de nodes (Cluster Autoscaler ou Karpenter) fica como evolução.

### Evidências

| Ambiente e data | Escala | Requisições | Falhas | p95 |
| --- | --- | --- | --- | --- |
| kind, 2026-10-18 | 1 → 3 → 1 | 6727 | 0 | 77 ms |
| kind, 2026-10-27 | 1 → 3 → 1 | 6708 | 0 | 77 ms |
| EKS, 2026-10-24 | 2 → 4 → 2 | 4887 | 0 | 367 ms |

O p95 é o tempo que 95% das requisições não ultrapassam. O teste do EKS é da fase 2: a carga vinha de fora, por um load
balancer que não existe mais, e a aplicação rodava sem o agente de observabilidade. **O teste não foi repetido com a
arquitetura da fase 3.** Os tempos do kind e do EKS não são comparáveis, porque o caminho de rede é outro.

## Consequências

### Positivas ✅

- A capacidade acompanha a carga sem ação manual, entre 2 e 4 pods.
- A falha de um pod não tira o serviço do ar.
- O máximo de 4 pods funciona como teto de consumo.
- O endereço não muda durante a escala: o tráfego só chega a pods prontos.

### Negativas ❌

- **Os nodes não escalam.** Acima de 4 pods, a capacidade só cresce com mudança no Terraform.
- **O banco não escala junto.** Cada pod abre até 10 conexões (padrão do Spring Boot), ou seja, até 40 com 4 pods e 50
  durante um deploy. O limite do `db.t3.micro` não foi medido.
- **A tarefa que expira orçamentos roda em todos os pods.** Ela é executada a cada 60 s em cada um. Dois pods podem
  processar o mesmo orçamento, e esse caso não tem teste.
- **Os 2 pods podem ficar no mesmo node.** O Kubernetes tende a separá-los, mas nenhuma regra obriga. Se ficarem
  juntos, a falha do node derruba os dois até serem recriados.

### Mitigação de Riscos

- Repetir o teste de carga no EKS com a arquitetura atual, de dentro do cluster, conforme o
  [guia](../operations/load-testing-hpa.md). Pela internet, o limite do API Gateway barraria a carga antes da escala.
- Acompanhar CPU, memória e número de pods no New Relic.
- Medir as conexões do RDS durante o teste antes de aumentar o máximo de pods.
- Evolução: executar a expiração em um só lugar, com uma trava no banco ou um CronJob do Kubernetes.
- Evolução: declarar a distribuição entre nodes (`topologySpreadConstraints`).

## Related ADRs

- **ADR-001:** Escolha do Banco de Dados (MySQL). O banco é compartilhado por todos os pods e limita o máximo da escala.
- **ADR-003:** Authentication Strategy. O JWT sem sessão permite que qualquer pod atenda qualquer requisição.
- **ADR-008:** Estratégia de ambientes. Define os dois ambientes em que o HPA roda.
- **ADR-009:** API Gateway e padrão de comunicação. O limite por rota protege a aplicação antes de a escala agir.

## References

- [Teste de carga e escala automática](../operations/load-testing-hpa.md)
- [Especificação da infraestrutura](../features/platform/kubernetes-infrastructure-delivery/technical-spec.md) e
  [evidências dos testes](../features/platform/kubernetes-infrastructure-delivery/implementation-plan.md)
- Horizontal Pod Autoscaling: https://kubernetes.io/docs/tasks/run-application/horizontal-pod-autoscale/

## Approval Checklist

- [ ] HPA por CPU e parâmetros revisados pelo grupo.
- [ ] Riscos aceitos: nodes fixos, expiração em todos os pods e distribuição entre nodes sem garantia.
- [ ] Teste de carga repetido no EKS com a arquitetura da fase 3 (pode ficar pendente, a critério do grupo).

---

**Last Updated:** 2026-12-29  
**Decision Maker:** a definir na revisão do grupo  
**Status:** Proposed, aguardando a revisão do grupo

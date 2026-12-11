# RFC 002: Consolidação de entrada, diagnóstico e status da Service Order

**Status:** Implemented  
**Date:** 2026-08-20  
**Author:** Matheus Apostulo  
**Approved by:** —  
**Affected areas:** `servicelifecycle` (`serviceorder`, `technician`)  
**Related decisions:** AD-010 (`statusSnapshot`, `docs/Architecture-Decisions.md`)

---

> **Natureza:** RFC de discovery; não autoriza implementação nem altera features aprovadas. As decisões foram
> implementadas pelas quatro features listadas em "Consequências", seguindo o gate SDD.

## Objetivo

Separar e alinhar quatro conceitos que hoje estão parcialmente ausentes ou misturados:

1. triagem inicial feita pelo Service Advisor;
2. atribuição planejada de quem fará o diagnóstico;
3. autoria efetiva do diagnóstico;
4. visão resumida do andamento da Service Order.

## Escopo e segregação

Este plano cobre somente entrada da SO, atribuição e autoria do diagnóstico e projeção de status. Permanecem
independentes:

- `start-execution`, que continua sendo um comando explícito por endpoint;
- geração e persistência da Estimate e decisão de suas linhas;
- Stock Reservation, acompanhada no
  [plano da feature](../features/stockprocurement/stock-item-reservation/implementation-plan.md).

Esses fluxos não devem ser alterados como efeito colateral desta discovery.

## Fluxo proposto

1. O Service Advisor cria a Service Order e registra `initialAssessment`, com as informações iniciais do cliente e do
   veículo.
2. O Service Advisor define `diagnosisAssigneeId`, indicando o Technician planejado para fazer o diagnóstico.
3. O Technician realiza o diagnóstico. Nesse momento são criadas as Service Executions e cada uma recebe o mesmo
   `diagnosisId`, `diagnosedByTechnicianId` e `diagnosedAt`.
4. Cada Service Execution pode receber seu próprio `assignedTechnicianId`, inclusive diferente do autor do diagnóstico.
5. O detalhamento operacional fica nas Service Executions; a Service Order mantém apenas uma projeção resumida em
   `statusSnapshot`.

## Responsabilidade dos dados

| Dado | Onde fica | Significado |
|---|---|---|
| `initialAssessment` | Service Order | Triagem não técnica registrada pelo Service Advisor na criação |
| `diagnosisAssigneeId` | Service Order | Technician planejado; pode mudar antes do diagnóstico |
| `diagnosisId` | Service Execution | Agrupa as execuções criadas pelo mesmo diagnóstico |
| `diagnosedByTechnicianId` | Service Execution | Technician que efetivamente realizou o diagnóstico |
| `diagnosedAt` | Service Execution | Momento em que o diagnóstico foi registrado |
| `assignedTechnicianId` | Service Execution | Technician responsável por executar aquele serviço específico |

`diagnosisAssigneeId` não substitui `diagnosedByTechnicianId`: o primeiro representa planejamento e o segundo,
auditoria do que realmente ocorreu.

## Regras mínimas

- `initialAssessment` é um texto livre e não contém serviços, materiais, preços ou conclusão técnica. Evita-se o nome
  `preDiagnosis` no código para não confundir triagem com `Diagnosis`.
- A atribuição do diagnóstico acontece antes da criação das Service Executions e, por isso, pertence à Service Order.
- A autoria do diagnóstico é registrada quando as Service Executions são criadas e não deve ser inferida apenas da
  atribuição planejada.
- A atribuição para execução é independente: diferentes Technicians podem executar os serviços diagnosticados.

## Consistência de `statusSnapshot`

`statusSnapshot` deve ser tratado como uma projeção genérica, e não como substituto do status de cada Service
Execution. Para estados simultâneos, prevalece a fase ativa mais avançada:

1. `DELIVERED`;
2. `COMPLETED`, quando todo o trabalho aplicável estiver encerrado;
3. `IN_PROGRESS`, quando existir execução `READY` ou `IN_PROGRESS`;
4. `AWAITING_ITEMS`, quando não houver execução pronta/em andamento e alguma estiver aguardando itens;
5. `AWAITING_APPROVAL`, quando houver linhas enviadas ainda sem decisão;
6. `IN_DIAGNOSIS`, enquanto o diagnóstico estiver aberto;
7. `RECEIVED`, quando nenhuma das condições anteriores se aplicar.

A resposta unificada da Service Order deve expor `statusSnapshot` e as Service Executions. Assim, por exemplo, uma SO
pode estar genericamente `IN_PROGRESS` enquanto uma execução específica permanece `AWAITING_ITEMS`.

## Decisões

Resolvidas nas specs funcionais aprovadas por Matheus Apostulo em 2026-08-22:

1. **`initialAssessment`:** nome confirmado; obrigatório na criação da Service Order, com texto não vazio
   ([service-order-initial-assessment](../features/servicelifecycle/service-order-initial-assessment/functional-spec.md)).
2. **`diagnosisAssigneeId`:** registrar um Diagnosis exige a atribuição prévia
   ([assign-diagnosis-assignee](../features/servicelifecycle/assign-diagnosis-assignee/functional-spec.md)).
3. **`diagnosedByTechnicianId`:** provisoriamente obrigatório no request do diagnóstico, como autoria declaratória,
   não como identidade autenticada; `diagnosedAt` não é aceito do chamador
   ([diagnosis-authorship](../features/servicelifecycle/diagnosis-authorship/functional-spec.md)).
4. **Todas as execuções rejeitadas:** a Service Order fica `COMPLETED`
   ([service-order-status-projection](../features/servicelifecycle/service-order-status-projection/functional-spec.md)).
5. **Execução `READY`:** mapeada para o snapshot genérico `IN_PROGRESS` (mesma spec do item 4).

## Consequências

- As quatro features foram implementadas na ordem do
  [plano integrado](../features/servicelifecycle/service-order-intake-diagnosis-status/implementation-plan.md) e
  entregues no PR #23 (2026-08-23), com OpenAPI, Postman, migrations aditivas e testes.
- A estratégia de `statusSnapshot` foi ratificada na AD-010 de `docs/Architecture-Decisions.md`.
- A autoria do diagnóstico continua declaratória até existir identidade autenticada aplicável; o risco ficou
  registrado na revisão de segurança da feature.
- Este detalhamento não foi incluído em `docs/Architecture-Decisions.md`: são decisões funcionais, e a separação por
  tema evita misturá-las às decisões arquiteturais consolidadas.

## Referências

- [Service Order](https://miro.com/app/board/uXjVH9faCu4=/?moveToWidget=3458764678560725739)
- [Ubiquitous Language](https://miro.com/app/board/uXjVH9faCu4=/?moveToWidget=3458764679684049703)
- [Requirements and Refinement](https://miro.com/app/board/uXjVH9faCu4=/?moveToWidget=3458764679721508363)

---

**Last Updated:** 2026-12-11  
**Status:** Implemented (aceita e implantada; decisões registradas e formato alinhado ao `RFC-template.md` em
2026-12-11)

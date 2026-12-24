# RFC 005: Observabilidade com New Relic

**Status:** Accepted\
**Date:** 2026-12-09  
**Author:** Santiago Silvestre (redação assistida)  
**Approved by:** Santiago Silvestre, 2026-12-11 (versão original) e 2026-12-24 (revisão da instrumentação, opção 1B)\
**Affected areas:** aplicação (logs, agente APM), cluster EKS, dashboards e alertas no New Relic  
**Related decisions:** ADR-006, RFC-002

---

> **Natureza:** RFC de discovery; não autoriza implementação. A instrumentação passa pelo gate SDD no passo 6.

## Revisão proposta em 2026-12-15 e aprovada em 2026-12-24

Adotar a **opção 1B** para instrumentar a aplicação Java com OpenTelemetry e exportar a telemetria
via OTLP ao New Relic. A proposta aproxima a implementação do conteúdo praticado na disciplina
de Observabilidade da pós-graduação. O New Relic permanece como destino e a integração Kubernetes
via `nri-bundle` permanece prevista para CPU e memória.

A especificação técnica deverá definir como propagar o contexto, incluir o identificador do trace nos
logs JSON e exportar cada sinal sem duplicar a ingestão. A correlação do fluxo de autenticação pelo
Gateway e pela Lambda segue como critério funcional.

Santiago Silvestre aprovou esta revisão em 2026-12-24. Ela substitui o item 1 do histórico de 2026-12-11 (opção 1A) e a
consequência de amarração ao agente do New Relic. As demais decisões de 2026-12-11 continuam válidas.

## Objetivo

A fase 3 exige:

- **monitoramento** de latência das APIs, consumo de CPU e memória no Kubernetes, healthcheck/uptime e alertas de
  falha no processamento de ordens de serviço;
- **logs** estruturados em JSON com correlação (traceId);
- **dashboards** com volume diário de OS, tempo médio por status (Diagnóstico, Execução, Finalização) e erros e falhas
  de integração.

A ferramenta já foi escolhida (2026-12-08): **New Relic, plano gratuito permanente**. Esta RFC decide **como** levar
cada sinal até ela.

## Conceitos em uma linha

- **Métrica:** número ao longo do tempo (latência, CPU).
- **Log:** registro de um acontecimento.
- **Trace:** caminho de uma requisição pelos componentes.
- **APM (Application Performance Monitoring):** monitoramento da aplicação por dentro (tempo por endpoint, erros,
  consultas ao banco), normalmente coletado por um **agente** que roda junto da JVM.
- **NRQL:** linguagem de consulta do New Relic, parecida com SQL, usada em dashboards e alertas.

## Estado atual

- `spring-boot-starter-actuator` já está no `pom.xml`, com probes de liveness/readiness usadas pelo Kubernetes
  (fase 2).
- Logs em texto puro; nenhum traceId.
- Nenhuma métrica de negócio emitida.
- [ADR-006](../adr/ADR-006-average-service-execution-time.md) define o tempo médio de execução como
  `completedAt − startedAt` das `ServiceExecution` concluídas, calculado sob demanda.

## Questão 1: como coletar APM, traces e latência

### Opção 1A: agente Java do New Relic na imagem (decisão anterior)

O `newrelic.jar` entra na imagem e é ativado com `-javaagent`. Sem mudar código, ele coleta latência por endpoint,
erros, chamadas ao banco, traces distribuídos e uso da JVM. Também injeta `trace.id` e `span.id` nos logs ("logs in
context").

- ✅ Zero código de domínio; é o caminho mais curto para alguém que está começando no tema.
- ❌ Amarra a instrumentação a um fornecedor (trocar de ferramenta exige trocar o agente).

### Opção 1B: agente OpenTelemetry exportando para o New Relic (OTLP), escolhida em 2026-12-24

OpenTelemetry é um padrão aberto de instrumentação; o New Relic recebe dados nesse formato.

- ✅ Neutro em relação ao fornecedor.
- ❌ Mais configuração, e a experiência de APM no New Relic fica um pouco menos completa.

## Questão 2: CPU e memória no Kubernetes

**Integração Kubernetes do New Relic instalada por Helm** (`nri-bundle`), num namespace próprio (`newrelic`). Ela
coleta CPU e memória de nodes, pods e containers, eventos do cluster e status do HPA, e pode encaminhar logs dos
containers (Fluent Bit). A chave de licença entra como Secret, nunca no repositório.

Risco a validar no passo 6: parte dos componentes precisa de permissões no cluster (DaemonSet com acesso ao node). No
EKS do lab, com a `LabRole`, isso deve funcionar, mas ainda não foi testado.

## Questão 3: logs JSON com correlação

- **Formato:** o Spring Boot (3.4+, portanto o 4.1 do projeto) tem log estruturado nativo:
  `logging.structured.format.console` com `ecs` ou `logstash`. Sem dependência nova.
- **Correlação:** o agente (1A) coloca `trace.id`/`span.id` no contexto de cada linha. Assim, um filtro pelo
  `trace.id` no New Relic mostra todas as linhas de uma requisição, ligadas ao trace no APM.
- **Lambda:** loga JSON no CloudWatch com o `requestId` da Lambda e, quando presente, o ID de requisição do Gateway.
  Enviar esses logs ao New Relic é opcional (camada/extensão do New Relic para Lambda) e fica para o passo 6, se
  houver tempo.
- **Dados pessoais:** nada de CPF completo, e-mail, telefone, token ou senha em log (vale também para a Lambda).

## Questão 4: métricas de negócio para os dashboards

| Painel exigido | Fonte sugerida |
|---|---|
| Volume diário de OS | Evento de negócio "OS aberta" registrado pela app |
| Tempo médio por status (Diagnóstico, Execução, Finalização) | Evento "mudança de status" com a duração no status anterior, calculada pela app |
| Erros e falhas de integração | Erros do APM por transação + eventos de falha da app (ex.: callback externo, e-mail, Lambda) |

### Opção 4A: eventos de negócio como linhas de log estruturado ✅ recomendada

Um listener na **camada de infraestrutura** (não no domínio) escuta eventos de aplicação e escreve
uma linha JSON com campos fixos (ex.: `event=service_order.status_changed`, `status`, `durationSeconds`). Os
dashboards fazem NRQL sobre os logs.

- ✅ Domínio continua sem nenhuma dependência de observabilidade; nenhum SDK do fornecedor no código.
- ✅ Reaproveita o pipeline de logs da Questão 3.
- ❌ Depende do log chegar ao New Relic. Se o envio de logs falhar, o dashboard fica vazio.
- ❌ Hoje quase não há eventos para escutar (só alguns, como `TechnicianMaterialsReservedEvent`). Abertura de OS e
  mudança de status precisam de eventos novos, publicados pelos casos de uso. Isso entra no escopo da spec do
  passo 6.

### Opção 4B: métricas Micrometer (contadores e timers)

Contadores e timers são registrados no Micrometer e exportados (registro OTLP/New Relic).

- ✅ Métrica é mais barata que log para consultar em grande volume.
- ❌ Mais uma dependência e configuração; para o volume do projeto, o ganho não compensa agora.

**Mapeamento dos status:** os nomes "Diagnóstico, Execução, Finalização" do enunciado seguem o mapeamento que o
código já usa para os 6 estados nominais da fase 2, em `ServiceOrderStatusLabel.from(ServiceOrderStatus)`:

| Painel do enunciado | Rótulo | `ServiceOrderStatus` |
|---|---|---|
| Diagnóstico | `DIAGNOSTICO` | `IN_DIAGNOSIS` |
| Execução | `EXECUCAO` | `IN_PROGRESS`, `AWAITING_ITEMS` |
| Finalização | `FINALIZADA` | `COMPLETED` (até virar `DELIVERED`, que é o rótulo `ENTREGUE`) |

Usar o mesmo mapeamento evita que a API e os dashboards contem o mesmo status de dois jeitos. O detalhe do cálculo
(início e fim de cada janela) vai para a functional-spec do passo 6.

## Questão 5: healthcheck, uptime e alertas

- **Uptime:** monitor sintético do New Relic (tipo *ping*), chamando periodicamente a URL pública do API Gateway numa
  rota de health exposta só com o status (sem detalhes do Actuator). Só funciona com o lab ligado; fora da sessão,
  o monitor fica pausado para não gerar alertas falsos.
- **Alertas** (condições NRQL):
  - taxa de erro 5xx nas transações de `/api/service-orders/**` acima de um limite;
  - eventos de falha no processamento de OS (Opção 4A) acima de zero numa janela de 5 min;
  - monitor de uptime falhando;
  - latência p95 acima de um limite.
- **Destino:** e-mail (gratuito). Integração com Slack/Teams fica fora do escopo.

## Ambientes

Há um único ambiente (`hml`, RFC-003, Opção D). A app reporta como `workshop-hml`, com a chave de licença em Secret
do namespace. O nome com sufixo do ambiente permite acrescentar um `workshop-prod` depois sem refazer os dashboards,
que filtram pelo nome da app.

## Riscos e mitigações

| Risco | Mitigação |
|---|---|
| Limites do plano gratuito (ingestão de dados e checagens sintéticas por mês) | Conferir os limites atuais na página de preços antes do passo 6; logs em nível `INFO`; monitor sintético só com o lab ligado |
| Chave de licença vazar em repositório público | Secret do K8s e secret da Organization; nunca em `values.yaml` versionado |
| Dados pessoais em log/trace | Regra da Questão 3; revisar atributos capturados pelo agente (parâmetros de requisição desligados) |
| Ambiente destruído a cada sessão apaga o histórico do cluster | O histórico fica no New Relic (externo); prints dos dashboards para o vídeo |

## Histórico das decisões aprovadas por Santiago Silvestre em 2026-12-11

1. **APM, traces e latência: 1A.** Agente Java do New Relic na imagem (`-javaagent`), sem código de domínio, com
   "logs in context" (`trace.id`/`span.id`). OpenTelemetry (1B) fica como alternativa se for preciso trocar de
   fornecedor.
2. **CPU e memória:** integração Kubernetes do New Relic (`nri-bundle`, Helm) no namespace `newrelic`, com a chave
   de licença em Secret (Questão 2).
3. **Métricas de negócio: 4A.** Eventos de negócio como linhas de log estruturado, escritas por um listener na
   infraestrutura; dashboards em NRQL sobre os logs. Micrometer (4B) não compensa no volume do projeto.
4. **Formato de log: `ecs`** (`logging.structured.format.console=ecs`), nativo do Spring Boot e com nomes de campo
   padronizados; sem dependência nova.
5. **Mapeamento dos status:** o de `ServiceOrderStatusLabel` (tabela da Questão 4), o mesmo que a API já expõe.
6. **Uptime e alertas:** monitor sintético *ping* na rota de health pública e alertas NRQL por e-mail (Questão 5),
   com o monitor pausado fora das sessões do lab.

## Consequências da versão aprovada em 2026-12-11

- O passo 6 abre a spec SDD da observabilidade: agente na imagem, `nri-bundle`, logs `ecs`, eventos novos de
  abertura de OS e mudança de status publicados pelos casos de uso, listener de log, dashboards, monitor e alertas.
- A imagem da app passa a carregar o agente do New Relic; a chave de licença nunca entra em repositório nem em
  `values.yaml` versionado.
- O domínio continua sem dependência de observabilidade; a instrumentação fica na infraestrutura.
- A instrumentação fica amarrada ao New Relic; trocar de ferramenta exige trocar o agente (1B registrada).
- Os limites do plano gratuito e as permissões do `nri-bundle` no EKS do lab são validados no início do passo 6.

## Referências

- [ADR-006](../adr/ADR-006-average-service-execution-time.md): semântica do tempo médio de execução.
- [RFC-002](RFC-002-service-order-intake-diagnosis-status-plan.md): status e `statusSnapshot` da Service Order.
- New Relic Java agent: https://docs.newrelic.com/docs/apm/agents/java-agent/
- New Relic Kubernetes integration: https://docs.newrelic.com/docs/kubernetes-pixie/kubernetes-integration/
- Spring Boot structured logging: https://docs.spring.io/spring-boot/reference/features/logging.html

---

**Last Updated:** 2026-12-24\
**Status:** Accepted, com adoção da opção 1B.

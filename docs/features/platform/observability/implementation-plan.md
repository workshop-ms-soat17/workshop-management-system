# Plano de implementação — Observabilidade da oficina com OpenTelemetry e New Relic

| Campo | Valor |
|---|---|
| Feature | `platform/observability` |
| Status | In Progress |
| Responsável | A definir |
| Atualizado em | 2026-12-26 |
| Especificação técnica | [technical-spec.md](technical-spec.md), aprovada por Matheus Apostulo em 2026-12-15 e por Santiago Silvestre em 2026-12-24 |

## Checkpoints

- [x] CP1 — Ativar o agente Java sob demanda no Compose. Testar exportação local de traces, métricas
  e logs operacionais com receptor OTLP em loopback, incluindo correlação e ausência de duplicação.
  Documentar a configuração local.
- [ ] CP2 — Indicadores de ordens de serviço.
  - [x] Persistir o instante de entrada no rótulo e emitir eventos de abertura e de saída após commit.
    Verificar commit, rollback e atualização sem mudança de etapa no teste JPA.
  - [x] Validar a reentrada, os registros legados e a permanência contínua em Execução entre
    `AWAITING_ITEMS` e `IN_PROGRESS` com testes de publicação JPA.
  - [ ] Validar a concorrência das novas amostras sob carga e os valores do painel na conta.
- [ ] CP3 — Falhas de processamento e integração.
  - [x] Registrar ocorrências em erros HTTP e nos listeners de notificação e reserva após reposição.
  - [x] Exercitar rejeição HTTP 409 e falha de notificação com a aprovação da OS ainda retornando HTTP 200.
  - [ ] Validar correlação e agrupamento de retries na conta e o alerta após processamento assíncrono.
- [ ] CP4 — Instrumentação de homologação.
  - [x] Integrar a `dev` com os contratos do Gateway e da Lambda (merge local em 23/12).
  - [x] Validar os testes após o merge e a captura segura de `X-Request-Id` (`make test`).
  - [x] Preparar a ativação opcional do agente no CD AWS e os valores do Helm com referência ao Secret.
  - [x] Renderizar o Helm na versão 9.0.3.
  - [x] Verificar as permissões reais do EKS, instalar o `nri-bundle` e confirmar a coleta (26/12).
  - [ ] Validar saúde pública no API Gateway, logs de acesso e correlação da Lambda.
    Validar os sinais fim a fim em homologação.
- [ ] CP5 — Dashboard, monitor e alertas.
  - [ ] Confirmar a conta New Relic Free do projeto, os acessos individuais e a licença de ingestão
    usada na aplicação e no Helm. Validar o consumo de dados da conta.
  - [x] Criar a [V1 do dashboard JSON](../../../operations/new-relic/workshop-dashboard.json) e
    [instruções de importação](../../../operations/new-relic/README.md).
  - [x] Acrescentar os cartões de total de requisições, percentual de sucesso HTTP e percentual de erro HTTP.
  - [x] Validar a ingestão local na conta e conferir as consultas HTTP e de OS via NerdGraph.
  - [ ] Repetir a validação das consultas em homologação, incluindo a aba de infraestrutura.
  - [x] Documentar consultas iniciais dos alertas e o roteiro de investigação.
  - [ ] Configurar monitores e alertas na conta, testar detecção e recuperação e registrar a evidência.
- [ ] CP6 — Verificação final e documentação.
  - [x] Executar `make verify` para a implementação local, com Modulith e JaCoCo.
  - [ ] Atualizar OpenAPI, Postman, instruções manuais, diagramas e README. Reexecutar `make test`
    e `make verify` após as alterações restantes e concluir a revisão de segurança.
  - [ ] Registrar as evidências de homologação e marcar a feature como `Implemented` após o aceite.

## Acompanhamento no Jira

O épico e as quatro tarefas estão **Em andamento**.
[SCRUM-56](https://matheusapostulo10.atlassian.net/browse/SCRUM-56)

| Tarefa | Evidência que falta para o aceite |
|---|---|
| [SCRUM-68](https://matheusapostulo10.atlassian.net/browse/SCRUM-68) | Medir p95, CPU, memória e uptime em homologação e registrar a recuperação após uma indisponibilidade controlada. |
| [SCRUM-69](https://matheusapostulo10.atlassian.net/browse/SCRUM-69) | Validar a ingestão na conta do New Relic e demonstrar a correlação dos fluxos protegidos e de emissão de token pelo Gateway. |
| [SCRUM-70](https://matheusapostulo10.atlassian.net/browse/SCRUM-70) | Conferir contagens e durações conhecidas, incluindo reentrada e registros legados, e versionar as consultas e o dashboard. |
| [SCRUM-71](https://matheusapostulo10.atlassian.net/browse/SCRUM-71) | Demonstrar o alerta de falha assíncrona, o agrupamento, a recuperação e o roteiro de investigação. |

## Evidências de verificação

| Checkpoint | Evidência de 2026-12-15 |
|---|---|
| CP1 | Docker Compose validado com `config --quiet`. Build da imagem aprovado com SHA-256 do agente verificado. Receptor OTLP em loopback recebeu logs, traces e métricas da API com H2. O log de uma operação protegida chegou uma vez e usou o mesmo ID do trace e do console ECS. |
| CP2 | Coluna nullable aplicada por Flyway no banco de testes. Teste JPA cobre commit, rollback e preservação do instante em atualização sem mudança de etapa. |
| CP3 | Resumo HTTP e emissão de ocorrências nos caminhos de erro HTTP, notificação de status e orçamento e reserva após reposição. Entrega de alertas pendente de homologação. |
| CP6 | `make verify` aprovado com 937 testes sem falhas ou pulos, incluindo `ModuleStructureTest` e a verificação JaCoCo. |

A publicação de abertura ficou no adaptador de persistência, pois o intake chama
`CreateServiceOrderUseCase` e ambos passam pelo mesmo ponto de persistência. O adaptador distingue
criação de atualização sob bloqueio e o listener só emite após commit.

A validação externa requer a conta do New Relic com a chave injetada fora do Git, os checkouts do
Gateway e da Lambda e um contexto do EKS do laboratório. Os contextos Kubernetes disponíveis são
locais. A V1 do dashboard está disponível para importação, com validação das consultas na conta ainda pendente.

### Evidências de 2026-12-17

- API instrumentada saudável pelo Docker Compose (`localhost:8081`). Uma OS sintética percorreu
  Recebida, Diagnóstico, Aguardando Aprovação, Execução, Finalizada e Entregue. A segunda foi aberta
  pelo intake, com serviço e peça.
- O console ECS registrou uma abertura por OS e três amostras de duração na primeira OS
  (Diagnóstico 3,834 s, Execução 2,404 s e Finalizada 2,136 s). O intake gerou uma segunda amostra de
  Diagnóstico de 0,060 s. A entrega prematura retornou 409 sem evento de falha de processamento.
- Uma indisponibilidade controlada do Mailpit na aprovação da segunda OS resultou em HTTP 200 e
  evento `service_order.processing_failed` para `status_notification`, integração `email`, com
  identificador de correlação presente. O Mailpit foi restaurado.
- O teste local inspecionou os logs HTTP e confirmou a ausência dos valores sintéticos de CPF,
  e-mail e JWT. A validação da ingestão e do conjunto completo de spans na conta permanece pendente.
- `ServiceOrderStatusChangePublicationTest` passou, incluindo os novos casos de registro legado,
  reentrada em Diagnóstico e continuidade da etapa Execução durante a confirmação de reserva.
- O script de geração de Secret do CD AWS e o Kustomize foram exercitados offline com e sem
  licença fictícia. Um endpoint externo não permitido foi rejeitado. O Helm ainda precisa de
  validação dos manifests e das permissões do EKS.
- Nova execução de `make verify` realizou 939 testes, com 938 aprovados e um erro por
  timeout de leitura em `ExternalSupplierHttpAdapterTest`. O Modulith e os novos testes
  passaram. A reexecução isolada de `ExternalSupplierHttpAdapterTest` passou nas três
  verificações. O quality gate completo ainda precisa de nova execução bem-sucedida.

### Evidência para a V1 com cartões do dashboard

Uma nova execução local passou com 27 requisições HTTP registradas no console, sendo 26 respostas
de sucesso e uma rejeição de negócio 409 (96,30% e 3,70%). Foram abertas duas OS sintéticas.
Os eventos registraram duas passagens de Diagnóstico (3,161 s e 0,063 s), uma de Execução
(2,679 s) e uma de Finalização (2,140 s). A indisponibilidade controlada do Mailpit produziu uma
falha operacional de e-mail após resposta HTTP 200. O serviço foi restaurado.
A inspeção local não encontrou erros de exportação OTLP. A confirmação dos valores correspondentes
na conta do New Relic continua pendente.

### Preparação em 23/12

- Merge da `dev` em `feature/observability` sem conflitos textuais (commit `6bc7995`); inclui o
  Gateway HTTP API, a autenticação por CPF e a proteção por posse.
- Java 21, Helm 3.19.0, kubectl 1.35.0 e AWS CLI v2 disponíveis no ambiente de trabalho.
- Renderização offline de `nri-bundle` 9.0.3 com os valores versionados concluída: 4 ClusterRoles,
  4 ClusterRoleBindings, 2 DaemonSets, 3 Deployments, 9 ConfigMaps, 1 Service e 4 ServiceAccounts.
  Os agentes referenciam o Secret `newrelic-license`. A permissão do EKS e a coleta real estão
  pendentes.
- Pendências externas: sessão AWS Academy e credencial de ingestão New Relic. O Docker Engine
  depende de instalação administrativa no WSL deste ambiente.
- `make test`: 1029 testes, sem falhas, erros ou pulos, incluindo 8 casos do
  `HttpObservabilityConfigurationTest`. A captura de `gatewayRequestId` é opt-in para o
  Gateway em homologação; IDs ausentes e inválidos são descartados. O formato aceito tem
  8 a 64 caracteres e usa um conjunto restrito de caracteres ASCII. A captura não é ativada
  no Compose local. A segurança da substituição do cabeçalho depende da validação no Gateway.
- `make verify`: 1029 testes sem falhas, erros ou pulos. `ModuleStructureTest` passou
  (2 testes). JaCoCo: 95,05% de linhas e 94,31% de instruções; quality gate aprovado.
- Conta compartilhada New Relic 8864629 confirmada por Matheus em 23/12. A ingestão real, os
  acessos dos integrantes e a configuração de alertas ainda estão pendentes de validação.
- Revisão dos checkouts da infraestrutura: `workshop-infra-k8s` já publica `/health`, o log de
  acesso JSON e sobrescreve `X-Request-Id`. O código anterior da Lambda registrava somente
  o ID da invocação. A branch `feat/platform-observability` do repositório
  `workshop-auth-lambda` inclui `gatewayRequestId` do contexto HTTP API, `traceId` quando
  disponível, códigos controlados de falhas e tracing ativo no Terraform. Remove o sufixo do CPF
  e o registro de mensagens detalhadas de exceção.
- Lambda: Ruff sem achados; 50 testes aprovados, 99% de cobertura (100% do handler).
  Terraform 1.16.6, a versão do CI do time: `fmt -check` e `validate` aprovados após
  `init -backend=false`. A autorização da LabRole para publicar traces no X-Ray ainda deve
  ser comprovada no laboratório.
- Smoke test local após o merge, com H2 isolado, agente 2.28.1 (SHA-256 conferido) e receptor
  OTLP em loopback: readiness saudável, login e consulta de OS com HTTP 200. O receptor
  recebeu 6 lotes de métricas, 2 de logs e 1 de traces. O ID sintético do Gateway chegou ao
  log OTLP e ao console ECS; a senha e o JWT sintéticos ficaram ausentes dos payloads.
  A ingestão no New Relic ainda precisa ser validada.
- `actionlint` aprovado para o CD AWS. O script do workflow e o overlay Kustomize
  produziram o sinalizador de correlação com licença fictícia e o omitiram sem licença.

### Ensaio na conta New Relic em 24/12

- Às 00h22 (São Paulo), o endpoint OTLP aceitou os três sinais. O dashboard da conta apresentou
  os logs HTTP, duas aberturas de OS e as quatro passagens esperadas: duas em Diagnóstico,
  uma em Execução e uma em Finalização. As médias exibidas corresponderam ao ensaio.
- Os cartões HTTP ficaram vazios após o ensaio curto, que enviou um único lote de métricas.
  Uma reprodução em loopback confirmou que a configuração anterior enviava um único
  histograma cumulativo por série. A configuração do Compose e do CD AWS foi ajustada
  para temporalidade delta. No ensaio de 00h28–00h29, o New Relic respondeu HTTP 200
  a sete lotes de métricas.
  O histograma `http.server.request.duration` continha unidade `s`, rota normalizada,
  método, código HTTP e 16 amostras sob `/api/` (13 respostas 200 e três 404).
- A consulta NRQL na conta 8864629 via NerdGraph confirmou os 16 pedidos, com 81,25%
  de sucesso, 18,75% de erro e p95 agregado de 0,280 s. A primeira janela não retornou
  amostras HTTP em `Metric`. Para o primeiro ensaio, a consulta aos logs confirmou
  duas aberturas, médias de 1,3335 s em Diagnóstico, 1,493 s em Execução e 1,145 s
  em Finalização e uma ocorrência de falha de e-mail.
- Após o ajuste, `make verify` passou com 1029 testes e a checagem JaCoCo. O workflow
  passou em `actionlint`, e o Kustomize incluiu a configuração delta com licença fictícia.
- O ensaio Java/H2 não inclui o EKS nem um monitor sintético. O NerdGraph não encontrou
  `K8sContainerSample` nem resultados de `workshop-hml-health` nos últimos sete dias.
  A verificação da aba de infraestrutura continua pendente em homologação.

### Ensaio Kubernetes local em 24/12

- O cluster kind 1.35 subiu com MySQL e metrics-server. A aplicação respondeu `UP` e
  o roteiro criou duas OSs sintéticas e executou 90 consultas de status com HTTP 200.
- O Helm instalou o `nri-bundle` 9.0.3 com o nome `workshop-local`. O NerdGraph confirmou
  amostras de nó e de CPU, memória e readiness para a aplicação, o MySQL, o Mailpit e
  o simulador de fornecedor. Na amostra que inclui a inicialização, a aplicação registrou
  aproximadamente 0,395 core e 373,5 MiB em média. O último valor de readiness era 1.
- O coletor enviou readiness numérico (0/1). A consulta anterior, que aceitava apenas
  `true`, dava zero mesmo após um pod ficar pronto. O painel passou a aceitar 1 e `true`
  e a excluir amostras sem o atributo. As consultas de CPU e memória passaram a incluir
  o StatefulSet MySQL. As três consultas foram conferidas no NerdGraph com o filtro local.
- O dashboard compartilhado passou a usar o seletor de ambiente também na aba Infraestrutura.
  O NerdGraph retornou CPU, memória e readiness com `workshop-local`, e o seletor Homologação
  manteve o filtro `workshop-hml`. A página existente foi atualizada com os IDs dos cards
  preservados. O ensaio do EKS e o uptime externo aguardam a sessão AWS Academy.

### Ensaio em homologação em 26/12

Conta New Relic Free nova, do Santiago, na região US. O JSON versionado continua com o ID da conta compartilhada; na
importação, as 20 ocorrências de `accountId` foram trocadas.

| Verificação | Resultado |
|---|---|
| Agente no EKS (deploy [51991678313](https://github.com/workshop-ms-soat17/workshop-management-system/actions/runs/51991678313)) | 2 pods sem reinício; subida em 43,2 s; 442 e 451 Mi, com limite de 1 Gi; 0 erros de envio no pod consultado |
| Ingestão da aplicação | Logs de `workshop-hml` consultados por NRQL na conta |
| `nri-bundle` 9.0.3 | Nenhum `Forbidden`; `get nodes/metrics` permitido; kubelet 2 de 2; demais pods `Running` |
| Dashboard em Homologação | Preenchido depois de uma execução da collection, conforme conferência visual do Santiago |
| CPF no trace | `url.query` mostrou só `document=REDACTED` |
| Falha de processamento de OS | Mailpit em zero réplicas: aprovações às 16:37 e 16:48 registraram `service_order.processing_failed`, integração `email`. A issue abriu com 2 eventos, e o e-mail chegou |
| Monitor `workshop-hml-health` | Criado com intervalo de 1 min e desativado antes do destroy |

A chave do `nri-bundle` foi gravada vazia na primeira tentativa, e os coletores falharam com `no license key`. Regravada,
todos ficaram prontos. A mitigação da instrumentação JDBC e a máscara do documento valem também no CD AWS.

**Ainda sem prova em homologação:**

- comparação dos valores do painel com uma amostra conhecida, e concorrência das amostras sob carga;
- busca de um log no New Relic pelo `apigw-requestid`, e correlação do Gateway com o log da Lambda;
- alertas de uptime, HTTP 5xx e latência, que não foram criados, e a recuperação após indisponibilidade;
- falha do fornecedor externo (`purchase_order.integration_failed`) no painel;
- consumo de dados da conta e acesso dos demais integrantes.

A `LabRole` não tem permissão no X-Ray. O tracing da Lambda está em `PassThrough`, conforme o adendo da
[technical-spec](technical-spec.md).

## Revisão de segurança

Na implementação local, o appender exporta somente loggers de telemetria operacional
e o filtro HTTP usa o padrão da rota do Spring MVC, status e método. A chave fica fora
dos arquivos versionados. O build confere o checksum do agente. Durante o primeiro
teste em loopback, um payload incluiu a senha de bootstrap presente em comentários
SQL de uma migration. A configuração local desativa a instrumentação JDBC e a
repetição do teste confirmou a ausência da senha e do JWT sintéticos, com a
correlação HTTP preservada. Aplicar a mesma mitigação em homologação. A revisão
dos demais atributos de spans, a análise de dependências e a revisão de segurança
do Gateway, Lambda e Helm continuam pendentes.

Registrar por checkpoint a revisão de entrada e autorização, a exposição de dados e erros, os
segredos e logs, a segurança da migration, as dependências e os cenários de abuso. Usar fixtures
com marcadores sintéticos para verificar os sinais emitidos. Registrar itens não aplicáveis com
justificativa e manter a feature aberta diante de achados críticos ou altos.

Revisão de 23/12 (local):

| Item | Resultado |
|---|---|
| Entrada e autorização | A captura do ID é opt-in, com formato restrito; nenhum papel, token ou contrato HTTP mudou. |
| Dados e erros | Rota normalizada; a Lambda registra IDs operacionais e códigos de falha, sem sufixo do CPF ou texto de exceção. |
| Segredos e logs | Licença fora do Git; captura de cabeçalhos global desabilitada; verificar os sinais reais e substituição pelo Gateway. |
| SQL e migração | Sem alteração de persistência adicional nesta revisão. A suíte completa passou. |
| Dependências | Sem novas dependências da aplicação ou da Lambda. Revisão de vulnerabilidades da solução completa em homologação pendente. |
| Abuso | IDs ausentes ou malformados descartados e cabeçalho desabilitado no Compose. Ensaio com ID forjado via Gateway pendente. |
| IAM e RBAC | Helm renderizado; confirmar permissões da LabRole e dos recursos Kubernetes, sem criação de role IAM nova. |

### Correções da revisão de 24/12

Revisão do PR #10 com MySQL 8.4 local (`REPEATABLE-READ`) e receptor OTLP em loopback.

| Achado | Gravidade | Correção | Evidência |
|---|---|---|---|
| `save` usava `SELECT ... FOR UPDATE` também para uma OS nova. No InnoDB isso trava o intervalo do índice, e aberturas simultâneas entram em deadlock | Alta | Leitura sem bloqueio em `save`. Os casos de uso que alteram uma OS existente já a bloqueiam antes | Tabela de OS vazia, 10 aberturas simultâneas em 25 rodadas: 218 de 250 falhas antes, 0 depois. Teste `ServiceOrderRepositoryImplLockingTest` |
| O agente gravava em `url.query` o CPF/CNPJ de `GET /api/customers/identify?document=` | Alta | `OTEL_INSTRUMENTATION_SANITIZATION_URL_EXPERIMENTAL_SENSITIVE_QUERY_PARAMETERS=document` no Compose e no CD AWS | CPF sintético presente no payload antes; `document=REDACTED` depois |

Complemento de 24/12: o adaptador do fornecedor emite `purchase_order.integration_failed` nas respostas `502` e `503`, e os
painéis de integração e de investigação consultam os dois eventos. `ExternalSupplierHttpAdapterTest` cobre indisponibilidade,
resposta inválida, conexão recusada, retry com a mesma ocorrência, lista fechada de campos e ausência de evento em aceite e
recusa. A consulta na conta New Relic fica para o ensaio em homologação.

Pendentes da mesma revisão: medir a subida e a memória do pod com o agente no EKS e rever o agrupamento do
alerta por `occurrenceId` em falhas HTTP.

## Rollback ou recuperação

Desativar o agente e a exportação da aplicação e pausar o monitor. Manter a coluna nullable do
Flyway em caso de rollback da imagem. Restaurar a revisão anterior dos recursos de Gateway,
Lambda e Helm se a falha estiver na configuração de homologação.

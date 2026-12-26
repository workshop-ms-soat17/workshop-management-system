# Especificação técnica — Observabilidade da oficina com OpenTelemetry e New Relic

| Campo | Valor |
|---|---|
| Feature | `platform/observability` |
| Status | Approved |
| Responsável | A definir |
| Atualizado em | 2026-12-24 |
| Aprovado por | Matheus Apostulo, Santiago Silvestre |
| Aprovado em | 2026-12-15 (Matheus), 2026-12-24 (Santiago, incluindo as atualizações de 23 e 24/12) |
| Especificação funcional | [functional-spec.md](functional-spec.md), aprovada por Matheus Apostulo em 2026-12-15 e por Santiago Silvestre em 2026-12-24 |

> **Adendo de 2026-12-26, aguardando aceite do Santiago.** A `LabRole` do AWS Academy não permite
> `xray:PutTraceSegments` e não pode ser editada. O tracing da Lambda fica em `PassThrough`, sem trace próprio no X-Ray.
> A correlação do login por CPF usa o `apigw-requestid`, nos logs do Gateway e da Lambda. Onde esta especificação pede
> tracing da função, vale este adendo enquanto o ambiente for o AWS Academy.

## Contexto e desenho

A opção 1B da [RFC-005](../../../rfc/RFC-005-observabilidade-com-new-relic.md) usa o agente Java do
OpenTelemetry com OTLP direto. A infraestrutura local da aplicação oferece um primeiro caminho de
validação pelo Compose. A homologação acrescenta os sinais do EKS, Gateway, Lambda e Synthetics.

| Sinal | Origem e transporte | Destino |
|---|---|---|
| Latência, erros HTTP e traces | Agente Java, HTTP/protobuf via TLS | New Relic OTLP |
| Logs operacionais e eventos de OS | Logback com exportação OTLP pelo agente, além do console ECS | New Relic Logs e console local |
| CPU, memória e saúde do workload | `nri-bundle` no namespace `newrelic` | New Relic Kubernetes |
| Uptime externo | Monitor ping sobre o Gateway | New Relic Synthetics |
| Autenticação por CPF | Logs de acesso do Gateway, logs JSON da Lambda e trace da função | CloudWatch e X-Ray |

O módulo `servicelifecycle` emite os eventos de OS. A infraestrutura do próprio módulo traduz os eventos em
telemetria com campos permitidos. Gateway e Lambda são tratados nos respectivos repositórios de infraestrutura
e função. A revisão desta especificação inclui confirmar o acesso a esses repositórios e ao ambiente de teste.

## Interfaces e fluxo de dados

### Aplicação e execução local

- Fixar a versão do agente e verificar a integridade do JAR no build. Ativar a instrumentação apenas nos
  ambientes configurados. Usar um override opt-in do Compose para anexar o agente à JVM da API e
  fornecer as variáveis. No EKS, usar Secret referenciado explicitamente pelo Deployment.
- Usar `OTEL_SERVICE_NAME=workshop-local` ou `workshop-hml`,
  `OTEL_RESOURCE_ATTRIBUTES=deployment.environment.name=local` ou `hml`, os três exportadores em
  `otlp`, protocolo `http/protobuf` e `OTEL_EXPORTER_OTLP_ENDPOINT` da região da conta. A chave de
  ingestão entra em `OTEL_EXPORTER_OTLP_HEADERS` como `api-key`, fornecida fora do Git. A JVM é
  quem inicia a conexão HTTPS de saída. O New Relic armazena os sinais na conta da chave.
- Exportar histogramas e contadores HTTP com
  `OTEL_EXPORTER_OTLP_METRICS_TEMPORALITY_PREFERENCE=delta` no Compose e no CD AWS.
  Cada lote traz as observações do seu intervalo, conforme a recomendação do destino.
  [Configuração OTLP no New Relic](https://docs.newrelic.com/docs/opentelemetry/best-practices/opentelemetry-otlp/).
- Console usa `logging.structured.format.console=ecs` e IDs do contexto ativo no MDC.
  A exportação OTLP usa os IDs nativos do registro e captura explicitamente os pares chave–valor
  dos eventos. Restringir o appender OTLP aos loggers operacionais revisados e desativar a captura
  global automática do Logback em favor do appender explícito ligado ao OpenTelemetry da JVM.
  Desabilitar encaminhamento de stdout no `nri-bundle` para evitar duplicação.
  [Configuração do agente](https://opentelemetry.io/docs/zero-code/java/agent/) ·
  [Ingestão OTLP](https://docs.newrelic.com/docs/opentelemetry/best-practices/opentelemetry-otlp/) ·
  [Mapeamento de logs](https://docs.newrelic.com/docs/opentelemetry/best-practices/opentelemetry-best-practices-logs/).
- Emitir um resumo seguro da operação protegida com método, rota normalizada e resultado, ainda
  dentro do span da requisição. Usar `http.server.request.duration` e dimensões HTTP padronizadas
  para latência e taxa de erros. Validar nomes, unidades e dimensões após a ingestão antes de
  versionar as consultas.

### Gateway, Lambda e saúde

- Mapear `GET /health` no Gateway para `GET /actuator/health/readiness`. Usar a resposta agregada
  do Actuator e preservar o código HTTP, com `200` para disponível e `503` para indisponível.
  Manter liveness e readiness internos. Atualizar OpenAPI, Postman e instruções manuais para a
  rota do Gateway e documentar o contrato no repositório que a provisiona.
- No fluxo protegido, registrar o ID de requisição gerado pelo Gateway nos access logs e propagá-lo
  por mapeamento que sobrescreve o cabeçalho fornecido pelo cliente. Associar esse ID ao trace do
  Java. Quando houver `traceparent`, validar a propagação W3C no teste de ponta a ponta.
  A [feature de Gateway](../api-gateway-application-routing/technical-spec.md) implementa o
  cabeçalho `X-Request-Id` e expõe `apigw-requestid` na resposta. Registrar o valor validado como
  `gatewayRequestId` no resumo HTTP e na falha HTTP, junto aos IDs nativos do trace. Habilitar
  `APP_OBSERVABILITY_GATEWAY_CORRELATION_ENABLED` somente no EKS atrás do Gateway. O cabeçalho
  serve exclusivamente à investigação operacional.
- No fluxo `POST /auth/customer`, registrar o ID do Gateway vindo do contexto da integração,
  o ID da invocação e o ID do trace da Lambda. Habilitar tracing da função e vincular seus registros
  ao acesso do HTTP API pelo ID do Gateway. O trace inicia na função e o vínculo com o Gateway é
  por correlação de registros. Confirmar as permissões do laboratório durante a preparação de
  homologação. [ADR-009](../../../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md) ·
  [Tracing na Lambda](https://docs.aws.amazon.com/lambda/latest/dg/services-xray.html).

### Ordens de serviço

- Publicar o evento de abertura a partir de `OpenServiceOrderIntakeUseCase` e
  `CreateServiceOrderUseCase` quando criarem uma OS. Reutilizar a publicação de
  `ServiceOrderStatusChanged` em `ServiceOrderRepositoryImpl` para derivar a amostra de duração.
  Emitir em listener síncrono `AFTER_COMMIT`, preservando o contexto da requisição quando presente.
- Usar `ServiceOrderStatusLabel.from` antes de calcular entrada e saída. Uma mudança de rótulo
  fecha a passagem anterior e abre a seguinte no mesmo instante. Se o início estiver ausente,
  a saída fica sem amostra. Finalização só é contabilizada na entrega.
- Contrato de logs de negócio:

| Evento | Campos específicos |
|---|---|
| `service_order.opened` | `eventId` estável por OS, `occurredAt` da abertura |
| `service_order.status_changed` | `eventId` estável por passagem, `occurredAt` da saída, `status` encerrado, `durationSeconds` numérico |
| `service_order.processing_failed` | `occurrenceId`, `operation`, `integration` quando aplicável, `errorCode`, `correlationId` e `occurredAt` |
| `purchase_order.integration_failed` | Os mesmos campos, com `integration` = `supplier` e `occurrenceId` = ID opaco da ordem de compra |

- Capturar falhas inesperadas nas fronteiras das operações de OS, incluindo callbacks e listeners
  assíncronos de notificação e reserva. Em listeners, registrar no ponto que já trata ou propaga a
  falha. Manter a estratégia de retry existente. Usar um identificador estável por operação lógica
  durante os retries e transportá-lo nos pontos assíncronos necessários. Para investigação, usar
  `correlationId` mesmo em operações sem span ativo. Usar códigos de erro de um conjunto controlado.

## Persistência e dados de bootstrap

- Adicionar uma coluna nullable com o instante UTC de entrada no rótulo atual da OS em migration
  Flyway. Persistir o instante na mesma transação do `statusSnapshot`. Usar o bloqueio por OS
  já adotado por `findByIdForUpdate` nas mutações de status. Verificar todos os escritores de
  status antes de fechar a alteração.
- Linhas já existentes começam com o instante desconhecido e passam a ter referência na próxima
  mudança de rótulo. A classificação da mudança é **sem seed necessário**. Casos de validação
  usam fixtures sintéticas.
- Identificar aberturas pelo ID opaco da OS e passagens pelo ID opaco da OS, rótulo e instante de
  entrada, com representação sem colisão entre passagens distintas. Contar aberturas únicas e
  calcular médias sobre uma amostra por ID de passagem. Validar as consultas NRQL com ingestão
  repetida e fuso `America/Sao_Paulo`. A telemetria é operacional e pode perder registros durante
  uma falha de exportação ou parada do processo após commit.

## Segurança e operação

- Usar acesso autenticado à conta do New Relic para consultar logs, traces e dashboard. Manter os
  painéis da equipe com acesso de leitura na conta e sem criação de links públicos. Versionar a
  definição JSON com parâmetros de conta, sem credenciais, e documentar a importação e a seleção
  de `local` ou `hml`. [Importação de dashboards](https://docs.newrelic.com/docs/query-your-data/explore-query-data/dashboards/dashboards-charts-import-export-data/).
- Centralizar a ingestão na conta Free do projeto (`8864629`, confirmada em 23/12).
  Um operador Full Platform administra a conta
  e os integrantes usam acessos Basic individuais. Confirmar o Account ID antes de importar a V1
  do dashboard. Configurar a licença de ingestão como `NEW_RELIC_LICENSE_KEY` na Organization,
  com acesso restrito ao repositório consumidor, e o endpoint regional no environment `hml`.
  O Secret do Helm usa uma licença da mesma conta. Monitorar o limite mensal de 100 GB, usar
  `lowDataMode` e manter desabilitada a coleta duplicada de logs dos containers.
- Reutilizar a sequência das pipelines de infraestrutura do time: `infra-k8s`, `infra-db`, CD AWS
  da aplicação e `auth-lambda`. Instalar a integração Kubernetes após o EKS estar disponível.
  Pausar o monitor e executar o roteiro de destroy ao fim da sessão do lab. A instalação do Helm
  permanece condicionada à verificação de permissões Kubernetes e coleta no ambiente real.
- Revisar logs, spans e métricas para excluir CPF, e-mail, telefone, cabeçalhos de autenticação,
  chaves, corpos, valores de query string, mensagens de exceção com dados e caminhos brutos
  sensíveis. Usar rota normalizada e atributos permitidos. No Gateway e na Lambda, definir
  explicitamente os campos dos logs. Restringir acesso a segredos e validar por inspeção de sinais
  coletados com marcadores sintéticos.
- Instalar `nri-bundle` com versão fixada e Secret existente no namespace `newrelic`. Validar antes
  do rollout a criação de DaemonSet e RBAC, a coleta efetiva de CPU e memória e o acesso de saída
  do EKS ao endpoint OTLP. Em indisponibilidade da telemetria, preservar as operações de negócio.
  O rollback desativa o agente e a exportação, mantendo o schema retrocompatível.
- Criar a política de alertas para `hml` e usar o e-mail operacional configurado na conta.
  Agrupar por condição e ocorrência de falha quando houver identificador. Os limites iniciais
  propostos são 5% de 5xx nas rotas de OS em cinco minutos e p95 acima de 1 s por cinco minutos.
  Para falhas de processamento, usar agregação `event timer`, janela de cinco minutos, disparo
  na primeira janela com evento e encerramento após cinco minutos sem sinal da ocorrência.
  Para sintético, disparar após duas falhas consecutivas e verificar resolução após uma checagem
  saudável. Desabilitar monitor e suas notificações fora da janela de laboratório.
- O alerta de falha deve apontar para o painel e o runbook, com a dimensão
  `occurrenceId` que recupera a correlação no log. Confirmar em homologação que e-mail, origem,
  deduplicação e recuperação funcionam com baixo volume. [Condições NRQL](https://docs.newrelic.com/docs/alerts/create-alert/create-alert-condition/create-nrql-alert-conditions/).

## Estratégia de testes

- Testar persistência e migração MySQL, incluindo linhas anteriores, duração da primeira passagem
  completa, rollback, concorrência, alternância entre estados de Execução e reentrada.
- Testar abertura pelos pontos existentes, integração pós-commit, repetição, captura de erro
  assíncrono e ausência de eventos para rejeições esperadas. Verificar o contrato agregado de
  health com MockMvc e validar o mapeamento e os códigos pelo Gateway.
- No Compose, validar readiness, fazer uma operação protegida com dados sintéticos e localizar
  um registro estruturado em `Logs` para `service.name = 'workshop-local'`. Abrir o trace pelo
  `trace.id` e verificar o painel de latência para a rota normalizada. Inspecionar os registros
  do console e a ingestão para confirmar correlação, campos permitidos e uma cópia por evento.
- Em homologação, repetir o fluxo protegido pelo Gateway, verificar a correlação da função na
  emissão de token, validar CPU e memória sob carga e registrar uma indisponibilidade controlada,
  um alerta assíncrono e a recuperação. Conferir os indicadores de OS com amostra conhecida,
  incluindo a virada do dia. Guardar evidências e consultas no plano e atualizar os diagramas,
  README, documentação da API e runbook.
- Executar `make test`, `make verify` e `ModuleStructureTest`. Registrar a revisão de segurança e
  a evidência dos testes no plano de implementação após a aprovação técnica.

**Atualização de 23/12:** detalhamento dos contratos implementados pela feature de API Gateway
e das premissas de operação da conta compartilhada. Os requisitos e o desenho aprovados em 15/12
permanecem vigentes.

**Atualização de 24/12 (aprovada por Santiago Silvestre em 2026-12-24):** inclusão do evento
`purchase_order.integration_failed`, emitido pelo adaptador HTTP do fornecedor em `stockprocurement`. Atende à regra
funcional já aprovada de distinguir erros por integração.

- Cobre fornecedor indisponível (`EXTERNAL_SUPPLIER_UNAVAILABLE`, `503`) e resposta inválida
  (`EXTERNAL_SUPPLIER_INVALID_RESPONSE`, `502`). A recusa do pedido (`422`) é resposta de negócio e não gera evento.
- O evento é separado de `service_order.processing_failed` porque a compra não processa uma OS e não deve disparar o alerta
  de falha de OS. Os painéis de integração e de investigação somam os dois eventos.
- Os retries usam a mesma ordem de compra e contam como uma ocorrência. SKU, `Idempotency-Key` do cliente, API key e
  conteúdo da resposta ficam fora do evento.

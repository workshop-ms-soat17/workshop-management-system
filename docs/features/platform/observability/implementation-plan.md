# Plano de implementação — Observabilidade da oficina com OpenTelemetry e New Relic

| Campo | Valor |
|---|---|
| Feature | `platform/observability` |
| Status | In Progress |
| Responsável | A definir |
| Atualizado em | 2026-12-17 |
| Especificação técnica | [technical-spec.md](technical-spec.md), aprovada por Matheus Apostulo em 2026-12-15 |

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
  - [x] Preparar a ativação opcional do agente no CD AWS e os valores do Helm com referência ao Secret.
  - [ ] Renderizar o Helm e verificar as permissões reais do EKS. Instalar o `nri-bundle` e confirmar a coleta.
  - [ ] Configurar saúde pública no API Gateway, logs de acesso e correlação da Lambda.
    Validar os sinais fim a fim em homologação.
- [ ] CP5 — Dashboard, monitor e alertas.
  - [x] Criar a [V1 do dashboard JSON](../../../operations/new-relic/workshop-dashboard.json) e
    [instruções de importação](../../../operations/new-relic/README.md).
  - [x] Acrescentar os cartões de total de requisições, percentual de sucesso HTTP e percentual de erro HTTP.
  - [ ] Validar a ingestão real na conta e confirmar os resultados das consultas NRQL com os fluxos de teste.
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

## Rollback ou recuperação

Desativar o agente e a exportação da aplicação e pausar o monitor. Manter a coluna nullable do
Flyway em caso de rollback da imagem. Restaurar a revisão anterior dos recursos de Gateway,
Lambda e Helm se a falha estiver na configuração de homologação.

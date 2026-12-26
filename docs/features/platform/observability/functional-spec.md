# Especificação funcional — Observabilidade da oficina com New Relic

| Campo | Valor |
|---|---|
| Feature | `platform/observability` |
| Status | Approved |
| Responsável | A definir |
| Atualizado em | 2026-12-23 |
| Aprovado por | Matheus Apostulo, Santiago Silvestre |
| Aprovado em | 2026-12-15 (Matheus), 2026-12-24 (Santiago, incluindo as atualizações de 23/12) |
| Referências | [RFC-005](../../../rfc/RFC-005-observabilidade-com-new-relic.md), [SCRUM-56](https://matheusapostulo10.atlassian.net/browse/SCRUM-56), PDF 13SOAT - Fase 3 - Tech Challenge, páginas 3–5 |

## Problema e resultado esperado

A equipe precisa acompanhar a saúde da oficina em homologação e investigar atrasos e falhas de ordens de
serviço (OS) a partir de uma requisição de teste. O New Relic deve reunir sinais da aplicação e do Kubernetes,
indicadores do fluxo de OS e alertas operacionais para a demonstração da Fase 3.

## Atores e cenários

- A pessoa operadora verifica a disponibilidade percebida pelo API Gateway, identifica rotas lentas e acompanha
  o consumo de CPU e memória por workload.
- A pessoa investigadora localiza os logs e o trace de dois fluxos de teste independentes, a emissão de token e
  uma operação protegida de OS. Em cada fluxo, usa um identificador para acompanhar a requisição pelos
  componentes envolvidos. Os logs da Lambda podem ser consultados no CloudWatch.
- A equipe da oficina consulta o volume diário, o tempo médio em cada etapa e as falhas por integração.
- A pessoa de plantão recebe um alerta por e-mail, usa a correlação indicada no incidente para investigar a
  falha e verifica a recuperação seguindo o guia operacional.

## Regras de negócio

### Saúde, correlação e privacidade

- As consultas e alertas identificam o ambiente `hml`. A latência p95 é agrupada por rota normalizada, com
  parâmetros de caminho representados pelo padrão da rota.
- As sondas internas continuam indicando liveness e readiness. A checagem externa passa pelo API Gateway e
  expõe apenas o estado de saúde. O monitor fica pausado fora das sessões programadas do laboratório.
- Os logs são JSON e permitem consultar serviço, ambiente, resultado e identificadores de correlação.
  Na aplicação, o identificador do trace vincula o log à transação. No fluxo da Lambda, os identificadores de
  requisição do Gateway e da função permitem vincular os registros do fluxo de emissão.
- Logs, traces, painéis e alertas só expõem dados operacionais necessários. CPF, e-mail de cliente, telefone,
  credenciais, JWT, chaves de licença e conteúdo sensível de requisições ficam excluídos da telemetria.

### Indicadores de ordens de serviço

- Cada abertura confirmada conta uma vez no dia em que ocorreu, no fuso `America/Sao_Paulo`. Rejeições,
  transações revertidas e reprocessamentos da mesma abertura não acrescentam volume.
- Cada passagem concluída por uma etapa gera uma amostra de duração em segundos. A duração vai da entrada
  até a saída e entra na média da janela em que a saída ocorreu. A janela pode ser selecionada no painel.
- Diagnóstico (`DIAGNOSTICO`) mede a permanência em `IN_DIAGNOSIS`. Execução (`EXECUCAO`) mede a
  permanência contínua no conjunto `IN_PROGRESS` e `AWAITING_ITEMS`, incluindo a espera por peças.
  Finalização (`FINALIZADA`) mede de `COMPLETED` até `DELIVERED`.
- Alternâncias dentro do mesmo rótulo e repetições da mesma transição não encerram nem reiniciam a etapa.
  Uma nova entrada efetiva depois de sair da etapa conta como outra passagem. Etapas abertas ou com início
  desconhecido ficam fora da média até que exista uma passagem completa e mensurável.
- O painel de integrações distingue erros por integração e permite investigar a ocorrência correspondente.
  A telemetria cobre eventos observados desde a ativação da coleta.

### Falhas e alertas

- Falhas operacionais de processamento de OS geram alerta mesmo em baixo volume e quando detectadas após a
  resposta HTTP. Uma ocorrência em cinco minutos é suficiente. Rejeições de negócio esperadas ficam fora
  desse alerta. Repetições da mesma ocorrência são agrupadas enquanto o incidente estiver aberto.
- A política também cobre taxa de 5xx nas rotas de OS, latência p95 e falhas do monitor externo. Os limiares
  de taxa e latência, as janelas de recuperação e os destinatários ficam para a especificação técnica.
- A pessoa operadora consegue chegar pelo alerta ou incidente à consulta com a correlação da falha, ao
  painel de homologação e ao guia para investigar a causa e confirmar o encerramento.

## Fora de escopo

- Reconstrução retroativa de eventos anteriores à instrumentação.
- Alteração da semântica do indicador de tempo por serviço da [ADR-006](../../../adr/ADR-006-average-service-execution-time.md).
- Encaminhamento de logs da Lambda ao New Relic como requisito da entrega.
- Monitoramento de produção e notificações operacionais por Slack ou Teams.

## Critérios de aceite

- [ ] Em homologação, gerar tráfego e uma indisponibilidade controlada. Conferir p95 por rota normalizada,
  CPU e memória por workload e horário, duração e recuperação da indisponibilidade percebida externamente.
  Confirmar que a checagem pública retorna apenas o estado.
  [SCRUM-68](https://matheusapostulo10.atlassian.net/browse/SCRUM-68)
- [ ] Executar uma emissão de token e, separadamente, uma operação protegida com dados sintéticos. Recuperar
  os logs JSON e o trace de cada fluxo por seus identificadores, conferir continuidade entre os componentes
  envolvidos e revisar os sinais coletados para confirmar a ausência de dados sensíveis.
  [SCRUM-69](https://matheusapostulo10.atlassian.net/browse/SCRUM-69)
- [ ] Conferir os painéis contra uma amostra de contagens e tempos conhecidos, incluindo abertura próxima da
  virada do dia, espera por peças, passagem ainda aberta, operação revertida e repetição. Demonstrar a
  contagem de falhas por integração e registrar as consultas dos painéis.
  [SCRUM-70](https://matheusapostulo10.atlassian.net/browse/SCRUM-70)
- [ ] Simular em homologação uma falha de OS, incluindo o caso detectado após a resposta HTTP. Receber o alerta
  por e-mail, localizar a ocorrência pelo ambiente e identificador de correlação e registrar disparo e
  encerramento depois da recuperação. Conferir o agrupamento de repetições e a ausência de alerta para uma
  rejeição de negócio esperada.
  [SCRUM-71](https://matheusapostulo10.atlassian.net/browse/SCRUM-71)
- [ ] Demonstrar os dashboards, logs e traces com tráfego de teste e refletir o monitoramento nos diagramas de
  componentes e de sequência dos fluxos de autenticação e abertura de OS exigidos pela Fase 3.

## Premissas para homologação

- A proposta adota a opção 1B da RFC-005, com OpenTelemetry na aplicação Java e New Relic como destino.
  A propagação de contexto e o envio de cada sinal serão detalhados na especificação técnica.
- O plano Free do New Relic informa ingestão de 100 GB por mês e até 500 checagens sintéticas mensais para
  monitores sujeitos à cota. O monitor ping simples fica fora dessa cota.
  [Plano Free](https://newrelic.com/pricing/free-tier) · [Limites de Synthetics](https://docs.newrelic.com/docs/synthetics/synthetic-monitoring/getting-started/monitor-limits/)
- A validação das permissões do `nri-bundle` depende de uma sessão no EKS do laboratório. Os contextos
  Kubernetes disponíveis nesta revisão são locais.
- A operação usa uma conta New Relic do projeto, com acessos individuais para a equipe. O ambiente
  `hml` é compartilhado operacionalmente, com uma sessão AWS Academy ativa por vez, seguindo a
  RFC-003 e a ADR-010. A validação do destino e dos acessos faz parte da homologação.

**Atualização de 23/12:** esclarecimento operacional das premissas já aprovadas, preservando escopo,
regras e critérios de aceite de 15/12.

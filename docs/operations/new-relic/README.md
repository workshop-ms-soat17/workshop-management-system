# Dashboard de observabilidade — New Relic

A primeira versão do [dashboard](workshop-dashboard.json) contém três páginas. A página **Aplicação** usa
métricas HTTP e logs do agente OpenTelemetry. No topo, os cartões mostram o total de requisições
com código HTTP, o percentual de sucesso (2xx e 3xx) e o de erro (4xx e 5xx), no ambiente e
período selecionados. **Ordens de serviço** usa os eventos de abertura, saída de
etapa e falha de processamento. **Falhas de integração por origem** soma e-mail e estoque
(`service_order.processing_failed`) e fornecedor externo (`purchase_order.integration_failed`).
**Infraestrutura** usa os sinais do Kubernetes e do Synthetics.
O seletor de ambiente controla as três páginas do mesmo dashboard.

## Importar

1. Copie o conteúdo de [workshop-dashboard.json](workshop-dashboard.json), já configurado para a
   conta `8864629`. Para usar outra conta, encontre o ID em **Administration → Access management →
   Accounts** e substitua todas as ocorrências de `"accountId": 8864629` pelo novo número sem aspas.
   [Como localizar o Account ID](https://docs.newrelic.com/docs/accounts/accounts-billing/account-structure/account-id/).
2. No New Relic, abra **Dashboards → Import dashboard**, cole o JSON, selecione a conta e salve.
3. No painel, selecione **Local** e o período dos testes.

Para atualizar o mesmo dashboard, use **Manage JSON** com a versão revisada do arquivo.
[Documentação de importação](https://docs.newrelic.com/docs/query-your-data/explore-query-data/dashboards/dashboards-charts-import-export-data/).

## Validação incremental

- Use o [guia de Compose](../../setup/local-docker-compose.md#observabilidade-no-new-relic) para habilitar
  a exportação. Considere as portas escolhidas na sua máquina. Se o kind ocupar 8080 e 8025, use
  `APP_PORT=8081` e `MAILPIT_UI_PORT=8026`.
- Selecione um intervalo recente e faça uma consulta protegida. Na página Aplicação, confira a rota,
  status HTTP e trace ID. A métrica de latência usa a unidade de segundos do histograma HTTP do agente.
- Execute o [fluxo principal de OS](../../api/manual-testing.md#sequência-executável) e compare os
  eventos de abertura e saída de etapa com os estados retornados pela API. A contagem diária usa a
  data de ocorrência em São Paulo. O tempo médio usa uma amostra por identificador de passagem, com
  deduplicação por agregação aninhada. Para alto volume, o limite de facetas da consulta precisa de
  validação adicional.
- A página de infraestrutura usa `workshop-local` ao selecionar **Local** e `workshop-hml`
  ao selecionar **Homologação**. Ambos filtram o namespace `workshop`. Os gráficos Kubernetes
  dependem do `nri-bundle` instalado no cluster selecionado.
  O monitor externo da entrega é `workshop-hml-health`. Os cartões de Synthetics ficam vazios
  em **Local** enquanto não houver um monitor chamado `workshop-local-health`.
  CPU e memória representam a média por contêiner de cada workload, incluindo Deployments,
  StatefulSets e DaemonSets. O uptime considera as checagens executadas durante o período selecionado.
  O readiness considera apenas amostras com esse atributo disponível. No ensaio kind, o
  `nri-bundle` publicou `isReady` como 0 ou 1. A consulta também aceita a forma booleana.

As consultas HTTP e de OS foram conferidas na conta em execução local. A página de infraestrutura
aguarda homologação. Para investigar uma série sem dados, execute a consulta no Query builder e
confira os nomes e tipos dos atributos ingeridos.

Se **Logs HTTP recentes** estiver preenchido e os cartões HTTP ainda estiverem vazios, consulte
o histograma diretamente no Query builder para a janela do ensaio:

```sql
FROM Metric SELECT count(http.server.request.duration)
WHERE service.name = 'workshop-local'
FACET http.route, http.response.status_code
SINCE 30 minutes ago LIMIT MAX
```

A métrica HTTP tem exportação periódica independente do envio dos logs. O Compose e o CD AWS
configuram temporalidade delta, conforme a recomendação do New Relic. Para um ensaio curto,
gere tráfego por mais de um intervalo de exportação e confira o período e o fuso mostrados no painel.
A aba **Infraestrutura** exibe o cluster do ambiente selecionado. Em homologação, a coleta
depende do `nri-bundle` no EKS e o uptime depende do monitor `workshop-hml-health`.

Referências: [NRQL](https://docs.newrelic.com/docs/nrql/nrql-syntax-clauses-functions/),
[variáveis de dashboard](https://docs.newrelic.com/docs/query-your-data/explore-query-data/dashboards/dashboard-template-variables/),
[agregações aninhadas](https://docs.newrelic.com/docs/nrql/using-nrql/nested-aggregation-make-ordered-computations-single-query/)
e [Kubernetes](https://docs.newrelic.com/attribute-dictionary/).

## Preparar homologação

### Conta e sessão do laboratório

Use uma conta Free do projeto para centralizar a ingestão. Convide a equipe com usuários Basic
individuais e mantenha o operador de observabilidade como Full Platform. Confirme a conta e a
região; a licença de ingestão fica fora do Git. Confira o consumo no painel de uso da conta
antes e depois do ensaio. O plano inclui 100 GB mensais de ingestão e os monitores de ping
simples ficam fora da cota de 500 checagens sintéticas.
[Plano Free](https://newrelic.com/pricing/free-tier).

Combine uma única sessão de deploy com o time. No início, renove os secrets temporários AWS
da Organization e siga o [roteiro AWS Academy](../../setup/aws-academy.md):
`infra-k8s` → `infra-db` → CD AWS da aplicação → `auth-lambda`. Use as versões integradas
e o ambiente `hml`, conforme a ADR-010. Reserve tempo para o destroy, inclusive a liberação
das interfaces de rede da Lambda.

### Aplicação Java

No GitHub Actions, configure o secret `NEW_RELIC_LICENSE_KEY` da Organization para o repositório da
aplicação. No environment `hml`, configure a variável `NEW_RELIC_OTLP_ENDPOINT` caso a conta use
outra região. O workflow CD AWS usa o endpoint US por padrão e valida o endpoint quando a chave
estiver presente. A pipeline grava a configuração no Secret `workshop-app` que o Deployment já
consome. Para deploy manual, use o bloco opcional de `k8s/overlays/aws/secrets.env.example` como
referência.

Após o deploy, valide o registro de `gatewayRequestId` a partir de `X-Request-Id`, sobrescrito
pelo Gateway. A pipeline habilita essa captura somente na AWS. Para investigar uma requisição
protegida, copie o valor de `apigw-requestid` da resposta do Postman e consulte o log group
`/aws/apigateway/workshop-hml` no CloudWatch. No New Relic Query builder:

```sql
FROM Log SELECT * WHERE service.name = 'workshop-hml'
  AND gatewayRequestId = '<apigw-requestid>' SINCE 30 minutes ago
```

Abra o trace pelo ID do registro retornado. Repita separadamente a emissão de token e procure
o ID da resposta correspondente no log de acesso do Gateway e nos logs da Lambda. Consulte
o trace da função no X-Ray quando o tracing estiver habilitado e autorizado.

### Kubernetes

Após iniciar o laboratório e selecionar o contexto EKS correto, prepare o Helm 3 e o Secret
`newrelic-license` no namespace `newrelic`, com a chave `license-key` fornecida fora do Git.
A configuração [nri-bundle-values.yaml](nri-bundle-values.yaml) referencia esse Secret e coleta
CPU, memória e eventos. A coleta de logs dos containers fica desativada para evitar duplicação
com o agente Java. A versão 9.0.3 foi selecionada com base nas
[notas oficiais do chart](https://docs.newrelic.com/docs/release-notes/infrastructure-release-notes/kubernetes-integration-release-notes/).

```bash
kubectl config current-context
kubectl auth can-i create namespaces
kubectl auth can-i create clusterroles
kubectl auth can-i create clusterrolebindings
kubectl auth can-i create daemonsets -n newrelic
helm repo add newrelic https://helm-charts.newrelic.com
helm repo update
helm template newrelic-bundle newrelic/nri-bundle --version 9.0.3 \
  --namespace newrelic -f docs/operations/new-relic/nri-bundle-values.yaml
```

Revise os manifests gerados, as permissões e os recursos no EKS. Como o agent coleta a partir
dos nodes, valide as permissões reais no laboratório antes de instalar.

Crie o namespace e injete a licença pelo terminal Bash sem exibir o valor na tela nem colocá-lo
na linha de comando:

```bash
kubectl create namespace newrelic --dry-run=client -o yaml | kubectl apply -f -
read -r -s -p "New Relic ingest license: " workshop_nr_license
printf '\n'
printf '%s' "$workshop_nr_license" | kubectl -n newrelic create secret generic newrelic-license \
  --from-file=license-key=/dev/stdin --dry-run=client -o yaml | kubectl apply --server-side -f -
unset workshop_nr_license
```

```bash
helm upgrade --install newrelic-bundle newrelic/nri-bundle --version 9.0.3 \
  --namespace newrelic -f docs/operations/new-relic/nri-bundle-values.yaml --wait
kubectl -n newrelic get pods,deployments,daemonsets
```

Confira em **Kubernetes** os dados associados a `workshop-hml`. O teste de homologação deve confirmar
também os gráficos de infraestrutura. A instalação e o monitor sintético ainda aguardam o ambiente EKS.

Ao encerrar a sessão, pause o monitor sintético e desinstale o release Helm antes de executar
o destroy documentado da infraestrutura compartilhada. Registre as evidências antes do destroy.

## Alertas e investigação em homologação

Crie o monitor ping `workshop-hml-health` com uma localização e intervalo de um minuto,
apontando para a rota pública `/health` do API Gateway quando estiver disponível. Pause-o fora
das sessões do laboratório.

Na política de alertas de homologação, configure um workflow com destino de e-mail da equipe e
as condições seguintes. As consultas ficam no modo de condição NRQL, com a janela definida na
configuração da condição.

| Condição | Limiar inicial |
|---|---|
| Falhas de processamento de OS | Uma ou mais ocorrências na janela de cinco minutos, com agrupamento por ocorrência |
| HTTP 5xx em ordens de serviço | Acima de 5% durante cinco minutos |
| Latência p95 | Acima de 1 s durante cinco minutos |
| Uptime externo | Duas checagens consecutivas com falha |

Falha operacional, com agrupamento por identificador:

```sql
FROM Log SELECT count(*)
WHERE service.name = 'workshop-hml' AND event = 'service_order.processing_failed'
FACET occurrenceId
```

Configure agregação Event timer, janela de cinco minutos e primeiro ponto acima de zero.
Configure encerramento por ausência de sinal da mesma ocorrência após cinco minutos. A condição
deve incluir o identificador de ocorrência no incidente. Durante a validação, confira que retries
da mesma operação permanecem associados ao incidente e que uma rejeição 4xx esperada fica fora
dessa condição.

Taxa de falhas HTTP e latência:

```sql
FROM Metric SELECT percentage(count(http.server.request.duration), WHERE http.response.status_code >= 500)
WHERE service.name = 'workshop-hml' AND http.route LIKE '/api/service-orders%'
```

```sql
FROM Metric SELECT percentile(http.server.request.duration, 95)
WHERE service.name = 'workshop-hml' AND http.route LIKE '/api/%'
```

Para o monitor sintético, configure a condição de duas falhas consecutivas e verifique a resolução
após uma checagem saudável. Registre os nomes e a configuração efetiva das condições no plano após
o teste em homologação.

Ao receber uma ocorrência, abra o incidente, selecione o ambiente Homologação no dashboard,
localize o identificador de ocorrência na tabela de falhas e consulte os logs pelo campo
`correlationId` ou pelo `trace.id` quando presente. Identifique a integração e a operação, confirme
a recuperação do serviço e acompanhe o encerramento do incidente. Registre horário, identificador,
causa e recuperação sem dados de clientes. As regras e o e-mail aguardam a validação na conta.

[Configuração de condições NRQL](https://docs.newrelic.com/docs/alerts/create-alert/create-alert-condition/create-nrql-alert-conditions/).

### Ensaio de homologação

Execute em uma sessão exclusiva do ambiente `hml`, com dados sintéticos e o time avisado.

1. Confira `/health` pelo Gateway, o monitor `workshop-hml-health` e os dados de CPU e memória
   no painel de infraestrutura. Gere tráfego pelos fluxos do Postman e confira p95 por rota.
2. Execute a [correlação dos dois fluxos](../../api/manual-testing.md#correlação-de-observabilidade).
   Compare as contagens e as durações de OS com uma amostra conhecida e confira se o painel
   separa os ambientes Local e Homologação.
3. Escolha duas OS sintéticas para aprovação. Execute a primeira com o Mailpit saudável.
   Para a segunda, anote o número de réplicas de `deployment/mailpit` em `workshop` e reduza
   temporariamente para zero. Aguarde a remoção dos endpoints do serviço Mailpit e então
   aprove o orçamento. A API deve responder `200` e o listener registrar a falha de e-mail.
   Restaure as réplicas assim que o evento for registrado e aguarde `kubectl rollout status`.
   Registre o e-mail do alerta, o `occurrenceId`, o agrupamento e o encerramento do incidente.
4. Crie uma ordem de compra com o SKU `SUPPLIER-TIMEOUT-001`, conforme o
   [roteiro manual](../../api/manual-testing.md#sequência-executável). A API deve responder `503` e o painel
   **Falhas de integração por origem** deve mostrar `supplier`. O alerta de falha de OS não deve disparar.
5. Na etapa de indisponibilidade do [ensaio do Gateway](../../features/platform/api-gateway-application-routing/technical-spec.md),
   mantenha a aplicação indisponível durante duas checagens do monitor. Registre a mudança
   de estado e o retorno de `200` após restaurar as réplicas. Confirme o encerramento no New Relic.
6. Registre horário, ambiente, resultados, consultas e IDs operacionais no plano. Preserve capturas
   e links que sirvam à gravação da Fase 3, sem credenciais, tokens ou dados pessoais.

# Especificação Funcional: Terraform da infraestrutura AWS executado na pipeline

| Campo | Valor |
|---|---|
| Feature | `terraform-pipeline-delivery` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-12 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-12 |
| Referências | Enunciado do Tech Challenge — Fase 3; `docs/adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md` |

Referências detalhadas:

- Tech Challenge — Fase 3, exigências de repositórios separados com CI/CD, `main` protegida com Pull Request
  obrigatório, deploy automático e Terraform executado pela pipeline;
- `docs/adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md` — 4 repositórios, ordem de provisionamento, `main` → deploy
  automático e `dev` → deploy manual, credenciais STS em secrets da Organization, state remoto por repositório;
- `docs/rfc/RFC-003-nuvem-e-limitacoes-do-learner-lab.md` — ambiente único `hml` e restrições L1–L12 do Learner Lab;
- `docs/adr/ADR-008-estrategia-de-ambientes-kind-local-e-aws.md` — ambiente local (kind) e AWS;
- `docs/features/platform/kubernetes-infrastructure-delivery/` — feature da fase 2 que criou as stacks
  `infra/aws/cluster` e `infra/aws/database`, aplicadas a partir do computador da pessoa desenvolvedora;
- Repositórios da Organization `workshop-ms-soat17`: `workshop-infra-k8s`, `workshop-infra-db` e
  `workshop-management-system`.

## Problema e resultado esperado

Na fase 2, a infraestrutura AWS (rede, cluster EKS e banco RDS) era criada e destruída por comandos Terraform
executados no computador da pessoa desenvolvedora. Nada garantia que o código de infraestrutura revisado era o mesmo
que foi aplicado, e cada mudança dependia de quem tinha o ambiente configurado na própria máquina.

Desde 09/12, o código de infraestrutura vive em dois repositórios próprios (`workshop-infra-k8s` e
`workshop-infra-db`), copiados com histórico, mas **nenhum deles tem pipeline**. O repositório da aplicação ainda
mantém uma cópia antiga em `infra/aws/`, e o seu deploy na AWS ainda cria o banco, então dois lugares podem alterar o
mesmo recurso.

O resultado esperado é:

1. toda mudança de infraestrutura entra por Pull Request, e o PR mostra se o código está bem formatado e válido e, com
   o lab ligado, o que seria criado, alterado ou destruído;
2. o merge na `main` aplica a infraestrutura automaticamente, e a `dev` pode ser aplicada sob demanda para validar
   antes da promoção;
3. a destruição do ambiente é feita pela pipeline, sob demanda e com confirmação explícita;
4. cada recurso da AWS tem um único repositório dono, e a aplicação passa a apenas consumir a infraestrutura criada
   pelos repositórios de infra.

## Atores e cenários

- **Pessoa desenvolvedora:** abre PRs nos repositórios de infra, liga o Learner Lab, atualiza as credenciais da sessão,
  dispara deploys e destruições manuais e acompanha as execuções.
- **Pipeline de infra (`workshop-infra-k8s`, `workshop-infra-db`):** valida, planeja, aplica ou destrói a
  infraestrutura do próprio repositório.
- **Pipeline da aplicação (`workshop-management-system`):** implanta a aplicação no cluster existente.
- **Revisor do PR:** lê o resultado da validação e o plano antes de aprovar o merge.
- **Equipe avaliadora:** assiste ao vídeo e confere nos repositórios que o Terraform roda na pipeline.

Cenários ponta a ponta:

1. **Início de uma sessão do lab.** A pessoa desenvolvedora liga o Learner Lab e atualiza as credenciais da sessão uma
   única vez, no nível da Organization. Os repositórios passam a usá-las sem nenhuma outra configuração.
2. **Primeiro uso numa conta de lab nova.** A pessoa desenvolvedora cria, uma única vez e seguindo um procedimento
   documentado, o armazenamento do state remoto e registra o nome dele na Organization.
3. **PR com o lab desligado.** Um PR num repositório de infra executa a verificação de formatação e de validade do
   código. O plano é pulado com um aviso explícito de que não havia credenciais válidas. O PR pode ser mergeado se a
   verificação passar.
4. **PR com o lab ligado.** Além da verificação, o PR apresenta o plano: a lista do que seria criado, alterado ou
   destruído. O plano fica disponível para consulta durante a revisão.
5. **Deploy de validação a partir da `dev`.** Com o lab ligado, a pessoa desenvolvedora dispara manualmente a
   aplicação da infraestrutura a partir da `dev` e confere o resultado.
6. **Promoção.** O merge na `main` aplica automaticamente a infraestrutura daquele repositório.
7. **Ordem de provisionamento.** Num lab recém-aberto, o cluster (`workshop-infra-k8s`) é aplicado antes do banco
   (`workshop-infra-db`), e só depois a aplicação é implantada. Se o banco for aplicado antes do cluster, a execução
   falha cedo, com uma mensagem que diz qual repositório aplicar primeiro, sem criar recursos pela metade.
8. **Deploy da aplicação.** A pipeline da aplicação implanta a nova versão no cluster e usa o banco já criado pelo
   `workshop-infra-db`, sem criar nem alterar recursos de infraestrutura.
9. **Fim da sessão.** A pessoa desenvolvedora dispara a destruição manualmente, confirmando o nome do ambiente, na
   ordem aplicação → banco → cluster. Ao final, nenhum recurso que consome crédito permanece.
10. **Destruição fora de ordem.** Se a destruição do cluster for disparada enquanto o banco ainda existe, a execução
    é recusada com uma mensagem que diz o que destruir antes.
11. **Credenciais expiradas.** Qualquer execução que precise da AWS com as credenciais vencidas falha logo no início,
    com uma mensagem que manda renovar as credenciais, sem alterar nenhum recurso.
12. **Duas execuções ao mesmo tempo.** Se uma segunda aplicação ou destruição do mesmo repositório for disparada
    enquanto outra está em andamento, ela espera a primeira terminar e nunca corrompe o state.
13. **Outro integrante.** Um integrante do grupo, com a própria conta de lab e a própria Organization, reproduz o
    ambiente seguindo os READMEs, sem editar o código Terraform.

## Regras de negócio

### Propriedade dos recursos

- Cada recurso da AWS pertence a um único repositório, conforme a tabela de divisão da ADR-010. Nesta feature,
  `workshop-infra-k8s` é dono da rede e do cluster, e `workshop-infra-db` é dono do banco e dos objetos de conexão
  que ele publica no cluster.
- A aplicação não cria, altera nem destrói recursos de infraestrutura. A cópia `infra/aws/` sai do repositório da
  aplicação.
- Um repositório só conhece o outro pelos valores publicados no state remoto (por exemplo, a rede e o cluster). Nunca
  há cópia manual de valores entre repositórios.
- As dependências entre repositórios são acíclicas: `workshop-infra-k8s` → `workshop-infra-db` → aplicação.

### Pull Request e proteção de branch

- `dev` e `main` só recebem mudanças por PR, conforme o ruleset existente.
- O check obrigatório do PR é a verificação de formatação e de validade, que não depende do lab. Um PR nunca fica
  bloqueado só porque o lab está desligado.
- O plano é informativo: com o lab desligado, ele é pulado com um aviso explícito, e o pulo nunca é apresentado como
  sucesso do plano.
- Até a consolidação com o grupo, a proteção exige PR e checks verdes, sem aprovação obrigatória (ADR-010).

### Aplicação e destruição

- O merge na `main` aplica a infraestrutura automaticamente. A `dev` só aplica sob demanda.
- Só as branches `dev` e `main` podem aplicar ou destruir, pelo environment `hml`.
- A destruição só acontece sob demanda, nunca por push, e exige digitar a confirmação do ambiente.
- A destruição respeita a ordem aplicação → banco → cluster e não deixa recurso órfão consumindo crédito.
- Uma execução que falha não deixa o state travado de forma silenciosa. O procedimento para destravar fica
  documentado.

### Credenciais, segredos e logs públicos

- As credenciais da sessão do lab ficam em secrets da Organization e são atualizadas uma vez por sessão para todos os
  repositórios. Não há credencial permanente nem OIDC (restrição L2 da RFC-003).
- A infraestrutura usa somente a `LabRole` e não cria roles de IAM.
- Nenhum segredo, senha, state ou arquivo de variáveis com valores reais é versionado.
- Os repositórios são públicos, então os logs também são. Nenhuma execução imprime número da conta, ARN, e-mail,
  endereço IP pessoal, senha do banco ou outro valor sensível. Valores sensíveis publicados pelo Terraform são
  marcados como sensíveis.

### Reprodutibilidade e robustez

- As zonas de disponibilidade são escolhidas pelo identificador estável da zona (AZ ID), não pelo nome, que muda de
  uma conta para outra (restrição registrada na RFC-003).
- As versões do Terraform, dos providers e das actions são fixas, e uma atualização acontece por PR.
- Falhas de rede passageiras ao baixar dependências não devem ser a causa mais comum de execuções vermelhas: a
  pipeline reaproveita o que já baixou em execuções anteriores.
- O ambiente único é o `hml` (RFC-003). O nome do banco identifica o ambiente (`workshop_hml`, conforme a ADR-010).

## Fora de escopo

- API Gateway, VPC Link e NLB interno (passo 5, ADR-009). O Service da aplicação continua com o load balancer da fase 2
  até lá.
- Repositório e pipeline da Lambda de autenticação por CPF, view somente-leitura e usuário de banco da Lambda
  (passo 4, RFC-004).
- Observabilidade: agente New Relic, logs estruturados, dashboards e alertas (passo 6, RFC-005).
- Ambiente de produção separado, segundo cluster ou segundo banco (RFC-003, Opção D).
- Destruição automática por horário e detecção automática de divergência (*drift*) entre o state e a AWS.
- Criação do armazenamento do state pela própria pipeline: ele é criado manualmente, uma vez por conta, porque o
  Terraform não consegue gerenciá-lo no lab (SCP documentada em `infra/aws/bootstrap/README.md`).
- Aprovação obrigatória de outra pessoa no PR (sobe para 1 na consolidação com o grupo).
- Mudanças em código de domínio, endpoints ou migrations da aplicação.

## Critérios de aceite

### Pull Request

- [ ] Um PR com código mal formatado ou inválido em `workshop-infra-k8s` ou `workshop-infra-db` fica reprovado no
      check obrigatório.
- [ ] Um PR correto com o lab desligado fica aprovado no check obrigatório e mostra o aviso de que o plano foi pulado.
- [ ] Um PR com o lab ligado apresenta o plano, que pode ser consultado durante a revisão.
- [ ] O ruleset de `dev`/`main` dos dois repositórios de infra exige o check obrigatório.

### Aplicação

- [ ] O merge na `main` de um repositório de infra aplica a infraestrutura dele automaticamente.
- [ ] Um disparo manual a partir da `dev` aplica a infraestrutura. A partir de outra branch, ele é recusado.
- [ ] Num lab recém-aberto, aplicar `workshop-infra-k8s` e depois `workshop-infra-db` cria cluster e banco sem passos
      no console, exceto atualizar as credenciais e, na primeira vez da conta, criar o armazenamento do state.
- [ ] Aplicar `workshop-infra-db` antes de `workshop-infra-k8s` falha antes de criar qualquer recurso, com uma
      mensagem que indica a ordem correta.
- [ ] Depois das duas aplicações, o deploy da aplicação implanta a versão nova, que fica pronta e responde ao smoke
      test usando o banco criado por `workshop-infra-db`.
- [ ] O repositório da aplicação não contém mais `infra/aws/`, e o seu deploy não cria nem altera recursos de
      infraestrutura.

### Destruição

- [ ] A destruição sem a confirmação correta é recusada antes de alterar qualquer recurso.
- [ ] A destruição do cluster com o banco ainda existente é recusada, com uma mensagem que indica o que destruir antes.
- [ ] Destruir na ordem aplicação → banco → cluster deixa a conta sem EKS, RDS, NAT Gateway, Elastic IP ou load
      balancer do projeto.

### Falhas e concorrência

- [ ] Com as credenciais vencidas, aplicação, plano e destruição falham no início com uma mensagem clara e sem
      alterar recursos.
- [ ] Uma segunda execução de aplicação ou destruição no mesmo repositório espera a primeira terminar.

### Segurança e documentação

- [ ] Nenhum log das execuções mostra número da conta, ARN, e-mail, IP pessoal ou senha.
- [ ] Nenhum arquivo versionado contém credencial, senha, state ou valores reais de variáveis.
- [ ] O README de cada repositório de infra explica o propósito, a ordem de provisionamento, como atualizar as
      credenciais da Organization, como fazer deploy e destruição e como destravar o state.
- [ ] A documentação da aplicação (`docs/setup/aws-academy.md`, `docs/operations/ci-cd.md` e README) reflete que a
      infraestrutura AWS mora nos repositórios de infra.

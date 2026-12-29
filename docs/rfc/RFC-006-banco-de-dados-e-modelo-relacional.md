# RFC 006: Banco de dados gerenciado e ajustes no modelo relacional

**Status:** Draft  
**Date:** 2026-12-29  
**Author:** Santiago Silvestre (redação assistida)  
**Approved by:** —  
**Affected areas:** persistência de todos os módulos, `workshop-infra-db` (RDS), `workshop-auth-lambda` (leitura)  
**Related decisions:** ADR-001, ADR-005, ADR-010, RFC-003, RFC-004

---

> **Natureza:** RFC de discovery; não autoriza implementação. A escolha do MySQL já está na ADR-001 (`Accepted`). Esta
> RFC faz a comparação que a ADR-001 registrou como não realizada e propõe se a decisão deve ser mantida. Qualquer
> migration nova segue o gate SDD do `AGENTS.md`.

## Objetivo

A fase 3 pede um banco gerenciado, a justificativa formal da escolha, os ajustes no modelo relacional e a explicação dos
relacionamentos. Esta RFC responde a três perguntas:

1. O MySQL continua sendo a escolha certa, agora comparado com as alternativas?
2. Como ele deve ser hospedado?
3. O que falta ajustar no modelo?

Os diagramas ER e a explicação dos relacionamentos estão em [Modelo de dados](../architecture/data-model.md).

## Contexto

Estado checado nas migrations, no código e no Terraform em 2026-12-29:

- O esquema tem 25 tabelas, 1 view e 22 chaves estrangeiras, criado só por migrations Flyway.
- O domínio é relacional: cliente, veículo, OS, execução, orçamento, peça e compra se referenciam por ID.
- Três fluxos dependem de transação e bloqueio de linha: reservar peças, receber uma compra e decidir um orçamento.
- O banco roda no RDS (`mysql` 8.4, `db.t3.micro`, 20 GB `gp3`), em subnets privadas, com disco criptografado e conexão
  TLS (`sslMode=REQUIRED`).
- Os testes automatizados usam H2 no modo MySQL.

## Critérios

1. Transações ACID e bloqueio de linha.
2. Restrições no próprio banco: chave estrangeira, unicidade e `CHECK`.
3. Serviço gerenciado que funcione no Learner Lab, dentro do crédito de US$ 50 (RFC-003).
4. Custo e risco da troca a poucos dias da entrega.
5. Experiência da equipe.

## Questão 1: qual banco?

### Opção 1A: MySQL 8.4 ✅ recomendada

- ✅ Atende aos critérios 1 e 2 com o InnoDB. O modelo já usa FK, unicidade, `CHECK` e coluna gerada.
- ✅ Já foi criado e destruído pela pipeline no lab, com o fluxo completo da oficina rodando nele.
- ✅ A equipe conhece, e o ambiente local usa a mesma versão principal (8.4).
- ❌ Não tem índice único parcial. "Só um registro ativo" exige uma coluna auxiliar (`open_slot` e
  `active_normalized_name_key`).
- ❌ No isolamento padrão, um `FOR UPDATE` em uma linha inexistente trava um intervalo do índice (*gap lock*). Isso
  causou deadlocks na abertura simultânea de OS, corrigidos em 24/12.

### Opção 1B: PostgreSQL

- ✅ Atende aos critérios 1 e 2 e tem índice único parcial, que dispensaria as colunas auxiliares.
- ✅ Também é oferecido pelo RDS.
- ❌ Exige converter o esquema e refazer a validação: `BINARY(16)`, colunas geradas, a criação do usuário da Lambda e o
  driver da função.
- ❌ Não foi testado no lab.

É a alternativa mais forte. Em um projeto novo, a disputa seria equilibrada. Aqui, o ganho não paga a troca.

### Opção 1C: SQL Server

- ✅ Atende aos critérios 1 e 2.
- ❌ É um produto comercial: a edição gratuita tem limites de tamanho e de recursos.
- ❌ Não traz um recurso de que o sistema precise, e a equipe não o usa no projeto.

### Opção 1D: banco NoSQL (DynamoDB)

- ✅ Escala horizontal e nenhum servidor para administrar.
- ❌ Não tem chave estrangeira nem `JOIN`. As regras que hoje o banco garante passariam para o código.
- ❌ Filtros livres (status, cliente, técnico, prioridade) exigiriam planejar um índice para cada combinação.
- ❌ O volume de uma oficina não precisa dessa escala.

### Comparação

| Critério | MySQL | PostgreSQL | SQL Server | DynamoDB |
|---|---|---|---|---|
| Transação e bloqueio de linha | Sim | Sim | Sim | Transações limitadas, sem bloqueio de linha |
| FK, unicidade e `CHECK` | Sim | Sim, com único parcial | Sim, com único filtrado | Não |
| Provado no nosso lab | **Sim** | Não | Não | Não |
| Custo da troca | Nenhum | Médio | Médio | Alto, refaz a persistência |
| Experiência da equipe | **Sim** (ADR-001) | Não avaliada | Não avaliada | Não avaliada |

## Questão 2: como hospedar?

### Opção 2A: Amazon RDS, uma instância ✅ recomendada

A AWS cuida da instalação, das correções e do disco. É o banco gerenciado pedido no enunciado, criado pelo Terraform de
`workshop-infra-db`.

### Opção 2B: MySQL em um pod do Kubernetes

É o que o ambiente local faz. Na nuvem, backup, atualização e recuperação ficariam com a equipe, e não seria um banco
gerenciado. Descartada para a AWS.

### Opção 2C: Amazon Aurora compatível com MySQL

Tem réplicas e recuperação mais rápidas, mas o volume do projeto não precisa disso, e ela não foi testada no lab. Fica
como evolução.

### O que muda em uma produção real

O ambiente `hml` é criado e destruído a cada sessão do lab. Por isso ele abre mão de proteções que uma oficina real
precisaria:

| Item | Hoje, no lab | Em produção |
|---|---|---|
| Alta disponibilidade | Uma instância, uma zona | Multi-AZ |
| Backup | Desligado (retenção 0) | Automático, com restauração testada |
| Proteção contra exclusão | Desligada, sem snapshot final | Ligada, com snapshot final |
| Usuário da aplicação | Usuário master do RDS | Usuário próprio, com privilégio mínimo |
| Certificado do servidor | Conexão criptografada, sem conferir o certificado | Conferido (`sslMode=VERIFY_IDENTITY`) |

## Questão 3: o que ajustar no modelo?

**Feito na fase 3:** a view `customer_auth_view`, para a Lambda ler só o necessário, e a coluna
`nominal_status_entered_at`, para medir o tempo em cada status. Os ajustes anteriores estão em
[Modelo de dados](../architecture/data-model.md#ajustes-no-modelo-relacional).

**Encontrado nesta revisão:**

| # | Achado | Efeito |
|---|---|---|
| M1 | `POST /api/service-orders` não confere o `customer_id`; só o veículo. A rota `/intake` não tem o problema | A OS pode ficar com um cliente inexistente ou que não é o dono do veículo |
| M2 | `service_orders.customer_id` não tem índice | O filtro por cliente lê a tabela toda |
| M3 | `estimates` não tem índice por `status` e `expires_at` | A rotina de expiração lê a tabela toda |
| M4 | Três tabelas auxiliares não têm chave primária | O banco aceita linhas repetidas |
| M5 | `status` de OS, execução e orçamento não tem `CHECK` | Só a aplicação garante valores válidos |

O M1 não expõe dados por si só: apenas usuários internos abrem OS, e a checagem de posse nega o acesso a quem não é o
`customer_id` gravado. O problema é que um erro de digitação do operador entregaria a OS ao cliente errado.

### Opção 3A: registrar os achados e corrigir depois da entrega ✅ recomendada

- ✅ Não altera código nem esquema já validados na AWS, a dois dias da entrega.
- ✅ Com o volume da demonstração, a falta dos índices não deve ser perceptível. Isso não foi medido.
- ❌ O M1 continua possível até a correção.

### Opção 3B: corrigir M1, M2 e M3 antes da entrega

- ✅ Entrega o modelo mais consistente.
- ❌ Exige o ciclo SDD completo, testes e uma nova validação na AWS, no mesmo dia da gravação do vídeo.

### Chave estrangeira entre contextos

Uma FK de `service_orders` para `customers` resolveria parte do M1, mas amarraria as tabelas de dois módulos. As specs
aprovadas preferem a referência por ID, para que um módulo possa ser separado no futuro. A recomendação é manter essa
regra e corrigir o M1 na aplicação, como já é feito com o veículo.

## Riscos e mitigações

| Risco | Mitigação |
|---|---|
| O H2 dos testes não se comporta como o MySQL em bloqueios (os deadlocks de 24/12 passaram nos testes) | Validar mudanças de concorrência em um MySQL real |
| Uma mudança na view quebrar a Lambda | A view é tratada como contrato público, conforme o comentário na migration |
| Perda de dados no `hml` | Aceito: o ambiente é descartável e só tem dados fictícios |
| Referência lógica apontar para um registro inexistente | Conferir na aplicação ao gravar; arquivar em vez de apagar |

## Decisões pendentes

1. **Banco:** manter o MySQL 8.4 (Opção 1A), confirmando a ADR-001 agora com a comparação.
2. **Hospedagem:** RDS com uma instância (Opção 2A), com a tabela de produção registrada como evolução.
3. **M1 (cliente não conferido):** aceitar como lacuna conhecida e corrigir depois da entrega (Opção 3A), sem FK entre
   contextos.
4. **M2 e M3 (índices):** aceitar e corrigir depois da entrega (Opção 3A), medindo antes com `EXPLAIN`.

M4 e M5 ficam como evolução, sem decisão agora.

## Próximos passos

- Se a Opção 3A for aprovada, registrar M1, M2 e M3 em `docs/tech-debt/`.
- Se a Opção 3B for aprovada, abrir a functional-spec em `docs/features/servicelifecycle/`.

## Referências

- [Modelo de dados](../architecture/data-model.md): diagramas ER, relacionamentos, índices e ajustes.
- [ADR-001](../adr/ADR-001-escolha-do-banco-de-dados.md): escolha do MySQL.
- [ADR-005](../adr/ADR-005-inter-module-integration-contract.md): integração entre módulos.
- [RFC-003](RFC-003-nuvem-e-limitacoes-do-learner-lab.md): limites e custo do Learner Lab.
- [RFC-004](RFC-004-autenticacao-de-cliente-por-cpf.md): view somente-leitura para a Lambda.
- [Correções de concorrência de 24/12](../features/platform/observability/implementation-plan.md).

---

**Last Updated:** 2026-12-29  
**Status:** Draft, proposta aguardando a revisão do grupo

# Modelo de dados

Responde a duas perguntas: **quais tabelas existem** e **por que elas se relacionam assim**. A escolha do MySQL está na
[ADR-001](../adr/ADR-001-escolha-do-banco-de-dados.md), e a comparação com outros bancos, na
[RFC-006](../rfc/RFC-006-banco-de-dados-e-modelo-relacional.md).

A fonte da verdade do esquema são as migrations em `src/main/resources/db/migration`. Em 2026-12-29 elas criam
**25 tabelas, 1 view e 22 chaves estrangeiras**. Os diagramas mostram as chaves e as colunas que explicam o modelo, não
todas as colunas.

## Como ler os diagramas

| Símbolo | Significado |
| --- | --- |
| Linha contínua | Chave estrangeira (FK): o MySQL recusa um valor que não existe na outra tabela |
| Linha tracejada | Referência lógica: a coluna guarda o ID, mas o MySQL não o confere (ou uma view sobre a tabela) |
| `\|\|` | Exatamente um |
| `o\|` | Zero ou um |
| `o{` | Zero ou muitos |
| `PK`, `FK`, `UK` | Chave primária, chave estrangeira e valor único |

Exemplo: `customers ||--o{ vehicles` significa que um cliente tem zero ou muitos veículos e que cada veículo pertence a
exatamente um cliente.

## 1. Visão geral entre os contextos

Só as tabelas principais e as ligações entre os bounded contexts. Todas as ligações entre contextos são lógicas.

```mermaid
erDiagram
    customers ||--o{ vehicles : "possui"
    customers ||..o{ service_orders : "solicita"
    vehicles ||..o{ service_orders : "é atendido em"
    customers ||..o{ estimates : "recebe"
    service_orders ||--o{ service_executions : "contém"
    service_orders ||..o{ estimates : "origina"
    catalog_services ||..o{ service_executions : "descreve"
    technicians |o..o{ service_executions : "executa"
    service_executions ||..o| stock_reservations : "reserva peças"
    service_executions |o..o{ purchase_demands : "gera falta"
    stock_items ||--o{ purchase_demands : "falta em"
    purchase_orders |o--o{ purchase_demands : "assume"
    purchase_orders ||--o| stock_receipts : "é recebido em"
    user_accounts |o..o{ purchase_orders : "fecha"
```

## 2. Cadastros e identidade (`registration` e `identity`)

```mermaid
erDiagram
    customers ||--o{ vehicles : "possui"
    customers ||..|| customer_auth_view : "exposto por"
    customers |o..o{ user_accounts : "linked_domain_id"

    customers {
        BINARY id PK
        VARCHAR document UK "CPF ou CNPJ, só dígitos"
        VARCHAR name
        VARCHAR contact_email
        VARCHAR contact_phone
        VARCHAR address_street "endereço completo ou vazio"
        BOOLEAN active "arquivamento lógico"
    }
    vehicles {
        BINARY id PK
        BINARY customer_id FK
        VARCHAR license_plate UK
        VARCHAR chassis_number UK "opcional"
        INTEGER model_year
        BIGINT mileage "opcional"
        BOOLEAN active
    }
    catalog_services {
        BINARY id PK
        VARCHAR name
        VARBINARY active_normalized_name_key UK "coluna gerada"
        DECIMAL base_price_value
        BOOLEAN active
    }
    user_accounts {
        BINARY id PK
        VARCHAR username UK
        VARCHAR password_hash "bcrypt"
        VARCHAR role
        BINARY linked_domain_id "cliente ou técnico, sem FK"
    }
    customer_auth_view {
        BINARY id "view, só leitura"
        VARCHAR document
        BOOLEAN active
    }
```

- **`customers` 1:N `vehicles`:** as duas tabelas são do mesmo contexto, então a ligação é uma FK sem remoção em
  cascata. Cliente e veículo são arquivados (`active = false`), não apagados, para não perder o histórico.
- **`customer_auth_view`:** é o único objeto que a Lambda de login por CPF pode ler. Não expõe nome, contato ou OS.
- **`user_accounts.linked_domain_id`:** aponta para um cliente ou para um técnico, conforme o papel. Uma FK só aceita
  uma tabela de destino, por isso a referência é lógica.
- **Nome único só entre serviços ativos:** a coluna gerada fica nula quando o serviço é arquivado, e um índice único do
  MySQL aceita vários nulos. Assim, o nome de um serviço arquivado pode ser usado de novo.

## 3. Ordem de serviço, orçamento e técnicos (`servicelifecycle`)

```mermaid
erDiagram
    service_orders ||--o{ service_executions : "contém"
    service_orders ||--o{ service_order_approved_estimates : "lista aprovados"
    service_orders ||..o{ estimates : "origina"
    estimates ||..o{ service_order_approved_estimates : "aprovado em"
    estimates ||--o{ estimate_lines : "tem"
    estimate_lines ||--o{ estimate_stock_items : "inclui peças"
    estimate_lines ||--o{ estimate_line_stock_availability : "fotografa saldo"
    service_executions ||..o{ estimate_lines : "é orçada em"
    service_executions ||--o{ service_execution_stock_requirements : "precisa de"
    service_executions ||--o{ service_execution_stock_availability : "fotografa saldo"
    technicians ||--o{ technician_specialties : "tem"
    technicians |o..o{ service_executions : "executa"
    technicians |o..o{ service_orders : "diagnostica"

    service_orders {
        BINARY id PK
        BINARY customer_id "sem FK"
        BINARY vehicle_id "sem FK"
        VARCHAR vehicle_license_plate "cópia do veículo"
        VARCHAR priority
        VARCHAR status_snapshot
        BINARY open_diagnosis_id
        BINARY diagnosis_assignee_id "técnico, sem FK"
        TIMESTAMP created_at
        DATETIME nominal_status_entered_at "fase 3"
    }
    service_executions {
        BINARY id PK
        BINARY service_order_id FK
        BINARY diagnosis_id
        BINARY catalog_service_id "sem FK"
        VARCHAR name "cópia do catálogo"
        DECIMAL price_value "cópia do catálogo"
        VARCHAR status
        BINARY authorized_by_estimate_id "sem FK"
        BINARY assigned_technician_id "sem FK"
        BINARY diagnosed_by_technician_id "sem FK"
        BINARY stock_reservation_id "sem FK"
        TIMESTAMP started_at
        TIMESTAMP completed_at
    }
    service_execution_stock_requirements {
        BINARY service_execution_id FK
        BINARY stock_item_id "sem FK"
        INTEGER quantity
        VARCHAR name_snapshot
        DECIMAL price_snapshot_value
    }
    service_execution_stock_availability {
        BINARY service_execution_id PK, FK
        BINARY stock_item_id PK "sem FK"
        INTEGER shortage_quantity
        VARCHAR status
    }
    service_order_approved_estimates {
        BINARY service_order_id FK
        BINARY estimate_id "sem FK"
    }
    estimates {
        BINARY id PK
        BINARY service_order_id "sem FK"
        BINARY diagnosis_id UK
        BINARY customer_id "sem FK"
        VARCHAR status
        TIMESTAMP expires_at
    }
    estimate_lines {
        BINARY id PK
        BINARY estimate_id FK
        BINARY service_execution_id "sem FK"
        VARCHAR service_name
        DECIMAL service_price_value
    }
    estimate_stock_items {
        BINARY id PK
        BINARY estimate_line_id FK
        BINARY stock_item_id "sem FK"
        INTEGER quantity
        DECIMAL price_snapshot_value
    }
    estimate_line_stock_availability {
        BINARY estimate_line_id PK, FK
        BINARY stock_item_id PK "sem FK"
        INTEGER shortage_quantity
        VARCHAR status
    }
    technicians {
        BINARY id PK
        VARCHAR name
        VARCHAR status
    }
    technician_specialties {
        BINARY technician_id FK
        VARCHAR specialty
    }
```

- **`service_orders` 1:N `service_executions`:** a execução só existe dentro da OS e é gravada junto com ela.
- **Um diagnóstico, um orçamento:** o diagnóstico não tem tabela própria. Seu ID agrupa as execuções, e
  `uk_estimates_diagnosis_id` impede um segundo orçamento para o mesmo diagnóstico.
- **`estimates` e `service_orders` são aggregates diferentes:** por isso a ligação é lógica, embora estejam no mesmo
  contexto.
- **Nome e preço copiados:** execução, orçamento e peças guardam o valor do momento. Um reajuste no catálogo não muda um
  orçamento já enviado.
- **`status_snapshot`:** o status da OS é calculado a partir das execuções e guardado pronto, para a listagem não
  recalcular cada OS.

## 4. Estoque e compras (`stockprocurement`)

```mermaid
erDiagram
    stock_items ||--o{ stock_reservation_lines : "é reservado em"
    stock_reservations ||--o{ stock_reservation_lines : "tem"
    stock_items ||--o{ purchase_demands : "falta em"
    stock_items ||--o{ low_stock_occurrences : "fica baixo em"
    purchase_demands ||--o| low_stock_occurrences : "atende"
    purchase_orders |o--o{ purchase_demands : "assume"
    purchase_orders ||--o{ purchase_order_lines : "tem"
    stock_items ||--o{ purchase_order_lines : "é comprado em"
    purchase_orders ||--o{ purchase_order_demand_links : "cobre"
    purchase_demands ||--o{ purchase_order_demand_links : "é coberta por"
    purchase_orders ||--o| stock_receipts : "é recebido em"
    stock_receipts ||--o{ stock_receipt_lines : "tem"
    stock_items ||--o{ stock_receipt_lines : "entra em"

    stock_items {
        BINARY id PK
        VARCHAR sku UK
        VARCHAR type
        DECIMAL price_value
        INTEGER available_quantity "nunca negativo"
        INTEGER minimum_quantity
        INTEGER target_quantity
        BOOLEAN active
    }
    stock_reservations {
        BINARY id PK
        BINARY service_execution_id UK "sem FK"
        VARCHAR status
        TIMESTAMP consumed_at
    }
    stock_reservation_lines {
        BINARY reservation_id PK, FK
        BINARY stock_item_id PK, FK
        INTEGER quantity
    }
    purchase_demands {
        BINARY id PK
        VARCHAR origin UK "reparo ou estoque baixo"
        BINARY origin_reference_id UK "sem FK"
        BINARY stock_item_id FK, UK
        BINARY claimed_by_purchase_order_id FK
        INTEGER suggested_quantity
        VARCHAR status
    }
    low_stock_occurrences {
        BINARY id PK
        BINARY stock_item_id FK, UK
        INTEGER open_slot UK "1 se aberta, nulo se fechada"
        BINARY purchase_demand_id FK, UK
        VARCHAR status
    }
    purchase_orders {
        BINARY id PK
        BINARY idempotency_key UK
        VARCHAR external_reference UK
        VARCHAR status
        BINARY closed_by_user_account_id "sem FK"
    }
    purchase_order_lines {
        BINARY purchase_order_id PK, FK
        BINARY stock_item_id PK, FK
        INTEGER quantity
    }
    purchase_order_demand_links {
        BINARY purchase_order_id PK, FK
        BINARY purchase_demand_id PK, FK
    }
    stock_receipts {
        BINARY id PK
        BINARY purchase_order_id FK, UK
        BINARY received_by_user_account_id "sem FK"
        TIMESTAMP received_at
    }
    stock_receipt_lines {
        BINARY movement_id PK
        BINARY stock_receipt_id FK, UK
        BINARY stock_item_id FK, UK
        INTEGER quantity
        INTEGER available_before
        INTEGER available_after
    }
```

Quando mais de uma coluna da mesma tabela aparece como `UK`, a unicidade pode ser do conjunto. É o caso de
`purchase_demands` (origem, referência e item), `low_stock_occurrences` (item e `open_slot`) e `stock_receipt_lines`
(recebimento e item).

- **`purchase_orders` N:N `purchase_demands`:** um pedido atende várias demandas, e uma demanda pode passar por mais de
  um pedido, por exemplo depois de uma recusa do fornecedor. `purchase_order_demand_links` guarda esse histórico.
- **Uma reserva por execução e um recebimento por pedido:** os índices únicos impedem reservar ou dar entrada duas
  vezes.
- **Uma ocorrência aberta por item:** `open_slot` vale 1 enquanto a ocorrência está aberta e fica nulo ao fechar. É a
  mesma técnica do nome de serviço: só os valores não nulos disputam a unicidade.
- **`origin_reference_id`:** aponta para uma execução ou para uma ocorrência de estoque baixo, conforme `origin`.

## Onde há chave estrangeira e onde não há

| Ligação | Tipo | Motivo |
| --- | --- | --- |
| Dentro do mesmo aggregate (OS e execuções, pedido e linhas) | FK | As linhas são gravadas juntas e uma não existe sem a outra |
| Entre tabelas do mesmo contexto | FK em `registration` e `stockprocurement`; lógica entre OS, orçamento e técnico | Decidido em cada spec |
| Entre bounded contexts | Lógica (UUID) | Os módulos ficam independentes, conforme a [ADR-005](../adr/ADR-005-inter-module-integration-contract.md) |

O custo da referência lógica é que o banco não barra um ID inexistente, e a aplicação precisa conferir. A abertura
completa (`POST /api/service-orders/intake`) identifica cliente e veículo. A abertura direta
(`POST /api/service-orders`) confere o veículo, mas **não confere o cliente**.
Ver [Lacunas conhecidas](#lacunas-conhecidas).

## Consistência garantida pelo banco

Estas regras valem mesmo se houver um defeito na aplicação:

- **Saldo nunca negativo:** `CHECK (available_quantity >= 0)`.
- **Recebimento que fecha a conta:** saldo depois menos saldo antes é igual à quantidade recebida.
- **Estado coerente:** um pedido `CLOSED` precisa ter data e autor do fechamento; uma reserva `CONSUMED` precisa ter
  data de consumo.
- **Sem duplicidade:** CPF/CNPJ, placa, chassi, SKU, usuário e chave de idempotência do pedido são únicos.
- **Dinheiro exato:** valores em `DECIMAL`, nunca em ponto flutuante.

A disputa pelo mesmo registro é resolvida com bloqueio de linha (`SELECT ... FOR UPDATE`), por exemplo quando duas
execuções reservam a mesma peça.

## Índices e as consultas que eles atendem

A tabela lista os índices criados para uma consulta. As chaves primárias, as chaves únicas e as FKs também têm índice.

| Índice | Consulta atendida |
| --- | --- |
| `idx_service_orders_status_created_at` | Filtro da listagem de OS por status (a ordenação é feita na aplicação) |
| `idx_estimates_service_order_id_status` | Orçamento de uma OS em determinado status |
| `idx_service_executions_execution_time_metrics` | Tempo médio de execução por serviço e período |
| `idx_purchase_demands_status_created` | Demandas abertas, da mais antiga para a mais nova |
| `idx_purchase_orders_status_updated` | Pedidos por status e atualização |
| `idx_stock_items_low_stock_detection` | Itens ativos abaixo do mínimo |
| `idx_low_stock_occurrences_item_detected` | Histórico de estoque baixo por item |

## Ajustes no modelo relacional

| Migration | Ajuste | Ganho |
| --- | --- | --- |
| `V20260919120000` | `service_orders.created_at` e índice por status e data | OS mais antigas primeiro na listagem, e filtro por status com índice |
| `V20260926043630` | Índice de `estimates` por OS e status | Consulta do orçamento de uma OS sem ler a tabela toda |
| `V20261215015651` | View `customer_auth_view` (**fase 3**) | A Lambda lê só ID, documento e situação, com um usuário próprio |
| `V20261216004813` | `service_orders.nominal_status_entered_at` (**fase 3**) | Mede o tempo em cada status para o dashboard |

`nominal_status_entered_at` é anulável de propósito: uma OS anterior à migration não tem essa data, e inventar uma
distorceria o tempo médio.

## Lacunas conhecidas

| Lacuna | Efeito | Tratamento proposto |
| --- | --- | --- |
| `service_orders.customer_id` não é conferido pelo banco nem por `POST /api/service-orders` | Uma OS pode apontar para um cliente inexistente ou que não é o dono do veículo | [RFC-006](../rfc/RFC-006-banco-de-dados-e-modelo-relacional.md), decisão 3 |
| Sem índice em `service_orders.customer_id` | O filtro por cliente lê a tabela toda | RFC-006, decisão 4 |
| Sem índice por `status` e `expires_at` em `estimates` | A rotina de expiração lê a tabela toda | RFC-006, decisão 4 |
| `service_order_approved_estimates`, `service_execution_stock_requirements` e `technician_specialties` sem PK | O banco aceita linhas repetidas | RFC-006, evolução |
| `status` da OS, da execução e do orçamento sem `CHECK` | Só a aplicação garante valores válidos | RFC-006, evolução |

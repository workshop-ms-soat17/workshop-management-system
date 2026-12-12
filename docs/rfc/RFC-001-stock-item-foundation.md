# RFC 001: Fundação de Stock Item

**Status:** Implemented  
**Date:** 2026-08-08  
**Author:** Matheus Apostulo  
**Approved by:** —  
**Affected areas:** `stockprocurement`, `servicelifecycle`  
**Related decisions:** —

---

> **Natureza:** RFC de discovery do domínio de estoque. O primeiro incremento foi especificado e implementado em
> `docs/features/stockprocurement/stock-domain-foundation/`; as demais entregas exigem specs próprias.

## Objetivo

Definir o modelo de Stock Item e a fronteira entre Stock & Procurement e Service Lifecycle, delimitando o escopo do
primeiro incremento.

## Contexto

O termo Stock Item surgiu no Domain Storytelling para representar peças, consumíveis e insumos durante diagnóstico,
orçamento e execução. O modelo anterior tratava `Stock` como aggregate com ID e continha apenas um scaffolding de
`Part`, sem esclarecer a propriedade de Stock Requirement, snapshots e reservas.

## Decisões

- Stock é a capability; não existe entidade ou `stockId` no MVP.
- Stock Item é o conceito unificado e possui tipo obrigatório `PART`, `CONSUMABLE` ou `SUPPLY`.
- Stock Requirement pertence a Service Lifecycle e referencia Stock Item por ID e quantidade.
- O Technician parte da lista ampla de Stock Items ativos e a restringe com filtros combináveis.
- A disponibilidade consultada é informativa e não reserva saldo.
- A futura Estimate congela seu snapshot comercial na criação.
- A reserva efetiva cria uma Stock Reservation vinculada à Service Execution.
- O primeiro incremento implementa somente catálogo, busca, atualização e desativação de Stock Items.
- O primeiro incremento persiste somente a quantidade disponível inicial; contador reservado, nível mínimo e demais
  dados de inventário nascem com as features que implementarem seus comportamentos.

## Consequências

- o scaffolding `/api/parts` poderá ser substituído sem compatibilidade;
- nenhum aggregate artificial será criado para agrupar todos os Stock Items;
- a consulta ampla será uma operação de coleção com filtros opcionais, não um endpoint diferente para cada filtro;
- as decisões permanecem válidas mesmo que a implementação seja dividida em várias features.

## Próximos passos

Entregas separadas, rastreadas em `docs/backlog.md`, que exigirão suas próprias specs quando priorizadas:

- operações de inventário e baixo estoque;
- ciclo de Stock Reservation;
- integração de Stock Requirement e Estimate;
- Procurement e Purchase Order;
- revisão e versionamento de Estimate.

## Referências

- `docs/features/stockprocurement/stock-domain-foundation/functional-spec.md`;
- `docs/backlog.md`;
- [Ubiquitous Language no Miro](https://miro.com/app/board/uXjVH9faCu4=/?moveToWidget=3458764679684049703).

---

**Last Updated:** 2026-12-11  
**Status:** Implemented (aceita e implantada; formato alinhado ao `RFC-template.md` em 2026-12-11, sem mudança de
conteúdo)

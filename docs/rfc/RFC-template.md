# RFC NNN: [Título curto do problema em discussão]

**Status:** Draft <!-- Draft | Accepted | Implemented | Rejected | Superseded by RFC-XXX -->  
**Date:** [AAAA-MM-DD] <!-- ISO 8601; data em que a RFC foi aberta -->  
**Author:** [Nome de quem redigiu; acrescente "(redação assistida)" se um agente escreveu o texto]  
**Approved by:** — <!-- "Nome, AAAA-MM-DD" só após aprovação humana explícita; agente nunca preenche sozinho -->  
**Affected areas:** [Módulos/bounded contexts/repositórios/infraestrutura impactados]  
**Related decisions:** [ADR-XXX / RFC-XXX / AD-XXX relacionadas, se houver]

---

> **Natureza:** RFC de discovery; não autoriza implementação. [Diga para onde vão as decisões: ADR, specs SDD de
> qual feature/passo.]

## Objetivo

[O problema a resolver e por que decidir agora. Liste requisitos ou restrições que a solução precisa atender.]

## Contexto

[Opcional. Estado atual, checado no código/ambiente, com referências concretas (`caminho/Arquivo.java:linha`,
saída de comando, data da verificação).]

## Opções

[Para um único problema, liste as opções. Para vários problemas independentes, use "## Questão N: [pergunta]"
com "### Opção NA/NB" dentro de cada uma.]

### Opção A: [Nome] ✅ recomendada

[Descrição, prós e contras.]

### Opção B: [Nome]

[Descrição, prós e contras.]

## Riscos e mitigações

| Risco | Mitigação |
|---|---|
| [Risco] | [Mitigação] |

## Decisões pendentes

<!-- Enquanto Draft. Ao aprovar, renomeie para "## Decisões (aprovadas por [Nome] em AAAA-MM-DD)", registre a opção
escolhida e a justificativa de cada item e acrescente "## Consequências". -->

1. [Decisão que o revisor precisa tomar, com a recomendação.]

## Consequências

<!-- Só depois de Accepted: o que passa a valer, o que muda em código/infra/docs e o que fica como evolução. -->

## Próximos passos

[Opcional. Specs SDD, ADRs ou tarefas que nascem desta RFC.]

## Referências

- [Documento ou link relacionado]

---

**Last Updated:** [AAAA-MM-DD]  
**Status:** [repita o status atual, com uma nota curta se ele mudou desde a abertura]

<!--
Convenções deste projeto (mesmo padrão de `docs/adr/ADR-template.md` e `docs/tech-debt/TD-template.md`):
- Título: "# RFC NNN: Título". Arquivo: `RFC-NNN-slug-em-kebab-case.md`.
- Corpo em português (pt-BR); identificadores de código, endpoints e valores de status ficam na forma canônica.
- Datas em ISO 8601 (AAAA-MM-DD). Linhas com no máximo 120 caracteres (exceto tabelas e URLs).
- Numeração sequencial em docs/rfc/: não reutilize números; confira o próximo livre no `CLAUDE.md` e na pasta.
- RFC x ADR: a RFC é a discussão (compara opções e pede decisão). Decisões arquiteturais significativas (difíceis
  de reverter, que afetam vários módulos/repositórios ou com trade-off real) viram ADR; decisões pequenas e locais
  ficam registradas na própria RFC, na seção "Decisões".
- Uma RFC não autoriza implementação: features seguem o gate SDD do `AGENTS.md`
  (functional-spec → aprovação → technical-spec → aprovação → implementation-plan).
- Status: `Draft` até a aprovação humana explícita; `Accepted` quando aprovada; `Implemented` quando, além de aceita,
  foi implantada: as features que dela nasceram foram entregues (cite-as em "Consequências"); `Superseded by RFC-XXX` se outra RFC a substituir.
  Um agente nunca aprova nem muda o status em nome do revisor.
-->

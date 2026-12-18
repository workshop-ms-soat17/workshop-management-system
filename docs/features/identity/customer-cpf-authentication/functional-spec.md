# Especificação Funcional: Autenticação de cliente por CPF

| Campo | Valor |
|---|---|
| Feature | `customer-cpf-authentication` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-14 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-14 |
| Referências | Tech Challenge Fase 3 (função serverless que valida o CPF, consulta o cliente e emite JWT, atrás de um API Gateway); [RFC-004](../../../rfc/RFC-004-autenticacao-de-cliente-por-cpf.md) (`Accepted`, 2026-12-11); [RFC-003](../../../rfc/RFC-003-nuvem-e-limitacoes-do-learner-lab.md) (SSM, limitações do lab); [ADR-003](../../../adr/ADR-003-authentication-strategy.md); [ADR-009](../../../adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md); [ADR-010](../../../adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md) (repositório `workshop-auth-lambda`); feature [`jwt-authentication`](../../platform/jwt-authentication/functional-spec.md) |

## Problema e resultado esperado

Hoje um cliente só obtém um token se um ADMIN tiver criado para ele um `UserAccount` com usuário, senha e papel
`CUSTOMER`. A fase 3 pede que o cliente **se identifique só com o CPF**: uma função serverless recebe o CPF, valida,
confere se o cliente existe e está ativo e devolve um JWT que a aplicação aceita, tudo atrás de um API Gateway.

Resultado esperado: um cliente cadastrado e ativo informa o CPF, recebe um token de curta duração e, com ele, usa as
rotas que o papel `CUSTOMER` já acessa hoje (status da Service Order e consulta/decisão de Estimate), sem nenhuma conta
criada por um ADMIN. O login por usuário e senha continua funcionando como antes.

## Atores e cenários

- **Customer** (pessoa física, cadastrada em `registration` com CPF): identifica-se pelo CPF para acompanhar a Service
  Order e decidir o Estimate.
- **Função de autenticação** (`workshop-auth-lambda`): valida o CPF, consulta o cliente e emite o token.
- **Aplicação** (`workshop-management-system`): aceita o token emitido pela função, além dos tokens que ela própria já
  emite.

Cenários ponta a ponta:

1. Cliente ativo informa um CPF válido (com ou sem máscara) → recebe um token `CUSTOMER` válido por 15 minutos.
2. Cliente chama uma rota permitida ao `CUSTOMER` com esse token → a chamada é processada normalmente.
3. CPF com formato ou dígitos verificadores inválidos → recusado sem consultar o cadastro.
4. CPF válido, mas sem cliente cadastrado → recusado.
5. CPF válido de um cliente inativo (arquivado) → recusado com **a mesma resposta** do cenário 4.
6. Token expirado (mais de 15 minutos) → a aplicação recusa.
7. Token da função adulterado para outro papel (por exemplo `ADMIN`) ou assinado com outro segredo → a aplicação
   recusa.
8. Muitas tentativas em sequência → o Gateway passa a recusar temporariamente (limite de requisições).

## Regras de negócio

- **Entrada:** um único campo, o CPF. Aceita só dígitos (`12345678909`) ou com máscara (`123.456.789-09`), as mesmas
  formas que o cadastro de cliente aceita. Campo ausente, vazio ou corpo inválido é tratado como CPF inválido.
- **Validação antes de consultar:** formato e dígitos verificadores são conferidos primeiro. CPF inválido nunca chega a
  consultar o cadastro.
- **Só pessoa física:** um CNPJ é recusado como CPF inválido. Clientes cadastrados com CNPJ não usam este login.
- **Cliente apto:** existe no cadastro **e** está ativo. Cliente arquivado não recebe token.
- **Resposta que não revela o cadastro:** "não existe" e "inativo" recebem exatamente a mesma resposta (status,
  código e mensagem), para que ninguém descubra quais CPFs estão cadastrados.
- **Token emitido pela função:**
  - identifica o **cliente** (ID do `Customer`), não um `UserAccount`;
  - carrega sempre e somente o papel `CUSTOMER`;
  - tem emissor próprio (`workshop-customer-auth`), distinto do emissor da aplicação;
  - expira **15 minutos** após a emissão; não há renovação: expirado, o cliente se identifica de novo.
- **Aceitação na aplicação:** um token do emissor `workshop-customer-auth` só é aceito se estiver assinado com o
  segredo próprio da função **e** tiver o papel `CUSTOMER`. Qualquer outra combinação é recusada como não autenticada.
  Tokens da própria aplicação (login por usuário e senha) seguem as regras atuais, sem mudança.
- **Permissões do `CUSTOMER`:** as mesmas de hoje. Esta feature não abre nem fecha nenhuma rota.
- **Cliente desativado depois do login:** o token já emitido continua válido até expirar (no máximo 15 minutos).
  Limitação aceita: o token não é consultado a cada chamada.
- **Dados mínimos:** a função só enxerga, no cadastro, o ID, o documento e a situação (ativo/inativo) do cliente, e
  apenas para leitura. Ela não lê nome, contato, veículos nem Service Orders.
- **Privacidade:** o CPF completo nunca aparece em log, mensagem de erro ou resposta. Logs mostram no máximo os
  últimos dígitos.
- **Limite de tentativas:** a rota de identificação tem limite de requisições no Gateway; excedido, a resposta é de
  excesso de requisições.
- **Formato de erro:** as respostas de erro da função usam o mesmo formato da aplicação (código estável + mensagem).

## Fora de escopo

- **Checagem de posse do `CUSTOMER`** (um cliente só ver ou decidir a própria Service Order/Estimate). É obrigatória
  antes da entrega, mas é a feature separada `customer-ownership-check` (RFC-004, decisão 6).
- **Criação do API Gateway em si** (HTTP API, VPC Link, NLB interno): passo 5 da fase 3 (ADR-009). Esta feature
  define a rota de identificação; como ela é ligada ao Gateway e testada antes do passo 5 é decidido na
  technical-spec.
- Login de cliente pessoa jurídica (CNPJ).
- Segundo fator, senha ou código de uso único por e-mail/SMS: evolução registrada nos riscos da RFC-004. O login só
  por CPF é limitação aceita pelo enunciado.
- Refresh token e revogação de token antes da expiração.
- Mudança nas permissões por papel ou nas regras de `ServiceOrder`/`Estimate`.
- Cadastro de cliente pela função (ela só consulta).

## Critérios de aceite

- [ ] CPF válido de cliente ativo, com ou sem máscara → resposta de sucesso com um token `CUSTOMER`, emissor
      `workshop-customer-auth`, identificando o cliente e válido por 15 minutos.
- [ ] CPF com formato inválido, dígitos verificadores errados, CNPJ, campo vazio ou ausente → recusa por entrada
      inválida, **sem** consulta ao cadastro (verificável por teste da função).
- [ ] CPF válido sem cadastro e CPF válido de cliente inativo → recusa por não autenticado, com status, código e
      mensagem **idênticos** nos dois casos.
- [ ] Com o token da função, o cliente acessa as rotas hoje permitidas ao `CUSTOMER` (status da Service Order,
      consulta e decisão de Estimate) e recebe recusa por falta de permissão nas demais.
- [ ] Token da função expirado → a aplicação recusa por não autenticado.
- [ ] Token do emissor `workshop-customer-auth` com papel diferente de `CUSTOMER`, ou assinado com o segredo da
      aplicação, ou com qualquer outro segredo → a aplicação recusa por não autenticado.
- [ ] Login por usuário e senha e os tokens da aplicação continuam funcionando sem mudança (testes existentes
      verdes).
- [ ] A função lê o cadastro apenas pelo conjunto mínimo (ID, documento, ativo), com acesso somente de leitura;
      tentativa de escrita ou de ler outra tabela é negada pelo banco.
- [ ] Nenhum log da função ou da aplicação contém o CPF completo ou o token.
- [ ] Excesso de requisições na rota de identificação é recusado pelo Gateway (limite configurado e documentado).
- [ ] Contrato da rota de identificação (entrada, respostas e códigos de erro) documentado e coberto no Postman e em
      `docs/api/manual-testing.md`.

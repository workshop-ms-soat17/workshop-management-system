# Especificação Funcional: API Gateway como única entrada da aplicação

| Campo | Valor |
|---|---|
| Feature | `api-gateway-application-routing` |
| Status | Approved |
| Responsável | Santiago Silvestre |
| Atualizado em | 2026-12-19 |
| Aprovado por | Santiago Silvestre |
| Aprovado em | 2026-12-19 (reaprovada no mesmo dia, com o ajuste do registro de acessos) |
| Referências | Enunciado do Tech Challenge — Fase 3; `docs/adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md` |

Referências detalhadas:

- `docs/adr/ADR-009-api-gateway-e-padrao-de-comunicacao.md` — HTTP API + VPC Link + NLB interno; a app deixa de ter
  endereço público;
- `docs/adr/ADR-010-repositorios-e-ci-cd-da-fase-3.md` — dono de cada recurso; `main` → deploy automático, `dev` →
  deploy manual;
- `docs/rfc/RFC-004-autenticacao-de-cliente-por-cpf.md` — o Gateway só roteia; quem valida o token é a app;
- `docs/rfc/RFC-005-observabilidade-com-new-relic.md` — uso do `/health` e da correlação no passo 6;
- `docs/tech-debt/TD-003-achados-de-seguranca-aceitos-sem-correcao.md` — aceite da senha inicial do `admin`,
  condicionado ao acesso restrito a um único IP;
- `docs/features/platform/terraform-pipeline-delivery/` — decisão D20, que adiou para esta feature o deploy automático
  da app;
- `docs/features/identity/customer-cpf-authentication/` — criou o API Gateway com a rota `POST /auth/customer`.

## Problema e resultado esperado

Hoje o ambiente `hml` tem duas portas. O login do cliente por CPF entra pelo API Gateway. Todo o resto entra por um load
balancer público da própria aplicação, em HTTP sem criptografia e liberado só para o IP da pessoa desenvolvedora. Isso
causa quatro problemas:

1. o enunciado pede um API Gateway na frente da aplicação, e hoje ele só está na frente do login;
2. o cliente recebe o token num endereço e precisa usá-lo em outro, ao qual não tem acesso;
3. o bloqueio por IP é a única proteção da conta `admin`, cuja senha inicial está publicada no repositório. Abrir a
   entrada sem trocar essa senha daria acesso administrativo a qualquer pessoa;
4. o deploy da aplicação na AWS ainda é manual, e o enunciado pede deploy automático a partir da `main`.

O resultado esperado é:

1. um único endereço público, com HTTPS, atende o login do cliente e a API da aplicação;
2. a aplicação não pode ser acessada pela internet sem passar pelo Gateway;
3. a senha publicada do `admin` não funciona no ambiente AWS;
4. o merge na `main` implanta a aplicação e comprova o funcionamento pelo mesmo endereço que os usuários usam;
5. o Gateway já oferece o que a observabilidade (passo 6) precisa: verificação de saúde e identificação de cada
   requisição.

## Atores e cenários

- **Cliente da oficina:** entra com o CPF e consulta as próprias OS e orçamentos.
- **Equipe da oficina (`ADMIN`, `MANAGER`, `TECHNICIAN`):** entra com usuário e senha e opera o sistema.
- **Gateway externo de orçamentos:** envia decisões e atualizações de status assinadas com HMAC (ADR-007).
- **Monitor de disponibilidade:** consulta periodicamente a saúde da aplicação, sem credencial.
- **Pessoa desenvolvedora:** promove versões, acompanha o deploy e investiga falhas.
- **Pessoa não autorizada:** tenta alcançar a aplicação por fora do Gateway ou usar a senha publicada.

Cenários ponta a ponta:

1. **Cliente.** O cliente obtém o token com o CPF e consulta o status da própria OS no mesmo endereço. A OS de outro
   cliente continua respondendo `404`.
2. **Equipe.** Um gerente entra com usuário e senha e abre uma OS pelo endereço do Gateway.
3. **Sistema externo.** Uma decisão de orçamento com assinatura válida é aceita pelo Gateway. Com assinatura inválida,
   é recusada como antes.
4. **Acesso direto.** Da internet, não há endereço que leve à aplicação sem passar pelo Gateway.
5. **Senha publicada.** Uma tentativa de login como `admin` com a senha do repositório recebe `401`. A senha definida
   para o ambiente funciona.
6. **Saúde.** O monitor chama `GET /health` e recebe sucesso quando a aplicação está pronta, ou erro quando ela, ou o
   banco de que depende, não está.
7. **Aplicação fora do ar.** Com a aplicação parada, o Gateway responde com erro de servidor em tempo limitado. O login
   por CPF, que não depende dela, continua respondendo.
8. **Investigação.** Uma chamada falha. A pessoa desenvolvedora usa o identificador devolvido na resposta para achar
   essa chamada nos registros do Gateway.
9. **Promoção.** O merge na `main`, com o lab ligado e a infraestrutura criada, implanta a versão e executa o smoke
   test sem ação manual.
10. **Promoção com o lab desligado.** O deploy falha no início, com uma mensagem que explica a causa, e nada muda.
11. **Novo deploy.** Implantar de novo no mesmo ambiente mantém a senha do `admin` definida e não causa erro.
12. **Fim da sessão.** A destruição do ambiente continua possível pela pipeline e não deixa recursos cobrando crédito.

## Regras de negócio

### Entrada única

- O Gateway publica somente: `POST /auth/customer` (já existente), as rotas em `/api/` e `GET /health`.
- Qualquer outro caminho responde `404` no Gateway e não chega à aplicação. Isso inclui `/actuator/**`, `/swagger-ui/**`
  e `/v3/api-docs`.
- A aplicação não tem endereço público. A lista de IPs liberados deixa de existir, inclusive a liberação temporária do
  IP da pipeline.
- O tráfego entre o usuário e o Gateway usa HTTPS.

### Contrato da API

- Caminhos, métodos, corpos, códigos de resposta e regras de autorização de `/api/**` não mudam. Só muda o endereço
  base.
- O Gateway repassa a credencial sem alterar. A aplicação continua responsável por validar tokens e assinaturas HMAC.
- `GET /health` não exige credencial e informa só se a aplicação está pronta. A resposta não traz detalhes de banco,
  versão ou componentes.
- Falhas e limites do próprio Gateway (`404`, `429`, `5xx`) não seguem o formato `ErrorResponse` da aplicação. Essa
  diferença fica documentada.

### Conta `admin`

- No ambiente AWS, a senha do `admin` vem de um segredo da pipeline. Ela nunca é versionada nem aparece em logs.
- A troca termina antes de a aplicação poder ser alcançada pelo Gateway. Não há intervalo em que a senha publicada
  funcione pela internet.
- Sem o segredo, ou com ele igual à senha publicada, o deploy falha antes de alterar o ambiente.
- Repetir o deploy é seguro. Se o segredo mudar, a nova senha passa a valer no deploy seguinte.
- A migration existente não é alterada. No ambiente local, a senha de demonstração continua como está.

### Limite de requisições

- O limite do login por CPF não fica mais permissivo do que é hoje.
- O login da equipe (`POST /api/auth/login`) tem limite próprio, contra tentativa e erro de senha.
- As demais rotas têm um limite compatível com o uso normal e com a demonstração. O uso de uma rota não consome o
  limite dos logins.
- Acima do limite, a resposta é `429`.

### Identificação e registros

- Cada requisição recebe do Gateway um identificador único, devolvido na resposta e repassado à aplicação.
- Um identificador enviado por quem chama não substitui o do Gateway.
- O Gateway registra, por requisição a uma rota publicada: identificador, horário, método, rota, código de resposta e
  duração. Chamadas a caminhos não publicados recebem `404` e podem não ser registradas (limitação observada no lab).
- Os registros não contêm credencial, corpo, CPF nem parâmetros da URL. A busca de cliente recebe o CPF/CNPJ em
  `?document=`, por isso os parâmetros ficam fora.
- Os registros têm prazo de retenção definido.

### Deploy da aplicação

- O push na `main` implanta automaticamente. Na `dev`, o deploy continua manual.
- A versão implantada é a do commit promovido e só é implantada se passou pelos testes.
- O smoke test usa o endereço do Gateway e confirma: saúde, login do `admin` com a senha do ambiente, uma consulta
  autenticada e a recusa da senha publicada.
- Um smoke test com falha deixa a execução vermelha.
- A destruição respeita a ordem já existente e cobre os recursos criados por esta feature.

## Fora de escopo

- Validação do token no Gateway (Lambda Authorizer ou RS256 + JWKS), registrada como evolução na RFC-004.
- Conta New Relic, agente, monitor, alertas, dashboards e logs estruturados da aplicação (passo 6). Aqui a aplicação só
  recebe o identificador; registrá-lo nos logs dela é do passo 6.
- Domínio próprio, WAF e limite por IP.
- Publicação da Swagger UI no ambiente AWS. Ela continua disponível localmente, e a collection Postman documenta o uso
  pelo Gateway.
- Endpoint ou tela para usuários trocarem a própria senha.
- Ambiente de produção separado (RFC-003) e rollback automático.
- Mudanças em domínio, regras de autorização ou tabelas.

## Critérios de aceite

### Entrada única

- [ ] O token obtido em `POST /auth/customer` consulta a própria OS em `/api/**` no mesmo endereço HTTPS.
- [ ] Um usuário da equipe entra e consulta OS pelo Gateway.
- [ ] Uma chamada HMAC válida é aceita pelo Gateway, e uma inválida é recusada.
- [ ] Chamada sem token em rota protegida responde `401`, e com papel insuficiente responde `403`, ambas vindas da app.
- [ ] `/actuator/health`, `/swagger-ui/index.html`, `/v3/api-docs` e um caminho inexistente respondem `404`.
- [ ] A conta AWS não tem load balancer público da aplicação.

### Conta `admin`

- [ ] O login com a senha publicada responde `401` pelo Gateway, e com a senha do ambiente responde `200`.
- [ ] O deploy sem o segredo, ou com a senha publicada nele, falha antes de alterar o ambiente.
- [ ] Um segundo deploy no mesmo ambiente termina verde, com a mesma senha válida.
- [ ] A senha publicada continua funcionando no ambiente local, e os testes existentes passam.

### Saúde, limites e registros

- [ ] `GET /health` responde sucesso com a aplicação pronta e erro com ela indisponível, sem detalhes internos.
- [ ] Com a aplicação parada, `/api/**` responde `5xx` em até 30 segundos, e o login por CPF continua respondendo.
- [ ] Tentativas em excesso nos logins recebem `429`, e as demais rotas continuam respondendo.
- [ ] O identificador da resposta localiza a chamada nos registros do Gateway e chega à aplicação.
- [ ] Um identificador forjado por quem chama não substitui o do Gateway.
- [ ] Os registros de uma busca por `?document=` não contêm o documento nem o token.

### Deploy e documentação

- [ ] O merge na `main`, com o ambiente pronto, implanta o commit promovido e passa no smoke test sem ação manual.
- [ ] Com as credenciais vencidas, o deploy falha no início com uma mensagem clara.
- [ ] A destruição pela pipeline não deixa NLB, VPC Link ou outro recurso do projeto cobrando.
- [ ] Nenhum log público mostra senha, token, número da conta ou IP pessoal.
- [ ] A collection Postman, `docs/api/manual-testing.md`, `docs/setup/aws-academy.md`, `docs/operations/ci-cd.md` e os
      READMEs afetados usam o endereço do Gateway e explicam a senha do ambiente.
- [ ] A `TD-003` registra que a senha publicada deixou de valer no ambiente AWS.

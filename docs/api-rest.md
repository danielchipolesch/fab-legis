# API REST

Documentação interativa completa em **`/swagger-ui.html`**. Todas as rotas abaixo (exceto os endpoints de autenticação) exigem `Authorization: Bearer <token>`; as que alteram posse/situação também passam por `@PreAuthorize` (ver [Autenticação e Colaboração](autenticacao.md)). Resumo dos endpoints:

## Autenticação — Authorization Server *(raiz do backend, não sob `/v1`, público)*

Endpoints padrão do Spring Authorization Server (`AuthorizationServerConfig`), não específicos deste domínio — ver [Autenticação e Colaboração](autenticacao.md) para o fluxo completo (Authorization Code + PKCE).

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/oauth2/authorize` | Início do fluxo de autorização (navegação de página, não fetch) |
| `GET`/`POST` | `/login` | Formulário de login (submetido pela `LoginPage.vue` via POST HTML tradicional) |
| `POST` | `/oauth2/token` | Troca o `code` (+ `code_verifier`) por um access token |
| `GET` | `/oauth2/jwks` | Chaves públicas RSA para validação do token (backend e `collab` usam) |
| `GET` | `/.well-known/openid-configuration` | Metadata OIDC do Authorization Server |
| `GET`/`POST` | `/logout` | Encerra a sessão de login (navegação de página, não fetch — ver nota de `SameSite` em autenticacao.md) |

## Documentos — `/v1/documentos`

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/` | Cria documento já com a estrutura inicial da espécie. Ato normativo: exige `idAssuntoBasico` (calcula o número secundário) e nasce com os [capítulos padronizados da NSCA 5-3](dominio.md#capítulos-padronizados-nsca-5-3). [NPA](dominio.md#npa--norma-padrão-de-ação): exige `identificacao` (texto livre), não usa assunto básico e nasce com a estrutura do Anexo XII |
| `POST` | `/{id}/clonar` | Clona o documento em novo `RASCUNHO` |
| `POST` | `/{id}/substituir` | **NPA publicada** e sem etapa em curso (`ELB`; OM habilitada, se a espécie pedir): cria a NPA nova em `RASCUNHO`, ligada à substituída. Espécie convencional, NPA não publicada, em revogação ou revogada, ou já com substituta → 4xx. Ver [Substituir](dominio.md#substituir) |
| `GET` | `/{id}/substituicao` | Os dois lados da ligação: `{ substitui, substituidoPor }` (cada um `{ id, identificacao, titulo, situacaoLocal, situacaoBca }` ou `null`) |
| `GET` | `/{id}` | Obtém documento com anexo textual + links HATEOAS — inclui `numeracao` (capítulo/seção/subseção/artigo já calculados pelo servidor, ver [Modelo de Domínio](dominio.md#numeração-automática-conforme-a-técnica-legislativa)) |
| `GET` | `/{id}/etapa` | Só os dados do documento (etapa, datas, quem aprova, versão), **sem a árvore de elementos** — cerca de 1 KB, contra ~137 KB do `GET /{id}` num documento de 328 elementos. É o que o aviso ao vivo de mudança de etapa lê. Leitura aberta e **sem** registro de auditoria de visualização |
| `GET` | `/obter-todos` | Lista paginada (DTO enxuto, sem os itens da árvore); filtros `aba`, `busca`, `tipoDeEspecie` (o módulo: `CONVENCIONAL` ou `COMUNICACAO_OFICIAL_PADRONIZADA`), `especieSigla`, `situacaoBca`, `situacaoLocal`. Cada item traz `situacaoBca` e `situacaoLocal`. `GET /resumo` devolve as contagens `porAba`, `porSituacaoBca` e `porSituacaoLocal` |
| `GET` | `/filtrar` | Filtra por espécie normativa e assunto básico |
| `GET` | `/busca?q=&page=&size=` | Busca full-text no **conteúdo** dos dispositivos (`tsvector`/PostgreSQL, ver [Funcionalidades](funcionalidades.md#busca-textual)) — resultado paginado por dispositivo (não por documento), com trecho destacado |
| `PUT` | `/{id}` | Atualiza metadados (autores em Rascunho e Em alteração; quem aprova, na Minuta). `identificacao` (o código do documento) só é aceita numa NPA e em Rascunho; nas convencionais um valor diferente do atual é recusado |
| `PATCH` | `/{id}/status` | Muda a **Situação Local** (corpo: `situacaoLocal` (sem exigir pessoa: "enviar para aprovação" e "aprovar" valem para qualquer aprovador da OM e qualquer publicador); `aprovadorSugeridoId`, opcional, só ao enviar para aprovação ou pedir a revogação — um Aprovador da OM do documento a quem se **sugere** a decisão (aviso e destaque na fila; não restringe quem pode decidir; `400` se não for Aprovador ativo da OM); `SEM_ETAPA` = concluir a etapa em curso; `justificativa`, obrigatória só ao **arquivar**, `MINUTA → ARQUIVADO`). Transição validada e autorizada por papel; publicar/revogar registram Portaria+BCA (a parte preliminar só na 1ª publicação) — ou, numa NPA, só `numeroBoletimInterno` + `dataBoletimInterno` e são os únicos a mudar a Situação BCA — ver [Ciclo de Vida](ciclo-de-vida.md) |
| `GET` | `/{id}/pdf?versao=` | `/{id}/html?versao=` | PDF/HTML do documento. `versao=VIGENTE` (a da Situação BCA, armazenada) ou `TRAMITACAO` (a da etapa local em curso); sem o parâmetro, a em tramitação se houver, senão a vigente. `404` se a versão pedida não existe |
| `PATCH` | `/{id}/secoes` | Salva a árvore de seções por *diff* contra o que já está persistido (checagem de versão) — nunca reescreve `conteudo` de elemento existente, criado/atualizado/excluído propagam via SSE (`event: estrutura`); resposta é `{ itens, numeracao }`, em que `itens` é só o **esqueleto de ids** (`{ id, children }`, na ordem de irmãos que o cliente enviou — ele casa por posição os ids reais dos elementos novos) e `numeracao` a numeração recalculada; o conteúdo que o cliente acabou de mandar não volta |
| `PATCH` | `/{id}/elementos/{elementoId}/conteudo` | Grava só o `conteudo` de um elemento — usado pelo serviço `collab` a cada persistência da edição colaborativa |
| `GET` | `/{id}/pode-editar` | 204 se o usuário autenticado pode editar o documento, 403 caso contrário — usado pelo `collab` para autorizar a conexão a uma sala |
| `PUT` | `/{idDocumento}/adicionar-item-anexo-parte-textual` | Adiciona item à parte normativa |
| `GET` | `/{id}/numeracao` | Numeração calculada da parte normativa |
| `GET` | `/{id}/pdf` | Gera o PDF oficial do documento sob demanda (Apache FOP) |
| `GET` | `/{id}/html` | Gera o HTML oficial do documento sob demanda (regras da NSCA 5-3 para a versão eletrônica — ver [Exportação HTML](exportacao-pdf.md#exportação-html)) |
| `GET` | `/{id}/portarias` | Lista todas as portarias registradas do documento (edição, alterações numeradas, revogação) |
| `POST` | `/{id}/portaria-pdf` | Sobe o PDF da portaria (multipart `arquivo`) antes de confirmar a publicação/revogação; só devolve a URL, não grava nada no documento. Só um **publicador da espécie** (o Publicador do BCA, no CENDOC, nas convencionais; a NPA não tem portaria), com o documento em `EM_PUBLICACAO` ou `EM_REVOGACAO` (`403` nas demais situações) — ver [Autenticação](autenticacao.md) |
| `DELETE` | `/{id}` | Remove o documento e seus itens em cascata (somente Rascunho, por um autor: um documento que já foi para aprovação só se exclui depois de a autoridade devolvê-lo aos autores) |
| `GET`/`POST` | `/{id}/compartilhamentos` | Lista os autores ou atribui a autoria a outra pessoa (por CPF) — qualquer **autor** ou o **Administrador da OM do documento** (que pode atribuí-la a si mesmo). Autores são todos iguais |
| `DELETE` | `/{id}/compartilhamentos/{usuarioId}` | **Desvincula** um autor: o **Administrador da OM do documento** desvincula qualquer autor; o próprio autor **se desvincula**, mas só depois de sair da OM do documento. `400` se for o único autor (o documento nunca fica sem autor). O Administrador Geral não age aqui |
| `GET` | `/{id}/aprovadores` | Aprovadores ativos da OM do documento — de onde quem envia para aprovação escolhe a quem **sugerir** a decisão (`aprovadorSugeridoId` do `PATCH /{id}/status`; só um aviso e um destaque na fila, não restringe) |
| `GET` | `/{id}/presenca/stream` | Conexão SSE: quem mais está editando este documento agora (`event: presenca`) e mudanças estruturais da árvore em tempo real (`event: estrutura`) |

**Formato das respostas de documento:** campo **nulo ou vazio não vai no JSON** (nas respostas de documento e de elemento) — o frontend lê cada campo com valor padrão (`api/documentos.js`); um campo ausente significa "sem valor". O elemento da árvore não traz `fullTextContent`, `createdAt` nem `updatedAt` (o texto de busca é calculado e guardado no servidor ao gravar o conteúdo). Os elementos do documento são lidos **numa consulta só** e a árvore é montada em memória (`DocumentoParteNormativaService.getItensNormativosByDocumento`) — antes era uma consulta por elemento. Pesos medidos em [Testes](testes.md#peso-das-chamadas-o-que-cada-tela-puxa-do-backend).

## Emendas — `/v1/documentos` (ciclo de alteração)

| Método | Rota | Descrição |
|---|---|---|
| `PATCH` | `/{docId}/emendar/{secao}/{elementoId}` | Aplica `ALTERAR` \| `REVOGAR` \| `DESFAZER` a um elemento (documento deve estar `EM_ALTERACAO`) |
| `POST` | `/{docId}/emendar/{secao}` | Inclui um novo elemento por emenda |
| `PATCH` | `/{docId}/emendar/{secao}/{elementoId}/reordenar` | Reordena um artigo incluído por emenda entre outros artigos incluídos ainda não publicados |
| `GET` | `/{id}/historico` | Histórico de transições de status do documento |
| `GET` | `/{id}/mapa-alteracao` | Quadro de Justificativas por ciclo (elemento atual + todos os já publicados) |
| `POST` | `/{id}/mapa-alteracao/pdf` | Exporta o quadro de um ciclo em PDF (A4 paisagem) |
| `GET` | `/com-historico-emenda` | IDs de documentos com pelo menos uma emenda registrada — usado para habilitar "Comparar versões" na home |

## NPA — `/v1/documentos/{id}/npa`

Campos do cabeçalho e do fecho que só a [NPA](dominio.md#npa--norma-padrão-de-ação) tem. Documento de outra espécie responde `404`.

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/` | Setor emissor, local do fecho, blocos de assinatura escritos (`rotulo` + `linhas`, texto livre) e, só na resposta, `elaboradoPor` (os autores) e `aprovadoPor` (quem aprovou; vazio antes da aprovação) — qualquer usuário autenticado |
| `PUT` | `/` | Grava esses campos (só quem pode editar; recusado depois que a NPA é publicada, e se um bloco usar o rótulo "Elaborado por" ou "Aprovado por", que são automáticos) |

## Painel — `/v1/painel`

Os quatro cards do hub, de qualquer módulo; qualquer usuário autenticado. Devolvem `Page` do mesmo DTO da listagem (`page`, `size`, padrão 5), mais recentemente mexidos primeiro.

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/minhas-em-tramitacao` | Meus documentos (de que sou autor) em etapa de trabalho |
| `GET` | `/aguardando-acao` | O que espera a minha decisão: como aprovador, o que está em aprovação (`MINUTA`, `ANALISE_REVOGACAO`) **na minha OM**; como publicador, o que está em publicação (`EM_PUBLICACAO`, `EM_REVOGACAO`) e ele publica: o Publicador do BCA, as convencionais de qualquer OM; o Publicador do Boletim Interno, as NPAs da **própria OM** |
| `GET` | `/em-tramitacao-de-outros` | Documentos em etapa de trabalho, de qualquer OM, dos quais não sou autor (só visualização) |
| `GET` | `/publicados-e-revogados` | `PUBLICADO` e `REVOGADO` sem tramitação (`SEM_ETAPA`), de todas as OMs |

## Anexos — `/v1/documentos/{documentoId}/anexos`

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/` | Lista os anexos do documento |
| `POST` | `/` | Envia uma imagem (multipart: `titulo`, `arquivo` e, opcional, `orientacao` = `RETRATO` ou `PAISAGEM`) como anexo. Sem `orientacao`, o servidor a sugere pela proporção da imagem (mais larga que alta = paisagem); valor inválido responde 400. A resposta (e `GET /`) traz `id`, `titulo`, `urlImagem`, `ordem` e `orientacao` |
| `DELETE` | `/{anexoId}` | Remove um anexo |

**Acesso:** `GET` é visualização, livre para qualquer usuário autenticado. `POST` e `DELETE` seguem a mesma regra de editar o documento (parte normativa, metadados): só um autor com papel Editor — ou quem aprova, na `MINUTA` — (`@documentoAcessoService.podeEditar`, `403` caso contrário), e só com o documento em `RASCUNHO`, `MINUTA` ou `EM_ALTERACAO` (`403` com "Os anexos só podem ser alterados enquanto o documento está em edição…" nas demais etapas). Ver [Ciclo de Vida](ciclo-de-vida.md).

## Espécies normativas — `/v1/especie-normativa`

`POST` · `GET /{id}` · `GET /obter-todos` · `PUT /{id}` · `DELETE /{id}`

`GET /obter-todos` é lista de referência: `Cache-Control: private, max-age=300` (5 minutos sem perguntar ao servidor) e **ETag** — passado o prazo, o navegador revalida e o servidor responde `304` sem corpo se nada mudou (`ReferenciasEtagConfig`; vale também para os assuntos básicos e para `GET /v1/organizacoes-militares`).

## Assuntos básicos — `/v1/assunto-basico`

`POST` · `GET /{id}` · `GET /obter-por-codigo-assunto-basico/{code}` · `GET /obter-todos` · `PUT /{id}` · `DELETE /{id}`

## Imagens — `/v1/imagens`

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/upload` | Envia imagem (multipart, máx. 10 MB) para o armazenamento de objetos e devolve a URL "canônica" do objeto |
| `POST` | `/urls-assinadas` | Troca uma lista de URLs canônicas por URLs assinadas (S3 pre-signed, válidas por 1h) — necessário porque o bucket é privado |

O `ImagemService` cria o bucket sob demanda na primeira execução; o bucket é **privado** (sem política de leitura pública) — a URL devolvida no upload não é diretamente acessível pelo navegador, só serve como referência estável a ser resolvida via `/urls-assinadas` no momento de exibir a imagem/PDF. Ver [Arquitetura](arquitetura.md#visão-geral-dos-serviços).

## Usuários — `/v1/usuarios` *(Admin)*

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/` · `/{id}` | Lista ou obtém um usuário (no escopo de quem pergunta). Cada um traz `motivoDaRevisao` (`NENHUM`, `TROCA_DE_OM`, `REVISAO_VENCIDA`, `CONTA_DORMENTE`) e `revisavel` — se quem pergunta é quem confere o acesso dele **e a revisão está pendente** — e as datas da última revisão e do último acesso |
| `POST` | `/` | Cria usuário (CPF, senha, OM, papéis) |
| `PUT` | `/{id}` | Atualiza nome, OM, papéis e situação (ativo/inativo) |
| `PATCH` | `/{id}/senha` | Redefine a senha de um usuário |

Sem exclusão definitiva — usuários são autores de documento (FK sem `ON DELETE`), então o ciclo de vida é ativar/desativar, nunca apagar.

Duas rotas sob `/v1/usuarios` sobrescrevem a restrição de Admin da classe (`isAuthenticated()`) — alimentam os seletores de pessoa por nome (CPF é dado pessoal, quase nunca sabido de cor, ver [Autenticação e Colaboração](papeis-e-permissoes.md#papéis-e-posse-de-documento)):

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/buscar?q=` | Candidatos a autor — **sem** filtro de OM/papel (a autoria não é restrita a isso); exige 2+ caracteres |

## Organizações militares — `/v1/organizacoes-militares`

`GET /` — lista simples, usada para popular o seletor de OM nas telas de usuários e de distintivos (inclui `urlDistintivo`).

| Método | Rota | Papel | Descrição |
|---|---|---|---|
| `PUT` | `/{id}/distintivo` | Admin | Envia/troca o DOM da OM (multipart, campo `arquivo`; PNG ou JPEG, até 1 MB; outro formato ou tamanho → 406) |
| `DELETE` | `/{id}/distintivo` | Admin | Remove o DOM da OM |

## Habilitação de documentos — `/v1/habilitacao-de-documentos`

Quais espécies convencionais cada OM pode **criar** ([regra](papeis-e-permissoes.md#habilitação-de-documentos)).

| Método | Caminho | Quem | O que faz |
|---|---|---|---|
| `GET` | `/` | Admin | Cada OM com os ids das espécies habilitadas |
| `PUT` | `/{omId}` | Admin | Substitui as habilitações da OM pela lista `{ "especieIds": [...] }` (vazia = nenhuma). Espécie que não depende de habilitação (NPA) → 406; OM ou espécie inexistente → 404 |
| `PUT` | `/por-especie/{especieId}` | Admin | A visão por espécie (a da tela): substitui as OMs habilitadas a criar a espécie pela lista `{ "omIds": [...] }` (vazia = nenhuma). Mesmos erros do `PUT /{omId}` |
| `GET` | `/minhas` | autenticado | As espécies que a OM de quem pergunta pode criar (as que não dependem de habilitação, mais as habilitadas) |

Criar (`POST /v1/documentos`) ou clonar (`POST /v1/documentos/{id}/clonar`) sem habilitação responde **403**.



## Painel Gerencial — `/v1/painel-gerencial`

`GET /` — os indicadores do [Painel Gerencial](funcionalidades.md#painel-gerencial). Só os papéis **Painel Gerencial da OM** (`PNL_OM`) e **Painel Gerencial Geral** (`PNL_GER`). Parâmetros opcionais: `visao` (`GERAL` ou `OM`; só quem tem os dois papéis — o CENDOC — escolhe, e o padrão é a geral; quem tem um só tem a visão dele, e pedir a outra responde `403`), `omId`, `especieId`, `tipoDeEspecie` (`CONVENCIONAL` ou `COMUNICACAO_OFICIAL_PADRONIZADA`, o módulo), `dataInicio` e `dataFim` (`AAAA-MM-DD`; sem datas, os últimos 365 dias; início depois do fim → `406`).

A OM é decidida no servidor: na visão geral usa-se `omId` (ausente = todas as OMs); na visão da OM sempre se vê a própria — mandar `omId` de outra OM responde `403`. As NPAs são de uso interno de cada OM: o Painel Gerencial Geral **nunca as conta** (pedir `tipoDeEspecie=COMUNICACAO_OFICIAL_PADRONIZADA` responde `403`), e o da OM conta as da própria OM e pode filtrar por módulo. A resposta traz `escopo` (a `visao` aplicada, a OM usada, se quem pergunta pode trocar de OM — `podeFiltrarPorOm` — ou de módulo — `podeFiltrarPorTipo` — e o `tipoDeEspecie` pedido), `totais`, `porEspecie`, `porMes`, `situacaoAtual`, `tempos` (mediana e p90 de cada etapa, em dias), `filas`, `gargalos` e `porOm`.

## Auditoria — `/v1/auditoria` *(Auditor)*

`GET /` — trilha paginada e filtrável por documento, usuário, ação e período. Requer o papel Auditor especificamente (Admin não tem acesso automático — ver [Autenticação e Colaboração](autenticacao.md)).

`GET /acessos` — a trilha dos **acessos** (criação de usuário, concessão/retirada de papel, ativação, troca de OM, redefinição de senha — [Auditoria de acessos](autenticacao.md#auditoria-de-acessos)), filtrável por `cpf` do usuário afetado, `acao` e período; mesmo papel Auditor.

## Revisão de acessos — `/v1/revisao-de-acessos` *(Admin)*

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/{usuarioId}` | Devolve o usuário atualizado. Resultado da revisão `{ "papeis": [...] }`: os papéis que a pessoa **mantém** (os elevados ausentes são retirados; incluir um papel que ela não tem → 406). Quem não a revisa, a si mesmo, ou um acesso que está em dia (sem pendência) → 403. Grava a data e registra a revisão na auditoria de acessos |

Ver [Revisão periódica de acessos](autenticacao.md#revisão-periódica-de-acessos).

## Notificações — `/v1/notificacoes`

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/stream` | Conexão SSE do usuário autenticado: notificações ao vivo (`event: notificacao`) e os avisos de que algo mudou, sem o dado — o cliente lê de novo na API: `event: documento` (`{id, situacaoLocal, situacaoBca}`; documento criado, de nova etapa ou excluído, vai a todos os conectados), `event: acesso` (`{ativo}`; só para a pessoa cujo papel, OM ou ativação mudou) e `event: habilitacao` (a habilitação da OM mudou; o cliente recarrega `GET /habilitacao-de-documentos/minhas`). Ver [Autenticação](autenticacao.md#notificações-e-auditoria) |
| `GET` | `/nao-lidas` · `/` | Notificações não lidas, ou histórico completo paginado |
| `PATCH` | `/{id}/lida` · `/lidas` | Marca uma notificação, ou todas, como lida |

## Erros

Todo erro da API é JSON no mesmo formato — `{ "timestamp", "status", "error", "message", "path" }` — e o `status` é o do HTTP. A tela mostra o `message`; só dois códigos têm tratamento próprio no frontend: **401** (sessão expirada → renova ou desloga) e **409** (conflito de edição → recarrega o documento). Quem trata é o `GlobalExceptionHandler`:

| Status | Quando | Origem |
|---|---|---|
| `400` | Corpo ilegível, campo inválido (a mensagem lista os campos), parâmetro ausente ou de tipo errado, página negativa, ordenação por propriedade que não existe, valor grande demais para o banco, **regra de negócio violada** (`RegraDeNegocioException`: ex. elemento revogado é permanente, justificativa obrigatória) | erro de quem pediu |
| `401` | Credenciais inválidas / sessão expirada | `CredenciaisInvalidasException`, Spring Security |
| `403` | Sem posse, ou documento em etapa que não aceita a operação | `AccessDeniedException` (`@PreAuthorize`), `StatusCannotBeUpdatedException`, `ResourceCannotBeUpdatedException` |
| `404` | Documento/elemento inexistente, ou rota que não existe | `ResourceNotFoundException`, rota desconhecida |
| `405` · `415` · `413` | Método HTTP, tipo de conteúdo ou tamanho de upload que a rota não aceita | Spring MVC, com o status que ele define |
| `406` | Validação de um valor de entrada pelo domínio (`InvalidInputException`: ex. identificação da NPA em branco, orientação de anexo inválida) | convenção histórica do projeto |
| `409` | Conflito: edição concorrente (`@Version`), valor duplicado ou referência inexistente no banco, nome já usado | `ConflitoEdicaoException`, `ObjectOptimisticLockingFailureException`, `DataIntegrityViolationException`, `ResourceAlreadyExistsException` |
| `500` | **Falha do servidor**: bug ou infraestrutura (inclui a falha de renderização do PDF). A mensagem é neutra, sem detalhe interno, e a pilha vai para o **log** com nível `ERROR` | qualquer exceção sem handler próprio |
| `503` | Todas as vagas de geração de PDF ocupadas (com `Retry-After`) | `SistemaOcupadoException` |

Antes, qualquer exceção sem handler próprio — inclusive os erros do próprio Spring (rota inexistente, tipo de conteúdo, upload grande) e bugs de verdade — saía como `400`, sem registro no log. Hoje só é 4xx o que de fato é erro de quem pediu; o resto é `500`, e aparece no log. Um cliente que desconecta no meio de uma resposta longa (SSE, PDF) não é erro: não há resposta nem log de erro.

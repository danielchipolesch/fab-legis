# Testes e qualidade

Como testar e analisar o sistema. A instalação (desenvolvimento e produção) e as variáveis de ambiente ficam no `README.md` da raiz do repositório.


## Backend

Os testes unitários do backend (JUnit 5 + Mockito, sem Spring e sem banco) cobrem as regras de negócio — a **numeração** (`NumeracaoServiceTest`), as **transições de situação** (`DocumentoStatusServiceTest`, que segue o diagrama de [Ciclo de Vida](ciclo-de-vida.md)), as **regras de acesso**, o **ciclo de emenda** (`EmendaServiceCicloTest`, `EmendaServiceConsolidacaoTest`, `EmendaServicePendentesTest`), a renderização de tabelas, o cache de PDF/HTML e as regras da NPA. Ficam em `backend/src/test/java`, no mesmo pacote da classe testada. Regra do projeto: mudou uma regra de negócio, o teste muda junto (ver `CLAUDE.md`).

Não é preciso ter JDK nem Maven instalados — o comando abaixo roda tudo num container descartável (a primeira execução baixa as dependências para o volume `fab-legis-m2-cache`; as seguintes são rápidas):

```bash
# Linux / macOS / CI
docker run --rm -v "$(pwd)/backend:/app" -v fab-legis-m2-cache:/root/.m2 -w /app \
  eclipse-temurin:25-jdk-alpine sh -c "apk add --no-cache maven >/dev/null && mvn -B test"

# Windows (Git Bash)
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W)/backend:/app" -v fab-legis-m2-cache:/root/.m2 -w /app \
  eclipse-temurin:25-jdk-alpine sh -c "apk add --no-cache maven >/dev/null && mvn -B test"
```

Com JDK e Maven locais, basta `mvn test` dentro de `backend/`. Para rodar só uma classe: `mvn test -Dtest=NumeracaoServiceTest`.

`mvn test` roda **apenas os testes unitários**. Os **testes de integração** (`@Tag("integration")`) sobem o contexto inteiro do Spring sobre um **PostgreSQL de verdade num container (Testcontainers)** — migrations do Flyway, segurança por papel, validação e JPA, com MockMvc — e por isso **precisam de Docker**; ficam de fora do `mvn test` padrão. Para incluí-los: `mvn test -DexcludedGroups=nenhum`. Rodando o Maven num container (como acima), o container precisa falar com o Docker do host:

```bash
# Linux / macOS / CI (o socket do Docker; sem Ryuk, que não funciona de dentro de um container)
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_RYUK_DISABLED=true \
  --add-host=host.docker.internal:host-gateway -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -v "$(pwd)/backend:/app" -v fab-legis-m2-cache:/root/.m2 -w /app \
  eclipse-temurin:25-jdk-alpine sh -c "apk add --no-cache maven >/dev/null && mvn -B test -DexcludedGroups=nenhum"
```

No Windows (Git Bash) é o mesmo comando com `MSYS_NO_PATHCONV=1` e `$(pwd -W)`. Com JDK e Maven locais e o Docker em execução, basta `mvn test -DexcludedGroups=nenhum`. Hoje: `FabLegisApplicationTests` (o contexto sobe) `ControllersIntegracaoTest` (migrations, dados de referência, 401/403/404/400 e criar/ler um documento) e `SalvamentoDeSecoesIntegracaoTest` (o `PATCH /secoes`: a resposta traz os ids reais dos elementos novos e não o conteúdo, e o número de consultas do salvamento não cresce com o tamanho do documento — um teste unitário não pega isso, porque o defeito só aparece com o contexto de persistência real do open-in-view). O armazenamento de objetos é trocado por mocks nesses testes (`IntegracaoComPostgresBase`). Já o `StorageIntegrationTest` sobe um **SeaweedFS de verdade num container** (a mesma versão do `docker-compose.yml`: mudou uma, mude a outra) e exercita o `ImagemService` e o cache de PDF/HTML contra ele — upload e leitura de imagem, PDF e HTML (inclusive 20 MB), URL assinada (e adulterada), bucket privado, remoção e expiração do cache. Os testes unitários do armazenamento (`ImagemServiceTest`, `DocumentoRenderCacheServiceTest`, `StorageConfigTest`) usam mocks, ou um servidor HTTP de mentira dentro do próprio teste, e rodam no `mvn test` padrão.

## Frontend

Os testes do frontend usam **Vitest** (o runner de testes do ecossistema Vite/Vue — reaproveita a mesma configuração e o mesmo `@` de importação do app). Ficam ao lado do código (`frontend/src/utils/numbering.test.js`) e cobrem a numeração (`numbering.js`, que espelha o `NumeracaoService` do backend) e as regras do fluxo de situações que as telas decidem (`fluxoDocumento.js`: destinos de aprovar/devolver/publicar, versões, selo de revogado) e a árvore da parte normativa em edição (`stores/editor.test.js`: acrescentar, mover, promover/rebaixar, mover para outro agrupamento, reordenar incluídos e os eventos em tempo real). Com o Docker:

```bash
docker compose run --rm --build --no-deps frontend npm test
```

Sem Docker (com Node 22 local): `npm install` e `npm test` dentro de `frontend/`; `npm run test:watch` reexecuta a cada alteração.

Nenhum teste está desabilitado no momento. Quando um teste descrever uma regra documentada que o código ainda não cumpre, ele fica desabilitado (`@Disabled` no backend, `it.skip` no frontend) **com o motivo**, para o alvo não se perder — ver a regra no `CLAUDE.md`.

## Análise estática

Duas ferramentas, uma por lado — achar **bug**, não estilo (por isso não há Checkstyle nem Prettier configurados; ver `CLAUDE.md`):

- **Backend — [SpotBugs](https://spotbugs.github.io/)**: `mvn spotbugs:spotbugs` (dentro de `backend/`) gera o relatório em `target/spotbugsXml.xml`/`target/spotbugsHtml.html`. É o goal `spotbugs` (não `check`): **nunca falha o build**, mesmo com achados — não faz parte de `mvn test` nem tem `<executions>` no `pom.xml`, só roda quando chamado assim ou pelo CI.
- **Frontend — [ESLint](https://eslint.org/)** com o preset `flat/essential` do [`eslint-plugin-vue`](https://eslint.vuejs.org/) (a camada "evita erro real" — v-for sem `:key`, mutar prop direto, chave duplicada… — não a camada de estilo do plugin, que fica desligada de propósito): `npm run lint` dentro de `frontend/` (ou via Docker, mesmo padrão dos testes). Falha o build se achar algo — diferente do SpotBugs, porque já roda limpo.

Sem regra customizada em nenhuma das duas — é o primeiro passo deliberadamente mínimo; afinar limiar/filtro ou adicionar mais ferramentas (Checkstyle, PMD, cobertura) é uma decisão futura, feita uma de cada vez.

### SonarQube/SonarLint (opcional, sob demanda)

O projeto não depende do Sonar (não está no CI nem no `pom.xml`), mas dá para conferir os achados que o SonarLint do VS Code mostra com uma análise completa, num servidor descartável — o SonarLint só olha os arquivos abertos, então o total do editor é menor que o do projeto inteiro:

```bash
# servidor local (porta 9100, para não colidir com o armazenamento de objetos em 9000) e um token de análise
docker run -d --name sonar-tmp -p 9100:9000 -e SONAR_SEARCH_JAVAADDITIONALOPTS="-Dnode.store.allow_mmap=false" sonarqube:community
# backend (Java): dentro do container do Maven, com o token gerado em http://127.0.0.1:9100 (admin/admin no primeiro acesso)
mvn -B compile org.sonarsource.scanner.maven:sonar-maven-plugin:sonar -Dsonar.host.url=http://host.docker.internal:9100 -Dsonar.token=<token> -Dsonar.projectKey=fab-legis-backend
# frontend (JS/Vue) e collab: o scanner em container, na raiz do repositório
docker run --rm -v "$PWD:/usr/src" -e SONAR_HOST_URL=http://host.docker.internal:9100 -e SONAR_TOKEN=<token> sonarsource/sonar-scanner-cli -Dsonar.projectKey=fab-legis-frontend -Dsonar.sources=frontend/src,collab/server.js -Dsonar.exclusions="**/node_modules/**,**/*.test.js"
```

Achados que são **ruído deste projeto**, não defeito: `java:S1135` ("TODO") dispara em "todo/toda" — palavra comum em português nos comentários; `java:S120` (nome de pacote) contesta pacotes como `documentoDtos`, que seguem a convenção do projeto; `java:S4502`/`S5122` (CSRF desligado, CORS) são intencionais numa API sem sessão, autenticada por token Bearer (JWT); `javascript:S5332` (`http://`) são os endereços padrão da rede interna do Docker em `collab/server.js`, trocados por variáveis de ambiente em produção. Para silenciar o primeiro no editor, `"sonarlint.rules": {"java:S1135": {"level": "off"}}` nas configurações do VS Code.


## Integração contínua (GitHub Actions)

`.github/workflows/ci.yml` roda a cada `push` (qualquer branch) e a cada `pull_request` para `master` — três jobs independentes (backend, integração e frontend), cada um repetindo exatamente o que este documento já manda rodar manualmente: `mvn test` + SpotBugs (backend) e `npm run lint` + `npm test` + `npm run build` (frontend). Nenhum deploy — o workflow existe só para pegar cedo o que apareceu nesta mesma sessão (um commit com erro de compilação passando batido por a suíte não ter rodado até o fim).

## Lendo e editando esta documentação

A documentação técnica **não é publicada em lugar nenhum**: são arquivos Markdown na pasta `docs/`, lidos direto no repositório (no GitHub, ou no editor), a partir do [README](../README.md#documentação-técnica), que é o índice. Não há serviço, site gerado nem ferramenta para instalar. O GitHub renderiza as tabelas, os blocos de alerta (`> [!NOTE]`) e os diagramas Mermaid.

Ao editar, valem estas convenções (o que o GitHub entende, e nada além):

- links entre páginas são relativos, com a extensão (`[Arquitetura](arquitetura.md#estrutura-de-pastas)`); a âncora é o título em minúsculas, sem pontuação, com hífen no lugar de espaço — um título com travessão (` — `) gera dois hífens seguidos;
- avisos usam `> [!NOTE]` (ou `[!WARNING]`), nunca a sintaxe `!!!` do MkDocs; variantes em abas viram subtítulos;
- página nova entra na tabela do [README](../README.md#documentação-técnica) e em `CLAUDE.md`.

## Testes de carga e métricas

Os testes de carga dizem quanto o sistema aguenta e **onde ele satura primeiro**, medindo o que o mercado usa: vazão (requisições por segundo), latência em percentis (**p95** e **p99**, não a média), taxa de erros e a utilização dos recursos (CPU, memória, conexões do banco). Ficam em `tests/carga/` (backend, com [k6](https://k6.io)) e em `collab/teste-de-carga.mjs` (colaboração em tempo real). **Rode sempre contra um ambiente de teste, nunca contra produção**: eles criam documentos (com o título "Teste de carga…") e os apagam no fim.

Os dois rodam em contêineres, dentro da rede do Docker Compose (nada para instalar), falando direto com o backend. Troque `CPF` e `SENHA` pelos de um usuário que possa criar documentos (o administrador padrão, em desenvolvimento):

```bash
# Backend (k6). PERFIL: leve (10 usuários), medio (50) ou pico (100); DURACAO em segundos
MSYS_NO_PATHCONV=1 docker run --rm --network fab-legis_default -v "$(pwd -W)/tests/carga:/carga" \
  -e BASE_URL=http://backend:8081 -e CPF=<cpf> -e SENHA=<senha> -e PERFIL=medio -e DURACAO=60 \
  grafana/k6 run --quiet /carga/k6/api.js

# Collab: SALAS salas x CLIENTES por sala, todos digitando por DURACAO segundos
MSYS_NO_PATHCONV=1 docker run --rm --network fab-legis_default -v "$(pwd -W):/r" \
  -e CPF=<cpf> -e SENHA=<senha> -e SALAS=30 -e CLIENTES=4 -e DURACAO=30 node:22-alpine \
  sh -c "mkdir /t && cp -r /r/collab /r/tests /t/ && cd /t/collab && npm ci --silent && node teste-de-carga.mjs"
```

(O nome da rede, `fab-legis_default`, é o do projeto do Compose; em Linux use `$(pwd)` no lugar de `$(pwd -W)` e tire o `MSYS_NO_PATHCONV`.)

**O que o k6 exercita, ao mesmo tempo:** leitura (as telas do dia a dia: Área de Trabalho, listas, busca, abrir documento), gravação do conteúdo de um elemento (o que o collab faz a cada pausa de digitação), criação de documento (a numeração com trava), PDF em cache e PDF a gerar (o Apache FOP, o ponto que satura primeiro). As **metas** (`thresholds`) são as usuais de uma API interna: p95 < 500 ms na leitura, < 800 ms na gravação, < 1,5 s na criação, < 10 s na geração de PDF, e erros < 1%. O teste termina com falha se alguma não for cumprida. Um `503` na geração de PDF (o limite de gerações simultâneas esgotou a espera) é contado à parte (`pdf_ocupado_503`), porque é a condição que o sistema deve avisar, não um erro.

**O que o teste do collab mede:** quantas conexões abrem, o tempo de conexão, e a **latência de propagação** (da edição de um cliente até ela chegar aos outros da sala), com meta de **p95 < 100 ms**. Cada cliente tem o seu WebSocket, e as teclas vão para o parágrafo de verdade, de modo que o collab também grava no backend como em produção.

### Peso das chamadas (o que cada tela puxa do backend)

Medido em desenvolvimento (documento de 328 elementos; sem o gzip do Nginx, que reduz o JSON a cerca de 1/10 no caminho até o navegador, mas **não** no caminho Nginx → backend). Cada chamada autenticada toma **3 conexões do pool** (2 da autenticação, em `JwtToUsuarioAuthenticationConverter`, e 1 da própria operação — medido com 200 repetições; a consulta pública `/versao` já toma 2).

| Chamada | Antes | Depois | O que mudou |
|---|---|---|---|
| `PATCH /documentos/{id}/secoes` (salvar a estrutura) | 285 KB, 540 a 680 ms | **9,3 KB**, ~108 ms | devolve só o esqueleto de ids dos elementos (para o cliente casar os ids dos novos) e a numeração, não a árvore com o conteúdo que ele acabou de mandar. A maior parte do tempo (~340 ms) era a releitura da árvore logo após gravar: com o open-in-view os elementos gravados continuam no contexto de persistência e cada um disparava uma consulta pelos próprios filhos (328 no total). `getItensNormativosAposSalvar` esvazia o contexto antes de reler, e a releitura volta a ser uma consulta só |
| `GET /documentos/{id}` (abrir o documento) | 287 KB (9,6 KB em gzip), 170 ms | **137 KB**, ~82 ms | sem os campos nulos ou vazios, sem `fullTextContent`, `createdAt` e `updatedAt` (o frontend não os lê) e a árvore lida em **1 consulta** em vez de 1 por elemento. O conteúdo de cada elemento continua indo: a prévia, o visualizador, o diálogo de emenda e a comparação leem todos |
| `GET /documentos/{id}/etapa` (aviso ao vivo de etapa) | `GET /{id}` **duas vezes**, 574 KB | **0,5 KB**, ~13 ms | os dados do documento sem a árvore; o aviso de mudança de etapa lê só isto (o visualizador ainda relê o documento, pois lê o texto do cache) |
| `GET /documentos/{id}/numeracao` | 5 KB, 149 ms | 4 KB, ~66 ms | a árvore em 1 consulta e o documento lido uma vez só |
| `GET /documentos/{id}/pdf` | 113 KB, 350 ms gerando, 20 ms em cache | igual | gzip quase não ajuda (96 KB); fora do escopo desta rodada |
| `GET /documentos/{id}/html` | 91 KB, 145 ms gerando, 22 ms em cache | 89 KB, ~84 ms gerando, ~22 ms em cache | só o ganho da leitura da árvore em 1 consulta |
| `GET /assunto-basico/obter-todos?size=200` | 53 KB | 52 KB, mas **304 sem corpo** na revalidação | já tinha `Cache-Control: private, max-age=300` (5 min sem nem perguntar ao servidor); ganhou ETag para o que vem depois |
| `GET /organizacoes-militares` | 34 KB | 33 KB, mas **304 sem corpo** na revalidação | idem |
| `GET /documentos/obter-todos?size=50` | 27 KB | 14 KB | os campos nulos (datas de etapas que o documento não passou, portaria, BCA, aprovador…) não vão no JSON; o frontend lê todos com valor padrão |

Os 26 documentos da base de teste (1 de 328 elementos e 25 pequenos) foram apagados ao final. O que **não** foi feito: carregar o conteúdo de cada elemento sob demanda (o editor, a prévia e a comparação leem a árvore toda, então isso pede refazer essas telas), e a listagem ainda manda todas as colunas (o modal "Exibir detalhes" usa a maioria).

Repita a medição quando mudar o formato de uma resposta grande.

### Métricas para o Prometheus

- **Backend:** `/actuator/prometheus` (Spring Boot Actuator/Micrometer): `http_server_requests_seconds` (taxa, erros e p95/p99 por endpoint), `hikaricp_connections_*` (o pool do banco; `pending` > 0 é fila), `jvm_memory_*`, `jvm_gc_*` e `process_cpu_usage`. Fica na **porta de gerenciamento (8082)**, interna: não é publicada pelo Compose nem repassada pelo Nginx, e nela não se pede token (ver [Infraestrutura](infraestrutura.md#monitoramento-a-porta-de-gerenciamento)).
- **Collab:** um serviço Node separado, que **não** passa pelo backend nem pelo frontend, então tem o **seu próprio** `/metrics`, na porta interna `METRICS_PORT` (padrão `9464`, não publicada pelo Compose nem repassada pelo Nginx — só a rede interna a alcança). Traz as métricas padrão do Node (CPU, memória, atraso do *event loop*, GC) e as do que importa à colaboração: `collab_conexoes_abertas`, `collab_salas_abertas`, `collab_autenticacoes_total{resultado}`, `collab_persistencias_total{resultado}` e os tempos de `collab_persistencia_segundos` e `collab_carregamento_segundos`.

O Prometheus raspa os dois endereços, e os dois aparecem juntos no mesmo painel (Grafana):

```yaml
scrape_configs:
  - job_name: fab-legis-backend
    metrics_path: /actuator/prometheus
    static_configs: [{ targets: ['backend:8082'] }]
  - job_name: fab-legis-collab
    static_configs: [{ targets: ['collab:9464'] }]
```

**Sinais para olhar (método USE/RED):** p95 de `http_server_requests_seconds` acima de 500 ms; `hikaricp_connections_pending` acima de zero; CPU do backend acima de 70%; heap da JVM perto do limite do contêiner; no collab, atraso do *event loop* (`collab_node_eventloop_lag_p99_seconds`) acima de 100 ms e `collab_persistencias_total{resultado="erro"}` subindo.

**Pool de conexões esgotado (investigação):** com `hikaricp_connections_active` igual a `hikaricp_connections_max` e `hikaricp_connections_pending` acima de zero **por mais que alguns segundos**, o banco não é o problema (CPU e consultas do Postgres ficam ociosas): as conexões estão presas no backend. Em carga de pico o pool de 10 já chega a 10 de 10 com fila (e se recupera); numa execução isolada do teste misto (pico do k6 mais 240 conexões no collab) ele travou de vez, com 202 requisições esperando e erro em 87% delas, e não reproduziu depois. Para investigar, suba o backend com `DB_POOL_LEAK_DETECTION_MS=15000`: cada conexão presa por mais de 15 s vira um aviso `Apparent connection leak detected` no log, com a pilha de quem a pegou. Para ver os threads, `docker exec fab-legis-backend kill -3 1` imprime o *thread dump* no log do contêiner (o `/actuator/threaddump` não é exposto).

*Medido (máquina de desenvolvimento, carga e sistema na mesma máquina):* com o backend recém-iniciado (JVM fria), o pico do k6 junto com 240 conexões no collab encosta o pool em 10 de 10, com 130 a 190 requisições na fila, e o p95 passa das metas (1 a 2,5 s), sem erros e sem vazamento (o detector não registrou nada em 4 ciclos). **Aumentar o pool para 30 piorou** (p95 de 3 a 6 s): o limite real é a CPU do backend, e mais conexões simultâneas só disputam mais CPU. Não aumente `DB_POOL_MAX` por reflexo; antes, confira `process_cpu_usage`.

*Quem segura as conexões (`open-in-view` ligado, o padrão):* cada conexão fica emprestada em média só ~10 ms (`hikaricp_connections_usage_seconds`), então o `open-in-view` **não** as segura durante o PDF ou a espera pelo limitador. O problema é a quantidade: ~800 empréstimos por segundo para ~270 requisições por segundo (cerca de 3 por requisição, uma delas a consulta do usuário a cada chamada em `JwtToUsuarioAuthenticationConverter`), o que já enche um pool de 10. Desligar o `open-in-view` (`SPRING_JPA_OPEN_IN_VIEW=false`) **quebra** o sistema hoje (`LazyInitializationException` nas telas e no `setup` do k6): exigiria carregar as associações dentro de transações.

## Versionamento

O sistema segue [SemVer](https://semver.org/lang/pt-BR/) com [Conventional Commits](https://www.conventionalcommits.org/pt-br/) (`feat:`, `fix:`, `feat!:`…). Enquanto não entra em produção a versão é `0.x.y`: `feat` e mudança incompatível sobem o MINOR, `fix` sobe o PATCH; o `1.0.0` é a primeira versão em produção (commit com `Release-As: 1.0.0` no rodapé) e, a partir dela, mudança incompatível sobe o MAJOR e migrations já publicadas não são mais reescritas.

- **Fonte única:** `<version>` do `backend/pom.xml`. O `frontend/package.json` acompanha.
- **Automação:** o workflow `release.yml` (release-please, configurado em `release-please-config.json`) mantém na `master` um PR de release com a próxima versão e o `CHANGELOG.md`; mergeá-lo cria a tag `vX.Y.Z` e a release no GitHub.
- **Versão visível:** `GET /v1/versao` (público; `VersaoController`, lê o `build-info` gravado no empacotamento) e o rodapé da tela de login ("v0.1.0").

### Fluxo de branches e releases

Há **uma branch só, a `master`**, protegida: só recebe Pull Request de branches curtas, com o CI verde (`backend`, `integracao` e `frontend`). A `master` é o código mais recente já revisado e sempre em condição de ser lançado, mas **não é a produção**: produção é uma **tag**. Fluxo de uma mudança:

1. branch curta a partir da `master` → PR para a `master` → CI verde → merge;
2. o release-please acumula o que entrou num PR de release aberto (`release-please--branches--master` → `master`), que só altera a versão e o `CHANGELOG.md`;
3. quando se decide lançar, mergeia-se o PR de release: o robô cria a tag e a release, e **se implanta aquela tag** (primeiro em homologação, se houver, e depois em produção, sempre a mesma tag);
4. correção urgente com a `master` já adiantada: branch de manutenção a partir da tag em produção (`release/1.x`), corrige-se nela e lança-se `1.x.y`.

O PR de release é aberto pelo `GITHUB_TOKEN` e por isso o CI não roda nele; o administrador do repositório o mergeia contornando a exigência de checks.

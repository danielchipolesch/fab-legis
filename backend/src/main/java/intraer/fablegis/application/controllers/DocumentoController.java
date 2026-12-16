package intraer.fablegis.application.controllers;

import lombok.RequiredArgsConstructor;
import intraer.fablegis.application.dtos.documentoDtos.SubstituicaoDeDocumentoDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoFilaResponseDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoHistoricoResponseDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoRequestCreateDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoRequestUpdateDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoResponseComAnexoTextualDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoResponseSemAnexoTextualDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoResumoResponseDto;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoStatusRequestDto;
import intraer.fablegis.application.dtos.documentoDtos.PortariaPdfResponseDto;
import intraer.fablegis.application.dtos.documentoDtos.PortariaPublicacaoResponseDto;
import intraer.fablegis.application.dtos.emendaDtos.MapaAlteracaoItemResponseDto;
import intraer.fablegis.application.dtos.emendaDtos.MapaAlteracaoPdfRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ElementoConteudoRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ElementoConteudoResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemIdResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.NumeracaoElementoResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.SecoesSaveRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.SecoesSaveResponseDto;
import intraer.fablegis.application.dtos.usuarioDtos.CompartilharDocumentoRequestDto;
import intraer.fablegis.application.dtos.usuarioDtos.UsuarioBuscaResponseDto;
import intraer.fablegis.application.dtos.usuarioDtos.CompartilhamentoResponseDto;
import intraer.fablegis.domain.entities.auditoria.AcaoAuditoriaEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.Documento;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;
import intraer.fablegis.domain.entities.estruturaDocumento.SituacaoBcaEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.SituacaoLocalEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.VersaoDocumentoEnum;
import intraer.fablegis.domain.entities.usuario.Usuario;
import intraer.fablegis.domain.mappers.DocumentoMapper;
import intraer.fablegis.domain.services.DocumentoCompartilhamentoService;
import intraer.fablegis.domain.services.DocumentoHistoricoService;
import intraer.fablegis.domain.services.DocumentoHtmlService;
import intraer.fablegis.domain.services.DocumentoParteNormativaService;
import intraer.fablegis.domain.services.DocumentoPdfService;
import intraer.fablegis.domain.services.DocumentoPresencaService;
import intraer.fablegis.domain.regras.TipoDeEspecie;
import intraer.fablegis.domain.services.DocumentoService;
import intraer.fablegis.domain.services.DocumentoStatusService;
import intraer.fablegis.domain.services.EmendaService;
import intraer.fablegis.domain.services.ImagemService;
import intraer.fablegis.domain.services.LogAuditoriaService;
import intraer.fablegis.domain.services.MapaAlteracaoPdfService;
import intraer.fablegis.domain.services.PortariaPublicacaoService;
import intraer.fablegis.infrastructure.security.AutenticacaoUtil;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.Link;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping(value = "/v1/documentos", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Documento", description = "Gerenciamento de documentos normativos")
@RequiredArgsConstructor
public class DocumentoController {

    private static final String BASE = "/v1/documentos";

    private final DocumentoService documentoService;

    private final DocumentoStatusService documentoStatusService;

    private final DocumentoParteNormativaService documentoParteNormativaService;

    private final DocumentoHistoricoService documentoHistoricoService;

    private final DocumentoPdfService documentoPdfService;

    private final DocumentoHtmlService documentoHtmlService;

    private final EmendaService emendaService;

    private final MapaAlteracaoPdfService mapaAlteracaoPdfService;

    private final DocumentoCompartilhamentoService compartilhamentoService;

    private final DocumentoPresencaService presencaService;

    private final LogAuditoriaService logAuditoriaService;

    private final ImagemService imagemService;

    private final PortariaPublicacaoService portariaPublicacaoService;

    private EntityModel<DocumentoResponseSemAnexoTextualDto> toModel(DocumentoResponseSemAnexoTextualDto dto) {
        Long id = dto.idDocumento();
        return EntityModel.of(dto,
                Link.of(BASE + "/" + id).withSelfRel(),
                Link.of(BASE + "/obter-todos").withRel("documentos"),
                Link.of(BASE + "/" + id + "/status").withRel("status"),
                Link.of(BASE + "/" + id + "/clonar").withRel("clonar")
        );
    }

    // Criar (e clonar, que cria uma cópia nova) exige o papel EDIT -- ver PapelEnum.
    // Nenhuma outra regra de posse se aplica aqui (não há documento prévio do
    // usuário a checar), então a authority sozinha já basta.
    @PreAuthorize("hasRole('ELB')")
    @PostMapping
    public ResponseEntity<EntityModel<DocumentoResponseSemAnexoTextualDto>> post(
            @RequestBody @Valid DocumentoRequestCreateDto request) {
        DocumentoResponseSemAnexoTextualDto dto = documentoService.create(request);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.CRIOU, null);
        return ResponseEntity.status(HttpStatus.CREATED).body(toModel(dto));
    }

    @PreAuthorize("hasRole('ELB')")
    @PostMapping("{id}/clonar")
    public ResponseEntity<EntityModel<DocumentoResponseSemAnexoTextualDto>> clone(
            @PathVariable(value = "id") Long id) {
        DocumentoResponseSemAnexoTextualDto dto = documentoService.clone(id);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.CLONOU, "Clonado do documento " + id);
        return ResponseEntity.status(HttpStatus.CREATED).body(toModel(dto));
    }

    // "Substituir" (NPA publicada): cria a NPA nova, ligada à substituída. Criar um documento exige o papel EDIT (e a OM
    // habilitada, se a espécie pedir), como clonar.
    @PreAuthorize("hasRole('ELB')")
    @PostMapping("{id}/substituir")
    public ResponseEntity<EntityModel<DocumentoResponseSemAnexoTextualDto>> substituir(
            @PathVariable(value = "id") Long id) {
        DocumentoResponseSemAnexoTextualDto dto = documentoService.substituir(id);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.SUBSTITUIU, "Substitui o documento " + id);
        return ResponseEntity.status(HttpStatus.CREATED).body(toModel(dto));
    }

    // Os dois lados da ligação "Substituir" -- leitura livre, como a visualização do documento.
    @GetMapping("{id}/substituicao")
    public ResponseEntity<SubstituicaoDeDocumentoDto> substituicao(@PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(documentoService.substituicaoDe(id));
    }

    @GetMapping("{id}")
    public ResponseEntity<EntityModel<DocumentoResponseComAnexoTextualDto>> getById(
            @PathVariable(value = "id") Long id) {
        DocumentoResponseComAnexoTextualDto dto = documentoParteNormativaService.getDocumentoComAnexoTextualDtoById(id);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.VISUALIZOU, null);
        EntityModel<DocumentoResponseComAnexoTextualDto> model = EntityModel.of(dto,
                Link.of(BASE + "/" + id).withSelfRel(),
                Link.of(BASE + "/obter-todos").withRel("documentos"),
                Link.of(BASE + "/" + id + "/clonar").withRel("clonar"),
                Link.of(BASE + "/" + id + "/status").withRel("status")
        );
        return ResponseEntity.ok(model);
    }

    // Os dados do documento SEM a árvore de elementos (etapa, datas, quem aprova, versão...) -- cerca de 1 KB, contra os 287 KB do GET /{id}
    // num documento de 328 elementos. É o que o aviso ao vivo de mudança de etapa precisa para atualizar a tela aberta. Leitura aberta, como
    // a visualização, e sem registro de auditoria (não é uma visualização do conteúdo: o aviso dispara sozinho a cada mudança).
    @GetMapping("{id}/etapa")
    public ResponseEntity<DocumentoResponseSemAnexoTextualDto> getEtapa(@PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(documentoService.getById(id)));
    }

    @GetMapping("filtrar")
    public ResponseEntity<List<EntityModel<DocumentoResponseSemAnexoTextualDto>>> getByEspecieNormativaAndAssuntoBasico(
            @RequestParam(value = "especie-normativa") Long especieNormativaId,
            @RequestParam(value = "assunto-basico") Long assuntoBasicoId) {
        List<EntityModel<DocumentoResponseSemAnexoTextualDto>> models = documentoService
                .getByEspecieNormativaAndAssuntoBasico(especieNormativaId, assuntoBasicoId)
                .stream().map(this::toModel).toList();
        return ResponseEntity.ok(models);
    }

    // Paginação de verdade: até aqui, o frontend chamava isso uma vez com size=200 e
    // filtrava/paginava tudo no navegador (HomePage.vue) -- acima de 200 documentos no
    // acervo, o resto simplesmente nunca aparecia. Devolve Page<T> direto (sem
    // EntityModel por item, igual a AuditoriaController.filtrar) -- o frontend nunca leu
    // _links dos itens da listagem, só os campos planos do DTO, que o Jackson já
    // serializava assim mesmo dentro de EntityModel.
    @GetMapping("/obter-todos")
    public ResponseEntity<Page<DocumentoResponseSemAnexoTextualDto>> getAll(
            @RequestParam(required = false) String aba,
            @RequestParam(required = false) String busca,
            @RequestParam(required = false) TipoDeEspecie tipoDeEspecie,
            @RequestParam(required = false) String especieSigla,
            @RequestParam(required = false) SituacaoBcaEnum situacaoBca,
            @RequestParam(required = false) SituacaoLocalEnum situacaoLocal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size,
            @RequestParam(defaultValue = "dtCriacao") String sortBy,
            @RequestParam(defaultValue = "true") boolean descending,
            Authentication authentication) {
        Usuario usuario = AutenticacaoUtil.usuarioDe(authentication);
        Sort sort = descending ? Sort.by(sortBy).descending() : Sort.by(sortBy).ascending();
        Page<Documento> resultado = documentoService.getAllPaginado(
                usuario.getId(), usuario.getOm().getId(), aba, busca, tipoDeEspecie, especieSigla, situacaoBca, situacaoLocal,
                PageRequest.of(page, size, sort));
        // 1 query pra página inteira (não 1 por linha) -- ver
        // DocumentoCompartilhamentoService.listarIdsCompartilhadosComUsuario.
        List<Long> idsDaPagina = resultado.getContent().stream().map(Documento::getId).toList();
        Set<Long> autorDe = compartilhamentoService.listarIdsCompartilhadosComUsuario(usuario.getId(), idsDaPagina);
        return ResponseEntity.ok(resultado.map(doc -> DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(
                doc, autorDe.contains(doc.getId()))));
    }

    // Filas das telas de Revisão (aguardando aprovação na OM de quem pergunta) e de Publicação (aguardando publicação, só o CENDOC) --
    // ver DocumentoService. Os caminhos continuam os mesmos.
    @GetMapping("/minha-revisao")
    public ResponseEntity<List<DocumentoFilaResponseDto>> getMinhaRevisao(Authentication authentication) {
        return ResponseEntity.ok(documentoService.getFilaDeRevisao(AutenticacaoUtil.usuarioDe(authentication)));
    }

    @GetMapping("/minha-publicacao")
    public ResponseEntity<List<DocumentoFilaResponseDto>> getMinhaPublicacao(Authentication authentication) {
        return ResponseEntity.ok(documentoService.getFilaDePublicacao(AutenticacaoUtil.usuarioDe(authentication)));
    }

    // Contagens pros badges das 4 abas e pros chips de situação da HomePage -- ver
    // DocumentoService.getResumo. Mesmos filtros de busca/espécie do getAll acima, pra
    // ficar em sincronia com o que a listagem principal está mostrando no momento.
    @GetMapping("/resumo")
    public ResponseEntity<DocumentoResumoResponseDto> resumo(
            @RequestParam(required = false) String aba,
            @RequestParam(required = false) String busca,
            @RequestParam(required = false) TipoDeEspecie tipoDeEspecie,
            @RequestParam(required = false) String especieSigla,
            Authentication authentication) {
        Usuario usuario = AutenticacaoUtil.usuarioDe(authentication);
        return ResponseEntity.ok(documentoService.getResumo(
                usuario.getId(), usuario.getOm().getId(), aba, busca, tipoDeEspecie, especieSigla));
    }

    // Os Aprovadores da OM do documento (contas ativas), para quem envia para aprovação poder SUGERIR a quem pede a decisão
    // (DocumentoStatusRequestDto.aprovadorSugeridoId). Os nomes são de leitura aberta, como os autores nas filas.
    @PreAuthorize("isAuthenticated()")
    @GetMapping("{id}/aprovadores")
    public ResponseEntity<List<UsuarioBuscaResponseDto>> aprovadoresDaOm(@PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(documentoStatusService.aprovadoresDaOm(id).stream().map(UsuarioBuscaResponseDto::from).toList());
    }

    @PreAuthorize("@documentoAcessoService.podeMudarStatus(#id, #request.situacaoLocal, authentication)")
    @PatchMapping("{id}/status")
    public ResponseEntity<EntityModel<DocumentoResponseSemAnexoTextualDto>> changeStatus(
            @PathVariable(value = "id") Long id,
            @RequestBody @Valid DocumentoStatusRequestDto request) {
        DocumentoResponseSemAnexoTextualDto dto = documentoStatusService.changeStatus(id, request);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.MUDOU_STATUS,
                "Nova situação local: " + request.situacaoLocal());
        return ResponseEntity.ok(toModel(dto));
    }

    // Upload do PDF da portaria de publicação -- separado do PATCH .../status
    // porque acontece ANTES do usuário confirmar a publicação (ver
    // HomePage.vue): só sobe o arquivo e devolve a URL, sem mudar status nem
    // gravar nada no documento. A URL só é persistida quando o formulário de
    // publicação é de fato enviado.
    // Quem sobe o PDF é quem vai registrar a publicação (o publicador atribuído, com o documento em EM_PUBLICACAO/EM_REVOGACAO),
    // não quem edita o documento -- que nessas etapas está congelado (ver DocumentoAcessoService.podeEnviarPortaria).
    @PreAuthorize("@documentoAcessoService.podeEnviarPortaria(#id, authentication)")
    @PostMapping(value = "{id}/portaria-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PortariaPdfResponseDto> uploadPortariaPdf(
            @PathVariable(value = "id") Long id,
            @RequestParam("arquivo") MultipartFile arquivo) throws Exception {
        String url = imagemService.uploadPdf(arquivo.getBytes(),
                "portaria-" + id + "-" + Instant.now().toEpochMilli() + ".pdf");
        return ResponseEntity.ok(new PortariaPdfResponseDto(url));
    }

    // Sem @PreAuthorize: visualizar é liberado para qualquer usuário
    // autenticado, mesmo raciocínio de DocumentoAcessoService para o resto da
    // tela de visualização.
    @GetMapping("{id}/portarias")
    public ResponseEntity<List<PortariaPublicacaoResponseDto>> listarPortarias(
            @PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(portariaPublicacaoService.listar(id));
    }

    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @PutMapping("{id}")
    public ResponseEntity<EntityModel<DocumentoResponseSemAnexoTextualDto>> update(
            @PathVariable(value = "id") Long id,
            @RequestBody @Valid DocumentoRequestUpdateDto request) {
        DocumentoResponseSemAnexoTextualDto dto = documentoService.update(id, request);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.EDITOU, "Dados do documento");
        return ResponseEntity.ok(toModel(dto));
    }

    @PreAuthorize("@documentoAcessoService.podeEditar(#idDocumento, authentication)")
    @PutMapping("{idDocumento}/adicionar-item-anexo-parte-textual")
    public ResponseEntity<EntityModel<DocumentoResponseComAnexoTextualDto>> addItemAnexoParteNormativa(
            @PathVariable(value = "idDocumento") Long idDocumento,
            @RequestBody ItemAnexoParteNormativaRequestDto request) {
        DocumentoResponseComAnexoTextualDto dto = documentoParteNormativaService.adicionarItemAoDocumento(idDocumento, request);
        EntityModel<DocumentoResponseComAnexoTextualDto> model = EntityModel.of(dto,
                Link.of(BASE + "/" + idDocumento).withSelfRel(),
                Link.of(BASE + "/obter-todos").withRel("documentos")
        );
        return ResponseEntity.ok(model);
    }

    // PATCH, não PUT: salvarSecoes aplica um diff contra a árvore persistida (casando
    // por id) em vez de apagar/reinserir tudo -- ver comentário em
    // DocumentoParteNormativaService.salvarItensNormativos. Trocar só o verbo sem essa
    // mudança de comportamento não protegeria nada; é a semântica de fato que importa.
    // Retorna a árvore normativa persistida (com os ids reais dos elementos recém-
    // criados) porque o frontend manda elementos novos sem id -- sem devolver o id
    // atribuído, o próximo autosave os trataria como novos de novo, duplicando-os.
    //
    // Também devolve a numeração recém-calculada pelo servidor (NumeracaoService) --
    // frontend/src/utils/numbering.js mantém a MESMA regra em paralelo pra dar
    // feedback instantâneo enquanto o usuário arrasta/promove/rebaixa um elemento
    // (sem isso, cada interação esperaria uma chamada de rede pra atualizar o
    // número na tela). Reconciliar com o valor do servidor só neste ponto -- onde já
    // existe um round-trip de qualquer forma -- elimina o risco de as duas
    // implementações divergirem silenciosamente, sem pagar o custo de latência que
    // tornar o backend a ÚNICA fonte, chamada a cada interação, teria.
    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @PatchMapping("{id}/secoes")
    public ResponseEntity<SecoesSaveResponseDto> saveSecoes(
            @PathVariable(value = "id") Long id,
            @RequestBody SecoesSaveRequestDto request,
            // Id de sessão gerado uma vez por aba no frontend (ver frontend/src/utils/
            // clientId.js) -- devolvido no broadcast SSE (event: estrutura) pra quem
            // originou a mudança poder ignorar o próprio eco. Opcional: sem ele, o
            // broadcast simplesmente não tem como ser filtrado pelo emissor.
            @RequestHeader(value = "X-Client-Id", required = false) String clientId) {
        documentoParteNormativaService.salvarSecoes(id, request, clientId);
        // O documento é lido uma vez só (cada leitura traz junto, por EAGER, os usuários do documento e as OMs deles).
        Documento documento = documentoService.getById(id);
        DocumentoResponseSemAnexoTextualDto dto = DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(documento);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.EDITOU, "Conteúdo do documento");
        List<ItemAnexoParteNormativa> itens = documentoParteNormativaService.getItensNormativosAposSalvar(id);
        List<ItemAnexoParteNormativaResponseDto> normativos = itens.stream().map(ItemAnexoParteNormativaResponseDto::from).toList();
        List<NumeracaoElementoResponseDto> numeracao = documentoParteNormativaService.calcularNumeracao(documento, normativos);
        // Só o esqueleto de ids volta (ItemIdResponseDto): o cliente acabou de mandar o conteúdo e só precisa dos ids dos elementos novos.
        return ResponseEntity.ok(new SecoesSaveResponseDto(itens.stream().map(ItemIdResponseDto::from).toList(), numeracao));
    }

    // Lê só o conteudo de UM elemento (sem trazer a árvore inteira) -- usado pelo
    // serviço de colaboração (Hocuspocus) em onLoadDocument, quando uma sala é aberta
    // pela primeira vez. Antes, onLoadDocument chamava GET /{id} inteiro (a árvore
    // completa, centenas de KB em documentos grandes) só pra achar um elemento --
    // ver DocumentoParteNormativaService.obterConteudoElemento.
    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @GetMapping("{id}/elementos/{elementoId}/conteudo")
    public ResponseEntity<ElementoConteudoResponseDto> obterConteudoElemento(
            @PathVariable(value = "id") Long id,
            @PathVariable(value = "elementoId") Long elementoId) {
        String conteudo = documentoParteNormativaService.obterConteudoElemento(id, elementoId);
        return ResponseEntity.ok(new ElementoConteudoResponseDto(conteudo));
    }

    // Grava só o conteudo de UM elemento -- ponto de escrita usado pelo serviço de
    // colaboração (Hocuspocus) a cada persistência do Y.Doc, nunca pelo autosave
    // estrutural acima. Ver plano de colaboração em tempo real (CRDT/Yjs).
    //
    // Auditoria registrada aqui em cima do que JÁ é persistido, não por
    // keystroke -- o próprio Hocuspocus já debounça essa chamada (2s, até 10s
    // sob digitação contínua, ver docs/autenticacao.md), então cada PATCH que
    // chega aqui já corresponde a uma gravação real no Postgres, não a um
    // evento intermediário do WebSocket. Não dá pra logar mais granular que
    // isso sem inundar a tabela numa sessão de edição longa.
    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @PatchMapping("{id}/elementos/{elementoId}/conteudo")
    public ResponseEntity<Void> atualizarConteudoElemento(
            @PathVariable(value = "id") Long id,
            @PathVariable(value = "elementoId") Long elementoId,
            @RequestBody ElementoConteudoRequestDto request) {
        documentoParteNormativaService.atualizarConteudoElemento(id, elementoId, request.conteudo());
        DocumentoResponseSemAnexoTextualDto dto = DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(
                documentoService.getById(id));
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.EDITOU,
                "Conteúdo do elemento " + elementoId + " (edição colaborativa)");
        return ResponseEntity.noContent().build();
    }

    // Sem corpo de resposta -- existe só para o serviço de colaboração (Hocuspocus)
    // perguntar, com o JWT de quem está se conectando, "esta pessoa pode editar este
    // documento AGORA (nesta etapa)?" antes de aceitar a conexão a uma sala Yjs. 204 = pode; o
    // @PreAuthorize barra com 403 antes mesmo de o método rodar, caso contrário.
    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @GetMapping("{id}/pode-editar")
    public ResponseEntity<Void> podeEditar(@PathVariable(value = "id") Long id) {
        return ResponseEntity.noContent().build();
    }

    @GetMapping("{id}/numeracao")
    public ResponseEntity<List<NumeracaoElementoResponseDto>> getNumeracao(
            @PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(documentoParteNormativaService.listarNumeracao(id));
    }

    @GetMapping("com-historico-emenda")
    public ResponseEntity<List<Long>> getDocumentosComHistoricoEmenda() {
        return ResponseEntity.ok(emendaService.listarDocumentosComHistorico());
    }

    @GetMapping("{id}/historico")
    public ResponseEntity<List<DocumentoHistoricoResponseDto>> getHistorico(
            @PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(documentoHistoricoService.listarPorDocumento(id));
    }

    @GetMapping("{id}/mapa-alteracao")
    public ResponseEntity<List<MapaAlteracaoItemResponseDto>> getMapaAlteracao(
            @PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(emendaService.listarMapaAlteracao(id));
    }

    @PostMapping(value = "{id}/mapa-alteracao/pdf", produces = "application/pdf")
    public ResponseEntity<byte[]> getMapaAlteracaoPdf(
            @PathVariable(value = "id") Long id,
            @RequestBody MapaAlteracaoPdfRequestDto request) {
        byte[] pdfBytes = mapaAlteracaoPdfService.gerarPdf(request);
        return ResponseEntity.ok()
                .header("Content-Disposition", "inline; filename=\"mapa-alteracao-" + id + ".pdf\"")
                .header("Cache-Control", "no-store")
                .body(pdfBytes);
    }

    @GetMapping(value = "{id}/pdf", produces = "application/pdf")
    public ResponseEntity<StreamingResponseBody> getPdf(@PathVariable(value = "id") Long id,
            @RequestParam(required = false) VersaoDocumentoEnum versao) {
        StreamingResponseBody body = documentoPdfService.streamPdf(id, versao);
        // contentType explícito: com StreamingResponseBody o produces do mapeamento não vira o
        // cabeçalho Content-Type, e sem ele o navegador trata o blob como binário genérico.
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "inline; filename=\"documento-" + id + ".pdf\"")
                .header("Cache-Control", "no-store")
                .body(body);
    }

    // Mesmo nível de acesso do PDF (sem @PreAuthorize -- visualização é universal,
    // ver comentário no topo de SecurityConfig): qualquer usuário autenticado exporta
    // qualquer documento, nos dois formatos.
    @GetMapping(value = "{id}/html", produces = "text/html;charset=UTF-8")
    public ResponseEntity<StreamingResponseBody> getHtml(@PathVariable(value = "id") Long id,
            @RequestParam(required = false) VersaoDocumentoEnum versao) {
        StreamingResponseBody body = documentoHtmlService.streamHtml(id, versao);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .header("Content-Disposition", "inline; filename=\"documento-" + id + ".html\"")
                .header("Cache-Control", "no-store")
                .body(body);
    }

    @PreAuthorize("@documentoAcessoService.podeExcluir(#id, authentication)")
    @DeleteMapping("{id}")
    public ResponseEntity<Void> delete(@PathVariable(value = "id") Long id) {
        DocumentoResponseSemAnexoTextualDto dto = DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(
                documentoService.getById(id));
        documentoService.delete(id);
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.EXCLUIU, null);
        return ResponseEntity.noContent().build();
    }

    // ─── Autoria (o recurso ainda se chama "compartilhamentos"): autores iguais; ver DocumentoCompartilhamentoService ─────────

    @PreAuthorize("@documentoAcessoService.podeCompartilhar(#id, authentication)")
    @GetMapping("{id}/compartilhamentos")
    public ResponseEntity<List<CompartilhamentoResponseDto>> listarCompartilhamentos(
            @PathVariable(value = "id") Long id) {
        return ResponseEntity.ok(compartilhamentoService.listar(id));
    }

    @PreAuthorize("@documentoAcessoService.podeCompartilhar(#id, authentication)")
    @PostMapping("{id}/compartilhamentos")
    public ResponseEntity<CompartilhamentoResponseDto> compartilhar(
            @PathVariable(value = "id") Long id,
            @RequestBody @Valid CompartilharDocumentoRequestDto request) {
        CompartilhamentoResponseDto resultado = compartilhamentoService.compartilhar(id, request, AutenticacaoUtil.usuarioAtual());
        DocumentoResponseSemAnexoTextualDto dto = DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(
                documentoService.getById(id));
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.COMPARTILHOU,
                "Autoria atribuída a " + resultado.nome());
        return ResponseEntity.status(HttpStatus.CREATED).body(resultado);
    }

    @PreAuthorize("@documentoAcessoService.podeDesvincular(#id, #usuarioId, authentication)")
    @DeleteMapping("{id}/compartilhamentos/{usuarioId}")
    public ResponseEntity<Void> removerCompartilhamento(
            @PathVariable(value = "id") Long id,
            @PathVariable(value = "usuarioId") Long usuarioId) {
        String nome = compartilhamentoService.desvincular(id, usuarioId);
        DocumentoResponseSemAnexoTextualDto dto = DocumentoMapper.documentoToDocumentoSemAnexoTextualResponseDto(
                documentoService.getById(id));
        boolean desvinculouSe = usuarioId.equals(AutenticacaoUtil.usuarioAtual().getId());
        logAuditoriaService.registrar(dto.idDocumento(), dto.codigoDocumento(), AcaoAuditoriaEnum.DESVINCULOU,
                desvinculouSe ? "Desvinculou-se do documento" : "Autor desvinculado: " + nome);
        return ResponseEntity.noContent().build();
    }

    // ─── Presença de edição (aviso de edição concorrente, via SSE) ─────────────

    @PreAuthorize("@documentoAcessoService.podeEditar(#id, authentication)")
    @GetMapping(value = "{id}/presenca/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamPresenca(@PathVariable(value = "id") Long id) {
        return presencaService.conectar(id);
    }
}

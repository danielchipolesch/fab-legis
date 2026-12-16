package intraer.fablegis.domain.services;

import lombok.RequiredArgsConstructor;
import intraer.fablegis.application.dtos.documentoDtos.DocumentoResponseComAnexoTextualDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.EventoEstruturaDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.NumeracaoElementoResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.SecaoItemRequestDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.SecoesSaveRequestDto;
import intraer.fablegis.application.dtos.itemParteFinalDtos.ItemParteFinalResponseDto;
import intraer.fablegis.application.dtos.itemPartePreliminarDtos.ItemPartePreliminarResponseDto;
import intraer.fablegis.domain.entities.estruturaDocumento.*;
import intraer.fablegis.domain.entities.estruturaDocumento.SituacaoBcaEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.TipoAlteracaoEnum;
import intraer.fablegis.domain.handlers.exceptions.InvalidInputException;
import intraer.fablegis.domain.handlers.exceptions.RegraDeNegocioException;
import intraer.fablegis.domain.handlers.exceptions.ResourceNotFoundException;
import intraer.fablegis.domain.mappers.DocumentoMapper;
import intraer.fablegis.domain.regras.RegrasDasEspecies;
import intraer.fablegis.domain.util.tiptap.TipTapNode;
import intraer.fablegis.domain.util.tiptap.TipTapPlainTextExtractor;
import intraer.fablegis.infrastructure.notificacao.DocumentoPresencaEmitterRegistry;
import intraer.fablegis.infrastructure.repositories.DocumentoRepository;
import intraer.fablegis.infrastructure.repositories.ItemAnexoParteNormativaRepository;
import intraer.fablegis.infrastructure.repositories.ItemParteFinalRepository;
import intraer.fablegis.infrastructure.repositories.ItemPartePreliminarRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DocumentoParteNormativaService {

    final DocumentoRepository documentoRepository;

    final ItemAnexoParteNormativaRepository itemAnexoParteNormativaRepository;

    final ItemPartePreliminarRepository itemPartePreliminarRepository;

    final ItemParteFinalRepository itemParteFinalRepository;

    final DocumentoHistoricoService documentoHistoricoService;

    // A numeração é regra da espécie do documento (ver RegrasDasEspecies).
    final RegrasDasEspecies regras;

    final DocumentoConcorrenciaService concorrenciaService;

    final DocumentoPresencaEmitterRegistry presencaEmitterRegistry;

    final tools.jackson.databind.ObjectMapper objectMapper;

    final jakarta.persistence.EntityManager entityManager;

    // ─── Carregamento ────────────────────────────────────────────────────────────

    public List<ItemPartePreliminar> getItensPreliminaresByDocumento(Long documentoId) {
        return itemPartePreliminarRepository.findByDocumentoIdOrderByElementOrderAsc(documentoId);
    }

    // Uma consulta só para todos os elementos do documento; a árvore (quem é filho de quem) é montada em memória. Antes, cada elemento
    // disparava uma consulta pelos próprios filhos (329 idas ao banco num documento de 328 elementos).
    public List<ItemAnexoParteNormativa> getItensNormativosByDocumento(Long documentoId) {
        List<ItemAnexoParteNormativa> todos = itemAnexoParteNormativaRepository.findAllByDocumentoIdOrdenados(documentoId);
        return montarArvore(todos);
    }

    // Relê a árvore logo depois de salvarSecoes. Com o open-in-view, os elementos que o salvamento acabou de gravar continuam no
    // contexto de persistência, e montarArvore() inicializaria a coleção de filhos de cada um com uma consulta própria (328 consultas,
    // ~400 ms num documento de 328 elementos). Esvaziar o contexto antes faz a releitura se comportar como a de um GET (uma consulta).
    // O salvamento já foi confirmado (salvarSecoes é @Transactional), então nada pendente se perde.
    public List<ItemAnexoParteNormativa> getItensNormativosAposSalvar(Long documentoId) {
        entityManager.clear();
        return getItensNormativosByDocumento(documentoId);
    }

    // NUNCA usar item.setChildren(novaLista) aqui: children é
    // @OneToMany(orphanRemoval=true), então substituir a coleção gerenciada
    // do Hibernate por uma lista nova e desconectada faz o flush seguinte
    // (disparado por QUALQUER escrita na mesma sessão -- ver open-in-view)
    // falhar com "A collection with orphan deletion was no longer
    // referenced by the owning entity instance". clear()+addAll() atualiza
    // o conteúdo mantendo a mesma instância de coleção que o Hibernate
    // já está rastreando.
    static List<ItemAnexoParteNormativa> montarArvore(List<ItemAnexoParteNormativa> todosOrdenados) {
        Map<Long, List<ItemAnexoParteNormativa>> filhosPorPai = new java.util.HashMap<>();
        List<ItemAnexoParteNormativa> raiz = new ArrayList<>();
        for (ItemAnexoParteNormativa item : todosOrdenados) {
            if (item.getParent() == null) {
                raiz.add(item);
            } else {
                filhosPorPai.computeIfAbsent(item.getParent().getId(), k -> new ArrayList<>()).add(item);
            }
        }
        for (ItemAnexoParteNormativa item : todosOrdenados) {
            item.getChildren().clear();
            item.getChildren().addAll(filhosPorPai.getOrDefault(item.getId(), List.of()));
        }
        return raiz;
    }

    public List<ItemParteFinal> getItensFinaisByDocumento(Long documentoId) {
        return itemParteFinalRepository.findByDocumentoIdOrderByElementOrderAsc(documentoId);
    }

    // Numeração calculada da parte normativa (capítulo/seção/subseção/artigo) —
    // mesmo cálculo usado no PDF oficial (ver NumeracaoService), exposto para
    // qualquer consumidor via API.
    public List<NumeracaoElementoResponseDto> listarNumeracao(Long documentoId) {
        List<ItemAnexoParteNormativaResponseDto> normativos = getItensNormativosByDocumento(documentoId)
                .stream().map(ItemAnexoParteNormativaResponseDto::from).toList();
        return calcularNumeracao(documentoRepository.findById(documentoId).orElseThrow(() -> new ResourceNotFoundException("Documento não encontrado")), normativos);
    }

    // Mesmo cálculo acima, mas a partir de uma lista já carregada -- usado por
    // saveSecoes() (DocumentoController) pra devolver a numeração recém-
    // recalculada na mesma resposta do salvamento, sem um SELECT extra (a
    // lista já foi buscada ali pra montar a resposta de itens).
    public List<NumeracaoElementoResponseDto> calcularNumeracao(Documento documento, List<ItemAnexoParteNormativaResponseDto> normativos) {
        return regras.para(documento.getEspecieNormativa()).numeracao().calcular(normativos).entrySet().stream()
                .map(e -> NumeracaoElementoResponseDto.from(e.getKey(), e.getValue()))
                .toList();
    }

    // ─── Consulta completa ────────────────────────────────────────────────────────

    public DocumentoResponseComAnexoTextualDto getDocumentoComAnexoTextualDtoById(Long documentoId) {
        Documento documento = documentoRepository.findById(documentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Documento não encontrado"));

        List<ItemPartePreliminarResponseDto> preliminares = getItensPreliminaresByDocumento(documentoId)
                .stream().map(ItemPartePreliminarResponseDto::from).toList();

        List<ItemAnexoParteNormativaResponseDto> normativos = getItensNormativosByDocumento(documentoId)
                .stream().map(ItemAnexoParteNormativaResponseDto::from).toList();

        List<ItemParteFinalResponseDto> finais = getItensFinaisByDocumento(documentoId)
                .stream().map(ItemParteFinalResponseDto::from).toList();

        List<NumeracaoElementoResponseDto> numeracao = calcularNumeracao(documento, normativos);

        return DocumentoMapper.documentoToDocumentoComAnexoTextualResponseDto(documento, preliminares, normativos, finais, numeracao);
    }

    // ─── Salvar seções ────────────────────────────────────────────────────────────

    @Transactional
    public void salvarSecoes(Long documentoId, SecoesSaveRequestDto request, String clientId) {
        Documento documento = documentoRepository.findById(documentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Documento não encontrado"));

        // Um documento PUBLICADO (situação BCA) nunca é reescrito em massa, em nenhuma etapa
        // local (alteração em elaboração, revisão da alteração, aguardando publicação): o texto
        // vigente só muda por emenda, elemento a elemento -- é o que preserva a redação anterior
        // riscada e a numeração (LC 95/1998).
        if (documento.getSituacaoBca() == SituacaoBcaEnum.PUBLICADO) {
            throw new RegraDeNegocioException(
                    "Documento publicado: utilize os endpoints de emenda para modificar elementos "
                    + "individualmente, nunca o salvamento em massa.");
        }

        if (request.itens() == null) return;

        // A hierarquia dos elementos é regra da espécie (NPA: sem artigo; alínea só sob parágrafo...).
        regras.para(documento.getEspecieNormativa()).hierarquia().validar(
                request.itens().stream().filter(i -> i.secao() == SecaoDocumentoEnum.PARTE_NORMATIVA).toList());

        concorrenciaService.checarEAtualizarVersao(documento, request.versaoEsperada());

        documentoHistoricoService.registrar(documento, TipoAlteracaoEnum.ALTERACAO_CONTEUDO,
                "Conteúdo do documento salvo", null, null);

        List<SecaoItemRequestDto> preliminares = request.itens().stream()
                .filter(i -> i.secao() == SecaoDocumentoEnum.PARTE_PRELIMINAR)
                .toList();
        List<SecaoItemRequestDto> normativos = request.itens().stream()
                .filter(i -> i.secao() == SecaoDocumentoEnum.PARTE_NORMATIVA)
                .toList();

        if (!preliminares.isEmpty()) salvarItensPreliminares(documento, preliminares);
        if (!normativos.isEmpty()) salvarItensNormativos(documento, normativos, clientId);
    }

    // Pacote (não private): reutilizado por DocumentoStatusService para
    // gravar a parte preliminar (epígrafe/ementa/preâmbulo/fecho/assinatura)
    // no momento da publicação -- ver changeStatus().
    void salvarItensPreliminares(Documento documento, List<SecaoItemRequestDto> dtos) {
        itemPartePreliminarRepository.deleteAllByDocumentoId(documento.getId());
        for (int i = 0; i < dtos.size(); i++) {
            SecaoItemRequestDto dto = dtos.get(i);
            ItemPartePreliminar item = new ItemPartePreliminar();
            item.setDocumento(documento);
            item.setTipo(dto.tipo());
            item.setElementOrder(dto.elementOrder() != null ? dto.elementOrder() : i + 1);
            item.setTitulo(dto.titulo());
            item.setConteudo(dto.conteudo());
            item.setFullTextContent(gerarFullTextContent(dto.titulo(), dto.conteudo(), dto.fullTextContent()));
            itemPartePreliminarRepository.save(item);
        }
    }

    // Diff contra o que já está persistido (casando por id), em vez de apagar a árvore
    // inteira e reinserir -- ver ADR na seção "Isolamento entre reordenação estrutural
    // e conteúdo ao vivo" do plano de colaboração em tempo real. Crucial: o campo
    // `conteudo` NUNCA é escrito aqui para um item já existente (só na criação) --
    // conteúdo de elemento já persistido é responsabilidade exclusiva de
    // atualizarConteudoElemento(), para não sobrescrever silenciosamente o que outra
    // pessoa esteja editando ao vivo no mesmo instante.
    private void salvarItensNormativos(Documento documento, List<SecaoItemRequestDto> dtos, String clientId) {
        List<ItemAnexoParteNormativa> existentes = itemAnexoParteNormativaRepository.findAllByDocumentoId(documento.getId());
        Map<Long, ItemAnexoParteNormativa> existentesPorId = existentes.stream()
                .collect(Collectors.toMap(ItemAnexoParteNormativa::getId, i -> i));
        Set<Long> vistos = new HashSet<>();
        // Acumula só as mudanças estruturais REAIS (não um evento por autosave) para
        // transmitir via SSE (event: estrutura) a quem mais estiver com o documento
        // aberto -- ver DocumentoPresencaEmitterRegistry.transmitirEstrutura.
        List<EventoEstruturaDto> eventos = new ArrayList<>();

        for (int i = 0; i < dtos.size(); i++) {
            SecaoItemRequestDto dto = dtos.get(i);
            int elementOrder = dto.elementOrder() != null ? dto.elementOrder() : i + 1;
            aplicarItemNormativoRecursivo(documento, dto, elementOrder, null, existentesPorId, vistos, eventos);
        }

        // Remove o que não veio na requisição. Ordenado do mais profundo para o mais
        // raso: a FK parent_id não tem ON DELETE CASCADE, então excluir um pai antes
        // dos próprios filhos (que também estão nesta lista de órfãos, já que a
        // travessia acima nunca visita descendente de nó ausente na árvore recebida)
        // quebraria a constraint.
        existentes.stream()
                .filter(item -> !vistos.contains(item.getId()))
                .sorted(Comparator.comparingInt(this::calcularProfundidade).reversed())
                .forEach(item -> {
                    itemAnexoParteNormativaRepository.delete(item);
                    eventos.add(EventoEstruturaDto.excluido(item.getId()));
                });

        presencaEmitterRegistry.transmitirEstrutura(documento.getId(), clientId, eventos);
    }

    private int calcularProfundidade(ItemAnexoParteNormativa item) {
        int profundidade = 0;
        for (ItemAnexoParteNormativa atual = item.getParent(); atual != null; atual = atual.getParent()) {
            profundidade++;
        }
        return profundidade;
    }

    private void aplicarItemNormativoRecursivo(Documento documento, SecaoItemRequestDto dto, int elementOrder,
                                                ItemAnexoParteNormativa parent,
                                                Map<Long, ItemAnexoParteNormativa> existentesPorId, Set<Long> vistos,
                                                List<EventoEstruturaDto> eventos) {
        ItemAnexoParteNormativa item = dto.id() != null ? existentesPorId.get(dto.id()) : null;
        boolean novo = item == null;
        Long parentIdAntigo = null;
        Integer orderAntigo = null;
        String tituloAntigo = null;
        if (novo) {
            item = new ItemAnexoParteNormativa();
            item.setDocumento(documento);
            // children começa null (sem inicializador no campo); precisa de uma lista
            // real antes do save, senão uma releitura no mesmo contexto de persistência
            // (open-in-view devolve a MESMA instância gerenciada em vez de re-hidratar)
            // quebra em carregarChildrenRecursivamente() -> getChildren().clear().
            item.setChildren(new ArrayList<>());
            item.setConteudo(dto.conteudo());
            item.setFullTextContent(gerarFullTextContent(dto.titulo(), dto.conteudo(), dto.fullTextContent()));
        } else {
            vistos.add(item.getId());
            parentIdAntigo = item.getParent() != null ? item.getParent().getId() : null;
            orderAntigo = item.getElementOrder();
            tituloAntigo = item.getTitulo();
        }
        item.setTipo(dto.tipo());
        item.setElementOrder(elementOrder);
        item.setTitulo(dto.titulo());
        item.setParent(parent);
        itemAnexoParteNormativaRepository.save(item);

        // Só entra no evento se algo estrutural de fato mudou -- um autosave que só
        // regravou o mesmo parent/ordem/titulo (ex.: digitação de conteúdo, que nem
        // passa por aqui, ou um save disparado por outro motivo) não deve gerar ruído
        // para quem mais está com o documento aberto.
        Long parentIdNovo = parent != null ? parent.getId() : null;
        if (novo) {
            eventos.add(EventoEstruturaDto.criado(item.getId(), parentIdNovo, item.getTipo(), item.getElementOrder(), item.getTitulo()));
        } else if (!Objects.equals(parentIdAntigo, parentIdNovo)
                || !Objects.equals(orderAntigo, elementOrder)
                || !Objects.equals(tituloAntigo, dto.titulo())) {
            eventos.add(EventoEstruturaDto.atualizado(item.getId(), parentIdNovo, item.getTipo(), item.getElementOrder(), item.getTitulo()));
        }

        List<SecaoItemRequestDto> filhos = dto.filhos();
        if (filhos != null) {
            for (int i = 0; i < filhos.size(); i++) {
                SecaoItemRequestDto filho = filhos.get(i);
                int filhoOrder = filho.elementOrder() != null ? filho.elementOrder() : i + 1;
                aplicarItemNormativoRecursivo(documento, filho, filhoOrder, item, existentesPorId, vistos, eventos);
            }
        }
    }

    // ─── Conteúdo por elemento (colaboração ao vivo) ───────────────────────────────

    // Leitura O(1) (findById direto, sem trazer nem percorrer a árvore inteira do
    // documento) -- ponto de leitura usado pelo serviço de colaboração (Hocuspocus)
    // em onLoadDocument, quando uma sala é aberta pela primeira vez. Antes disso,
    // onLoadDocument chamava GET /documentos/{id} (a árvore inteira, com centenas de
    // KB em documentos grandes) só para achar o conteúdo de UM elemento -- o mesmo
    // desperdício que atualizarConteudoElemento já evitava do lado da escrita.
    @Transactional(readOnly = true)
    public String obterConteudoElemento(Long documentoId, Long elementoId) {
        // Consulta enxuta: carregar a entidade traria o documento e seus usuários (EAGER) -- ver o repositório.
        List<String> conteudo = itemAnexoParteNormativaRepository.findConteudoByIdAndDocumentoId(elementoId, documentoId);
        if (conteudo.isEmpty()) {
            throw new ResourceNotFoundException("Elemento não encontrado.");
        }
        return conteudo.get(0);
    }

    // Único ponto de escrita do campo `conteudo` para um elemento já existente --
    // chamado pelo serviço de colaboração (Hocuspocus) a cada persistência do Y.Doc,
    // nunca pelo salvamento em massa acima. Ver plano de colaboração em tempo real.
    @Transactional
    public void atualizarConteudoElemento(Long documentoId, Long elementoId, String conteudo) {
        // Enxuto, como na leitura (obterConteudoElemento): título e UPDATE direto, sem carregar a entidade e o seu grafo EAGER.
        List<String> titulo = itemAnexoParteNormativaRepository.findTituloByIdAndDocumentoId(elementoId, documentoId);
        if (titulo.isEmpty()) {
            throw new ResourceNotFoundException("Elemento não encontrado.");
        }
        itemAnexoParteNormativaRepository.atualizarConteudoDoElemento(
                elementoId, documentoId, conteudo, gerarFullTextContent(titulo.get(0), conteudo, null));
    }

    private void salvarItensFinais(Documento documento, List<SecaoItemRequestDto> dtos) {
        itemParteFinalRepository.deleteAllByDocumentoId(documento.getId());
        for (int i = 0; i < dtos.size(); i++) {
            SecaoItemRequestDto dto = dtos.get(i);
            ItemParteFinal item = new ItemParteFinal();
            item.setDocumento(documento);
            item.setTipo(dto.tipo());
            item.setElementOrder(dto.elementOrder() != null ? dto.elementOrder() : i + 1);
            item.setTitulo(dto.titulo());
            item.setConteudo(dto.conteudo());
            item.setFullTextContent(gerarFullTextContent(dto.titulo(), dto.conteudo(), dto.fullTextContent()));
            itemParteFinalRepository.save(item);
        }
    }

    // ─── Adicionar item individual ────────────────────────────────────────────────

    public DocumentoResponseComAnexoTextualDto adicionarItemAoDocumento(Long idDocumento, ItemAnexoParteNormativaRequestDto dto) {
        Documento documento = documentoRepository.findById(idDocumento)
                .orElseThrow(() -> new ResourceNotFoundException("Documento não encontrado"));

        ItemAnexoParteNormativa novoItem = new ItemAnexoParteNormativa();
        novoItem.setDocumento(documento);
        novoItem.setTipo(dto.tipo());
        novoItem.setTitulo(dto.titulo());
        novoItem.setConteudo(dto.conteudo());

        if (dto.parentId() != null) {
            ItemAnexoParteNormativa parent = itemAnexoParteNormativaRepository.findById(dto.parentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Item pai não encontrado"));
            if (!parent.getDocumento().getId().equals(documento.getId())) {
                throw new RegraDeNegocioException("O item pai não pertence ao mesmo documento.");
            }
            novoItem.setParent(parent);
        }

        var hierarquia = regras.para(documento.getEspecieNormativa()).hierarquia();
        var tipoDoPai = novoItem.getParent() != null ? novoItem.getParent().getTipo() : null;
        if (!hierarquia.permite(tipoDoPai, dto.tipo())) {
            throw new InvalidInputException("Um elemento do tipo " + dto.tipo() + " não pode ficar "
                    + (tipoDoPai == null ? "na raiz do documento" : "dentro de " + tipoDoPai) + " nesta espécie.");
        }

        itemAnexoParteNormativaRepository.save(novoItem);
        return getDocumentoComAnexoTextualDtoById(idDocumento);
    }

    // ─── Utilitários ──────────────────────────────────────────────────────────────

    private String gerarFullTextContent(String titulo, String conteudo, String fullTextContentEnviado) {
        if (fullTextContentEnviado != null && !fullTextContentEnviado.isBlank()) return fullTextContentEnviado;
        StringBuilder sb = new StringBuilder();
        if (titulo != null && !titulo.isBlank()) sb.append(titulo);
        String textoConteudo = extrairTextoPlano(conteudo);
        if (textoConteudo != null && !textoConteudo.isBlank()) {
            if (!sb.isEmpty()) sb.append(" ");
            sb.append(textoConteudo);
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    // "conteudo" é o JSON bruto do TipTap (ver collab/server.js), não texto --
    // concatená-lo cru (como esse fallback fazia antes) poluiria a busca
    // full-text (tsv_busca em db/migration/V1__initial.sql) com chaves/aspas de marcação em vez
    // de palavras pesquisáveis. Só entra aqui quando o frontend não manda um
    // fullTextContent pronto (caso raro -- ver ElementoConteudoRequestDto).
    private String extrairTextoPlano(String conteudoJson) {
        if (conteudoJson == null || conteudoJson.isBlank()) return null;
        try {
            TipTapNode doc = objectMapper.readValue(conteudoJson, TipTapNode.class);
            return TipTapPlainTextExtractor.extrair(doc);
        } catch (Exception e) {
            return null;
        }
    }

}

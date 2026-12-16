package intraer.fablegis.application.dtos.documentoDtos;

import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.NumeracaoElementoResponseDto;
import intraer.fablegis.application.dtos.itemParteFinalDtos.ItemParteFinalResponseDto;
import intraer.fablegis.application.dtos.itemPartePreliminarDtos.ItemPartePreliminarResponseDto;
import intraer.fablegis.domain.entities.estruturaDocumento.SituacaoBcaEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.SituacaoLocalEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.sql.Timestamp;
import java.util.List;

// Campo nulo não vai no JSON (as datas de etapas que o documento ainda não passou, quem aprovou, a portaria...): em cada linha da lista
// são vários campos que quase sempre estão vazios, e o frontend lê todos com valor padrão (api/documentos.js, backendParaFrontend).
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DocumentoResponseComAnexoTextualDto(

        Long idDocumento,
        String siglaEspecieNormativa,
        String codigoAssuntoBasico,
        String nomeAssuntoBasico,
        Integer numeroSecundario,
        String codigoDocumento,
        String tituloDocumento,
        SituacaoBcaEnum situacaoBca,
        SituacaoLocalEnum situacaoLocal,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtCriacao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtAlteracao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtMinuta,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtAprovacao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtPublicacao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtRevogacao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtCancelamento,

        // Só em ARQUIVADO: quando, por quem e por quê (justificativa da autoridade que aprova).
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtArquivamento,

        String justificativaDoArquivamento,

        String arquivadorNome,

        String urlPdf,

        int qtdReplicas,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtEmAlteracao,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss", timezone = "America/Sao_Paulo")
        Timestamp dtAlterado,

        String portariaReferencia,

        String bcaReferencia,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd", timezone = "America/Sao_Paulo")
        Timestamp dtPortariaReferencia,

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd", timezone = "America/Sao_Paulo")
        Timestamp dtBcaReferencia,

        List<ItemPartePreliminarResponseDto> itensPreliminares,
        List<ItemAnexoParteNormativaResponseDto> itensNormativos,
        List<ItemParteFinalResponseDto> itensFinais,

        // Numeração de itensNormativos já calculada pelo servidor (mesma regra de
        // frontend/src/utils/numbering.js, ver NumeracaoService) -- carregada em
        // TODA leitura de documento (não só logo após salvar/emendar) pra que o
        // editor reconcilie o número/letra exibido com a fonte de verdade sempre
        // que a árvore é (re)carregada, cobrindo inclusive o diálogo de emenda
        // (EmendaController: emendar/incluirElementoEmenda/reordenarElementoEmenda
        // não devolvem numeração própria, mas o frontend sempre recarrega via
        // GET /{id} logo depois -- ver DocumentosStore.fetchDocumento).
        List<NumeracaoElementoResponseDto> numeracao,

        // versao alimenta a checagem de conflito de edição concorrente -- o editor
        // manda de volta como versaoEsperada em cada salvamento (SecoesSaveRequestDto,
        // EmendaElementoRequestDto, EmendaIncluirRequestDto). Ver DocumentoConcorrenciaService.
        Integer versao,
        Long autorId,
        String autorNome,
        Long omId,
        String omNome,
        String omSigla,
        String omUrlDistintivo,

        Long aprovadorId,
        String aprovadorNome,
        Long publicadorId,
        String publicadorNome,

        // Ver DocumentoResponseSemAnexoTextualDto.tipoDeEspecie.
        String tipoDeEspecie
) {
}

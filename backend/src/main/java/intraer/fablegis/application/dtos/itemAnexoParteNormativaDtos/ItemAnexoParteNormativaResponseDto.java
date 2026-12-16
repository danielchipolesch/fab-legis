package intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import intraer.fablegis.domain.entities.estruturaDocumento.ElementoEmendaStatusEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativaTipoEnum;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

// Peso da resposta (um elemento do documento pesa cerca de 870 bytes em JSON, e o documento de 328 elementos chegava a 287 KB):
// o que está nulo ou vazio (campos de emenda de um elemento sem emenda, filhos de uma folha) não vai no JSON -- o frontend já lê cada um
// com valor padrão (api/documentos.js, apiItemParaFrontend) --, e fullTextContent, createdAt e updatedAt nem saem: o frontend não os lê
// (o texto de busca é recalculado no servidor ao gravar o conteúdo). Os campos continuam no record porque os geradores de PDF e HTML
// leem o DTO direto.
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ItemAnexoParteNormativaResponseDto(
        Long id,
        Long parentId,
        ItemAnexoParteNormativaTipoEnum elementType,
        Integer elementOrder,
        String elementTitle,
        String elementContent,
        @JsonIgnore String fullTextContent,
        ElementoEmendaStatusEnum emendaStatus,
        String conteudoEmenda,
        String tituloEmenda,
        String justificativaEmenda,
        String clausulaEmenda,
        String clausulaEmendaAnterior,
        String clausulaRenumeracao,
        boolean incluidoPorEmenda,
        @JsonIgnore LocalDateTime createdAt,
        @JsonIgnore LocalDateTime updatedAt,
        List<ItemAnexoParteNormativaResponseDto> children
) {
    public static ItemAnexoParteNormativaResponseDto from(ItemAnexoParteNormativa item) {
        List<ItemAnexoParteNormativa> childrenEntities = item.getChildren();
        List<ItemAnexoParteNormativaResponseDto> children = (childrenEntities != null && !childrenEntities.isEmpty())
                ? childrenEntities.stream().map(ItemAnexoParteNormativaResponseDto::from).toList()
                : Collections.emptyList();

        return new ItemAnexoParteNormativaResponseDto(
                item.getId(),
                item.getParent() != null ? item.getParent().getId() : null,
                item.getTipo(),
                item.getElementOrder(),
                item.getTitulo(),
                item.getConteudo(),
                item.getFullTextContent(),
                item.getEmendaStatus(),
                item.getConteudoEmenda(),
                item.getTituloEmenda(),
                item.getJustificativaEmenda(),
                item.getClausulaEmenda(),
                item.getClausulaEmendaAnterior(),
                item.getClausulaRenumeracao(),
                item.isIncluidoPorEmenda(),
                item.getCreatedAt(),
                item.getUpdatedAt(),
                children
        );
    }
}

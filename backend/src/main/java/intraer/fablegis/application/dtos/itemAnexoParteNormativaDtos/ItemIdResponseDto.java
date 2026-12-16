package intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;

import java.util.List;

// O esqueleto da árvore de elementos: só o id de cada um e os filhos, na mesma ordem. É o que PATCH /{id}/secoes devolve -- o frontend só
// precisa dos ids reais dos elementos recém-criados (casados por posição com a árvore que enviou), não do conteúdo que acabou de mandar.
// Devolver a árvore inteira de volta pesava 285 KB num documento de 328 elementos, a cada salvamento.
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ItemIdResponseDto(Long id, List<ItemIdResponseDto> children) {

    public static ItemIdResponseDto from(ItemAnexoParteNormativa item) {
        List<ItemAnexoParteNormativa> filhos = item.getChildren();
        List<ItemIdResponseDto> doFilhos = (filhos == null || filhos.isEmpty())
                ? List.of()
                : filhos.stream().map(ItemIdResponseDto::from).toList();
        return new ItemIdResponseDto(item.getId(), doFilhos);
    }
}

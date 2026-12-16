package intraer.fablegis.domain.services;

import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativaTipoEnum;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// A leitura do documento traz todos os elementos numa consulta só (já na ordem dos irmãos) e a árvore é montada em memória
// (DocumentoParteNormativaService.montarArvore). Antes, cada elemento disparava uma consulta pelos próprios filhos.
class MontagemDaArvoreDeElementosTest {

    private static ItemAnexoParteNormativa item(long id, ItemAnexoParteNormativaTipoEnum tipo, int ordem, ItemAnexoParteNormativa pai) {
        var i = new ItemAnexoParteNormativa();
        i.setId(id);
        i.setTipo(tipo);
        i.setElementOrder(ordem);
        i.setParent(pai);
        i.setChildren(new ArrayList<>());
        return i;
    }

    @Test
    void devolveSoAsRaizes_ComOsFilhosPendurados_NaOrdemRecebida() {
        var cap1 = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, 1, null);
        var art1 = item(2, ItemAnexoParteNormativaTipoEnum.ARTIGO, 1, cap1);
        var inc1 = item(3, ItemAnexoParteNormativaTipoEnum.INCISO, 1, art1);
        var art2 = item(4, ItemAnexoParteNormativaTipoEnum.ARTIGO, 2, cap1);
        var cap2 = item(5, ItemAnexoParteNormativaTipoEnum.CAPITULO, 2, null);

        List<ItemAnexoParteNormativa> raiz = DocumentoParteNormativaService.montarArvore(List.of(cap1, art1, inc1, art2, cap2));

        assertThat(raiz).containsExactly(cap1, cap2);
        assertThat(cap1.getChildren()).containsExactly(art1, art2);
        assertThat(art1.getChildren()).containsExactly(inc1);
        assertThat(art2.getChildren()).isEmpty();
        assertThat(cap2.getChildren()).isEmpty();
    }

    @Test
    void naoDuplicaFilhos_QuandoAArvoreJaEstavaMontada() {
        // A leitura roda de novo na mesma sessão (o salvamento relê o documento que acabou de gravar): a coleção gerenciada é esvaziada e
        // reenchida, nunca somada à anterior -- e é a mesma instância, nunca uma lista nova (orphanRemoval, ver o comentário do método).
        var cap = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, 1, null);
        var art = item(2, ItemAnexoParteNormativaTipoEnum.ARTIGO, 1, cap);
        List<ItemAnexoParteNormativa> colecaoOriginal = cap.getChildren();

        DocumentoParteNormativaService.montarArvore(List.of(cap, art));
        DocumentoParteNormativaService.montarArvore(List.of(cap, art));

        assertThat(cap.getChildren()).containsExactly(art);
        assertThat(cap.getChildren()).isSameAs(colecaoOriginal);
    }

    @Test
    void documentoSemElementos_NaoTemRaiz() {
        assertThat(DocumentoParteNormativaService.montarArvore(List.of())).isEmpty();
    }
}

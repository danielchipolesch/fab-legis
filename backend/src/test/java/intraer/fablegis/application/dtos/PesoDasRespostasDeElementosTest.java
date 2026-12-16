package intraer.fablegis.application.dtos;

import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemAnexoParteNormativaResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.ItemIdResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.NumeracaoElementoResponseDto;
import intraer.fablegis.application.dtos.itemAnexoParteNormativaDtos.SecoesSaveResponseDto;
import intraer.fablegis.domain.entities.estruturaDocumento.ElementoEmendaStatusEnum;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;
import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativaTipoEnum;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O peso do JSON dos elementos do documento: o documento de 328 elementos chegava a 287 KB, e o salvamento da estrutura devolvia os 285 KB
// de volta a cada autosave. docs/api-rest.md e docs/testes.md ("Peso das chamadas").
class PesoDasRespostasDeElementosTest {

    private final ObjectMapper json = new ObjectMapper();

    private static ItemAnexoParteNormativa item(long id, ItemAnexoParteNormativaTipoEnum tipo, String conteudo, ItemAnexoParteNormativa pai) {
        var i = new ItemAnexoParteNormativa();
        i.setId(id);
        i.setTipo(tipo);
        i.setElementOrder(1);
        i.setConteudo(conteudo);
        i.setFullTextContent("texto puro duplicado");
        i.setEmendaStatus(ElementoEmendaStatusEnum.INALTERADO);
        i.setParent(pai);
        i.setChildren(new ArrayList<>());
        i.setCreatedAt(LocalDateTime.now());
        i.setUpdatedAt(LocalDateTime.now());
        if (pai != null) pai.getChildren().add(i);
        return i;
    }

    @Test
    void elementoSemEmenda_NaoLevaCamposNulosNemOsQueOFrontendNaoLe() throws Exception {
        var cap = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, "{\"type\":\"doc\"}", null);

        JsonNode no = json.readTree(json.writeValueAsString(ItemAnexoParteNormativaResponseDto.from(cap)));

        assertThat(no.has("id")).isTrue();
        assertThat(no.has("elementContent")).isTrue();
        // nulos e vazios não vão
        assertThat(no.has("parentId")).isFalse();
        assertThat(no.has("conteudoEmenda")).isFalse();
        assertThat(no.has("tituloEmenda")).isFalse();
        assertThat(no.has("justificativaEmenda")).isFalse();
        assertThat(no.has("clausulaEmenda")).isFalse();
        assertThat(no.has("clausulaEmendaAnterior")).isFalse();
        assertThat(no.has("clausulaRenumeracao")).isFalse();
        assertThat(no.has("children")).isFalse();
        // o que o frontend nunca lê
        assertThat(no.has("fullTextContent")).isFalse();
        assertThat(no.has("createdAt")).isFalse();
        assertThat(no.has("updatedAt")).isFalse();
    }

    @Test
    void osCamposContinuamNoRecord_PoisOsGeradoresDePdfEHtmlLeemODtoDireto() {
        var cap = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, "{\"type\":\"doc\"}", null);

        var dto = ItemAnexoParteNormativaResponseDto.from(cap);

        assertThat(dto.fullTextContent()).isEqualTo("texto puro duplicado");
        assertThat(dto.createdAt()).isNotNull();
    }

    @Test
    void filhoComEmenda_MantemOQueTemValor() throws Exception {
        var cap = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, "{}", null);
        var art = item(2, ItemAnexoParteNormativaTipoEnum.ARTIGO, "{}", cap);
        art.setEmendaStatus(ElementoEmendaStatusEnum.ALTERADO);
        art.setConteudoEmenda("{\"novo\":true}");
        art.setJustificativaEmenda("ajuste");

        JsonNode no = json.readTree(json.writeValueAsString(ItemAnexoParteNormativaResponseDto.from(cap)));

        JsonNode filho = no.get("children").get(0);
        assertThat(filho.get("parentId").asLong()).isEqualTo(1L);
        assertThat(filho.get("emendaStatus").asText()).isEqualTo("ALTERADO");
        assertThat(filho.get("conteudoEmenda").asText()).isEqualTo("{\"novo\":true}");
        assertThat(filho.get("justificativaEmenda").asText()).isEqualTo("ajuste");
    }

    @Test
    void respostaDoSalvamento_TrazSoOsIdsEANumeracao_SemOConteudoQueOClienteAcabouDeMandar() throws Exception {
        var cap = item(10, ItemAnexoParteNormativaTipoEnum.CAPITULO, "{\"conteudo\":\"grande\"}", null);
        item(11, ItemAnexoParteNormativaTipoEnum.ARTIGO, "{\"conteudo\":\"grande\"}", cap);
        var resposta = new SecoesSaveResponseDto(
                List.of(ItemIdResponseDto.from(cap)),
                List.of(new NumeracaoElementoResponseDto(10L, 1, null, "1")));

        String texto = json.writeValueAsString(resposta);
        JsonNode no = json.readTree(texto);

        assertThat(no.get("itens").get(0).get("id").asLong()).isEqualTo(10L);
        assertThat(no.get("itens").get(0).get("children").get(0).get("id").asLong()).isEqualTo(11L);
        // a folha não leva "children" vazio
        assertThat(no.get("itens").get(0).get("children").get(0).has("children")).isFalse();
        // nada do conteúdo volta
        assertThat(texto).doesNotContain("grande").doesNotContain("elementContent").doesNotContain("elementTitle");
        // numeração: a letra nula não vai
        assertThat(no.get("numeracao").get(0).has("letra")).isFalse();
        assertThat(no.get("numeracao").get(0).get("label").asText()).isEqualTo("1");
    }

    @Test
    void esqueletoDeIds_MantemAOrdemDosIrmaos_PoisOFrontendCasaOsIdsPorPosicao() {
        var cap = item(1, ItemAnexoParteNormativaTipoEnum.CAPITULO, "{}", null);
        item(5, ItemAnexoParteNormativaTipoEnum.ARTIGO, "{}", cap);
        item(3, ItemAnexoParteNormativaTipoEnum.ARTIGO, "{}", cap);
        item(9, ItemAnexoParteNormativaTipoEnum.ARTIGO, "{}", cap);

        var esqueleto = ItemIdResponseDto.from(cap);

        assertThat(esqueleto.children()).extracting(ItemIdResponseDto::id).containsExactly(5L, 3L, 9L);
    }
}

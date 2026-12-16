package intraer.fablegis.application.controllers;

import com.jayway.jsonpath.JsonPath;
import intraer.fablegis.IntegracaoComPostgresBase;
import intraer.fablegis.domain.entities.usuario.Usuario;
import intraer.fablegis.infrastructure.repositories.EspecieNormativaRepository;
import intraer.fablegis.infrastructure.repositories.UsuarioRepository;
import intraer.fablegis.infrastructure.security.UsuarioPrincipal;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// PATCH /documentos/{id}/secoes (o autosave estrutural do editor): a resposta é o esqueleto de ids + a numeração, e o salvamento
// não pode reler a árvore elemento por elemento. Com o open-in-view, os elementos recém-gravados ficam no contexto de
// persistência e a montagem da árvore inicializava a coleção de filhos de cada um com uma consulta própria (uma por elemento,
// ~400 ms num documento de 328 elementos). Um teste unitário não pega isso: só aparece com o contexto de persistência real.
@Tag("integration")
class SalvamentoDeSecoesIntegracaoTest extends IntegracaoComPostgresBase {

    static final int CAPITULOS = 3;
    static final int ARTIGOS_POR_CAPITULO = 5;
    static final int INCISOS_POR_ARTIGO = 2;
    static final int TOTAL_DE_ELEMENTOS = CAPITULOS * (1 + ARTIGOS_POR_CAPITULO * (1 + INCISOS_POR_ARTIGO)); // 48

    @Autowired WebApplicationContext contexto;
    @Autowired UsuarioRepository usuarioRepository;
    @Autowired EspecieNormativaRepository especieRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory entityManagerFactory;

    MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
    }

    private Usuario administrador() {
        return usuarioRepository.findAll().stream().filter(u -> !u.isSistema()).findFirst().orElseThrow();
    }

    private static RequestPostProcessor como(Usuario usuario) {
        var principal = new UsuarioPrincipal(usuario);
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private long novoDocumento() throws Exception {
        long dca = especieRepository.findAll().stream().filter(e -> "DCA".equals(e.getSigla())).findFirst().orElseThrow().getId();
        long assunto = jdbc.queryForObject("select min(id_assunto_basico) from t_assunto_basico", Long.class);
        var criado = mvc.perform(post("/v1/documentos").with(como(administrador())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idEspecieNormativa\": " + dca + ", \"idAssuntoBasico\": " + assunto + ", \"tituloDocumento\": \"Salvar seções\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(criado.replaceAll("(?s).*\"idDocumento\":(\\d+).*", "$1"));
    }

    private static Map<String, Object> elemento(Object id, String tipo, int ordem, String titulo, List<Map<String, Object>> filhos) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", id);
        m.put("secao", "PARTE_NORMATIVA");
        m.put("tipo", tipo);
        m.put("elementOrder", ordem);
        m.put("titulo", titulo);
        m.put("conteudo", "{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"Texto " + tipo + ordem + "\"}]}]}");
        m.put("filhos", filhos);
        return m;
    }

    // Monta a árvore de CAPITULO > ARTIGO > INCISO. Com o esqueleto de ids devolvido pelo servidor, reaproveita os ids (elementos
    // já existentes); sem ele, tudo é elemento novo (id nulo).
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> arvore(List<Map<String, Object>> esqueleto) {
        List<Map<String, Object>> capitulos = new ArrayList<>();
        for (int c = 0; c < CAPITULOS; c++) {
            Map<String, Object> capEsq = esqueleto == null ? null : esqueleto.get(c);
            List<Map<String, Object>> artEsqs = capEsq == null ? null : (List<Map<String, Object>>) capEsq.get("children");
            List<Map<String, Object>> artigos = new ArrayList<>();
            for (int a = 0; a < ARTIGOS_POR_CAPITULO; a++) {
                Map<String, Object> artEsq = artEsqs == null ? null : artEsqs.get(a);
                List<Map<String, Object>> incEsqs = artEsq == null ? null : (List<Map<String, Object>>) artEsq.get("children");
                List<Map<String, Object>> incisos = new ArrayList<>();
                for (int i = 0; i < INCISOS_POR_ARTIGO; i++) {
                    incisos.add(elemento(incEsqs == null ? null : incEsqs.get(i).get("id"), "INCISO", i + 1, null, List.of()));
                }
                artigos.add(elemento(artEsq == null ? null : artEsq.get("id"), "ARTIGO", a + 1, null, incisos));
            }
            capitulos.add(elemento(capEsq == null ? null : capEsq.get("id"), "CAPITULO", c + 1, "DO CAPÍTULO " + (c + 1), artigos));
        }
        return capitulos;
    }

    private String salvar(long documento, List<Map<String, Object>> itens) throws Exception {
        String corpo = new tools.jackson.databind.ObjectMapper().writeValueAsString(Map.of("itens", itens));
        return mvc.perform(patch("/v1/documentos/" + documento + "/secoes").with(como(administrador()))
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void aRespostaTrazOsIdsReaisDosElementosNovosENaoOConteudo() throws Exception {
        long documento = novoDocumento();

        String resposta = salvar(documento, arvore(null));

        List<Integer> idsDosCapitulos = JsonPath.read(resposta, "$.itens[*].id");
        assertThat(idsDosCapitulos).hasSize(CAPITULOS).doesNotContainNull();
        int noBanco = jdbc.queryForObject("select count(*) from t_item_parte_normativa where documento_id = ?", Integer.class, documento);
        assertThat(noBanco).isEqualTo(TOTAL_DE_ELEMENTOS);
        // Os ids devolvidos são os que o banco atribuiu, na mesma ordem e hierarquia que o cliente mandou.
        List<Long> doBanco = jdbc.queryForList(
                "select id_item from t_item_parte_normativa where documento_id = ? and parent_id is null order by nr_ordem", Long.class, documento);
        assertThat(idsDosCapitulos.stream().map(Integer::longValue).toList()).isEqualTo(doBanco);
        // Esqueleto: só ids e filhos, sem o conteúdo que o cliente acabou de mandar.
        assertThat(resposta).doesNotContain("Texto ARTIGO").doesNotContain("elementContent");
        List<?> numeracao = JsonPath.read(resposta, "$.numeracao");
        assertThat(numeracao).isNotEmpty();
    }

    @Test
    void salvarDeNovoNaoRelePorElementoNemDuplicaNada() throws Exception {
        long documento = novoDocumento();
        String primeira = salvar(documento, arvore(null));
        List<Map<String, Object>> esqueleto = JsonPath.read(primeira, "$.itens");

        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        var estatisticas = sessionFactory.getStatistics();
        estatisticas.setStatisticsEnabled(true);
        estatisticas.clear();

        String segunda = salvar(documento, arvore(esqueleto));

        long consultas = estatisticas.getPrepareStatementCount();
        estatisticas.setStatisticsEnabled(false);

        // Com o defeito, só a releitura da árvore fazia uma consulta por elemento (48 aqui, ~330 num documento grande), além do
        // resto do salvamento. O teto é folgado para o que não é da árvore (usuário, documento, histórico, auditoria...) e
        // ainda assim abaixo de metade do número de elementos (sem a correção deram 59 de 48): o salvamento não pode crescer com o tamanho do documento.
        assertThat(consultas)
                .as("consultas ao banco num salvamento de %d elementos", TOTAL_DE_ELEMENTOS)
                .isLessThan(TOTAL_DE_ELEMENTOS / 2);
        // Mesmos ids, nada duplicado.
        assertThat(JsonPath.<List<Integer>>read(segunda, "$.itens[*].id")).isEqualTo(JsonPath.<List<Integer>>read(primeira, "$.itens[*].id"));
        int noBanco = jdbc.queryForObject("select count(*) from t_item_parte_normativa where documento_id = ?", Integer.class, documento);
        assertThat(noBanco).isEqualTo(TOTAL_DE_ELEMENTOS);
    }

    @Test
    void umElementoNovoNumaArvoreExistenteGanhaOIdQueFoiGravado() throws Exception {
        long documento = novoDocumento();
        List<Map<String, Object>> esqueleto = JsonPath.read(salvar(documento, arvore(null)), "$.itens");
        List<Map<String, Object>> itens = arvore(esqueleto);
        // Mais um artigo, novo (sem id), no primeiro capítulo.
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> filhosDoPrimeiro = (List<Map<String, Object>>) itens.get(0).get("filhos");
        filhosDoPrimeiro.add(elemento(null, "ARTIGO", ARTIGOS_POR_CAPITULO + 1, null, List.of()));

        String resposta = salvar(documento, itens);

        List<Integer> artigos = JsonPath.read(resposta, "$.itens[0].children[*].id");
        assertThat(artigos).hasSize(ARTIGOS_POR_CAPITULO + 1).doesNotContainNull();
        Integer idDoNovo = artigos.get(artigos.size() - 1);
        String conteudo = jdbc.queryForObject("select tx_conteudo_item from t_item_parte_normativa where id_item = ?", String.class, idDoNovo);
        assertThat(conteudo).contains("Texto ARTIGO" + (ARTIGOS_POR_CAPITULO + 1));
    }
}

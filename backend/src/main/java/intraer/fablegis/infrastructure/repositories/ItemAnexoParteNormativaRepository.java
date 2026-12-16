package intraer.fablegis.infrastructure.repositories;

import intraer.fablegis.domain.entities.estruturaDocumento.ItemAnexoParteNormativa;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ItemAnexoParteNormativaRepository extends JpaRepository<ItemAnexoParteNormativa, Long> {

    @Query("SELECT i FROM ItemAnexoParteNormativa i WHERE i.documento.id = :documentoId AND i.parent IS NULL ORDER BY i.elementOrder ASC")
    List<ItemAnexoParteNormativa> findRootItemsByDocumentoId(@Param("documentoId") Long documentoId);

    @Query("SELECT i FROM ItemAnexoParteNormativa i WHERE i.documento.id = :documentoId")
    List<ItemAnexoParteNormativa> findAllByDocumentoId(@Param("documentoId") Long documentoId);

    // Todos os elementos do documento numa consulta só, na ordem de irmãos (elementOrder; o id desempata) -- a árvore é montada em memória
    // (DocumentoParteNormativaService.getItensNormativosByDocumento). Antes, cada elemento disparava uma consulta própria pelos filhos: com
    // 328 elementos eram 329 idas ao banco só para ler o documento.
    @Query("SELECT i FROM ItemAnexoParteNormativa i WHERE i.documento.id = :documentoId ORDER BY i.elementOrder ASC, i.id ASC")
    List<ItemAnexoParteNormativa> findAllByDocumentoIdOrdenados(@Param("documentoId") Long documentoId);

    // Projeção leve (sem as colunas TEXT de conteúdo) usada pelo fingerprint do cache de
    // PDF/HTML em tramitação (DocumentoRenderCacheService) -- buscar o conteúdo inteiro só para
    // calcular a chave do cache anularia o ganho de performance do próprio cache.
    @Query("SELECT i.id, i.updatedAt FROM ItemAnexoParteNormativa i WHERE i.documento.id = :documentoId ORDER BY i.id ASC")
    List<Object[]> findIdsEDataAtualizacaoByDocumentoId(@Param("documentoId") Long documentoId);

    List<ItemAnexoParteNormativa> findByParentOrderByElementOrderAsc(ItemAnexoParteNormativa parent);

    // Leituras e escrita ENXUTAS do conteúdo de UM elemento (colaboração ao vivo, DocumentoParteNormativaService). Carregar a entidade
    // (findById) traz junto, por EAGER, o documento e todos os usuários dele (autor, aprovador, publicador, arquivador, aprovador
    // sugerido -- cada um com OM, posto e papéis): uma junção que explode e levava de 10 a 25 s por chamada, deixando o editor em branco
    // até a sala abrir. Estas consultas tocam só a linha do elemento.
    @Query("SELECT i.conteudo FROM ItemAnexoParteNormativa i WHERE i.id = :id AND i.documento.id = :documentoId")
    List<String> findConteudoByIdAndDocumentoId(@Param("id") Long id, @Param("documentoId") Long documentoId);

    @Query("SELECT i.titulo FROM ItemAnexoParteNormativa i WHERE i.id = :id AND i.documento.id = :documentoId")
    List<String> findTituloByIdAndDocumentoId(@Param("id") Long id, @Param("documentoId") Long documentoId);

    @Modifying
    @Transactional
    @Query("UPDATE ItemAnexoParteNormativa i SET i.conteudo = :conteudo, i.fullTextContent = :fullText, i.updatedAt = CURRENT_TIMESTAMP "
            + "WHERE i.id = :id AND i.documento.id = :documentoId")
    int atualizarConteudoDoElemento(@Param("id") Long id, @Param("documentoId") Long documentoId,
                                    @Param("conteudo") String conteudo, @Param("fullText") String fullText);

    @Modifying
    @Transactional
    @Query(value = "UPDATE t_item_parte_normativa SET parent_id = NULL WHERE documento_id = :documentoId", nativeQuery = true)
    void nullifyParentsForDocument(@Param("documentoId") Long documentoId);

    @Modifying
    @Transactional
    @Query("DELETE FROM ItemAnexoParteNormativa i WHERE i.documento.id = :documentoId")
    void deleteAllByDocumentoId(@Param("documentoId") Long documentoId);

    // Renumera pelo RANK relativo (não multiplica o valor armazenado) para que ciclos
    // repetidos de EM_ALTERACAO não acumulem fatores de 100 e estourem o INTEGER —
    // ver incidente de "integer out of range" em nr_ordem.
    @Modifying
    @Transactional
    @Query(value = """
            UPDATE t_item_parte_normativa t
            SET nr_ordem = ranked.rn * 100
            FROM (
                SELECT id_item, ROW_NUMBER() OVER (PARTITION BY parent_id ORDER BY nr_ordem) AS rn
                FROM t_item_parte_normativa
                WHERE documento_id = :documentoId AND nr_ordem IS NOT NULL
            ) ranked
            WHERE t.id_item = ranked.id_item
            """, nativeQuery = true)
    void respacarElementOrders(@Param("documentoId") Long documentoId);
}

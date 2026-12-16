import { defineStore } from 'pinia'
import { renumerarElementos, regrasDoDocumento } from '@/regras/index.js'
import { removeById, findById, promoteType, demoteType, canDemoteSubtree, formatLabel } from '@/utils/numbering.js'
import { idPersistido } from '@/api/documentos.js'
import { useDocumentosStore } from './documentos.js'

export const useEditorStore = defineStore('editor', {
  state: () => ({
    documentoId: null,
    documento: null,
    selectedElementId: null,
    isDirty: false,
    hasUserEdit: false,
    sidebarOpen: true,
  }),

  getters: {
    selectedElement(state) {
      if (!state.documento || !state.selectedElementId) return null
      for (const secao of state.documento.secoes) {
        const found = findInElements(secao.elementos, state.selectedElementId)
        if (found) return found
      }
      return null
    },

    normativaSecao(state) {
      return state.documento?.secoes?.find(s => s.tipo === 'parte_normativa') ?? null
    },
  },

  actions: {
    load(id) {
      const store = useDocumentosStore()
      const doc = store.getById(id)
      if (!doc) return false
      this.documento = JSON.parse(JSON.stringify(doc))
      this.documentoId = id
      this.selectedElementId = null
      this.isDirty = false
      this.hasUserEdit = false
      return true
    },

    // Busca o documento de novo NO SERVIDOR (nunca do cache local) -- é chamado
    // sobretudo após um 409 de conflito de edição (ver DocumentoEditorPage.vue),
    // e nesse caso o cache do documents store ainda reflete a versão antiga que
    // causou o conflito. Reler do cache ali reintroduziria a mesma versão
    // desatualizada, fazendo o próximo salvamento colidir de novo -- e de novo --
    // até um reload de página inteira (que força um fetch de verdade). await
    // aqui garante que isDirty só volta a false depois que a versão atual
    // realmente chegou.
    async reload() {
      if (!this.documentoId) return
      const store = useDocumentosStore()
      const doc = await store.fetchDocumento(this.documentoId)
      if (!doc) return
      const prevSelectedId = this.selectedElementId
      this.documento = JSON.parse(JSON.stringify(doc))
      this.selectedElementId = prevSelectedId
      this.isDirty = false
    },

    // Aviso ao vivo (SSE, ver utils/avisosAoVivo.js): o documento aberto no editor mudou de etapa em outro lugar (alguém o enviou, aprovou ou
    // devolveu). Traz do servidor SÓ os campos de etapa e mantém o resto como está -- o conteúdo em edição e o que ainda não foi salvo ficam
    // intactos (diferente de reload(), que refaz tudo). A etapa nova refaz o isReadonly do editor sozinha.
    // `docDoServidor`: o documento (ou só os dados dele) que quem chamou já leu -- evita ler de novo. Sem ele, lê só a etapa (leve).
    async aplicarEtapaDoServidor(id, docDoServidor = null) {
      if (!this.documento || String(this.documentoId) !== String(id)) return
      const doc = docDoServidor ?? await useDocumentosStore().fetchEtapa(id)
      if (!doc || !this.documento) return
      for (const campo of ['situacao_local', 'situacao_bca', 'aprovador_id', 'data_aprovacao', 'versao']) {
        this.documento[campo] = doc[campo]
      }
    },

    loadNew() {
      const store = useDocumentosStore()
      const doc = store.createDocumento({})
      this.documento = JSON.parse(JSON.stringify(doc))
      this.documentoId = doc.id
      this.selectedElementId = null
      this.isDirty = false
      this.hasUserEdit = false
    },

    markUserEdit() {
      this.isDirty = true
      this.hasUserEdit = true
    },

    selectElement(id) {
      this.selectedElementId = id
    },

    // Só é chamado pelo WysiwygEditor quando o elemento ainda não tem sala Yjs (sem
    // id persistido) -- uma vez colaborativo, o conteúdo passa a viver só no Y.Doc
    // e no Postgres (via Hocuspocus), nunca mais aqui; ver WysiwygEditor.vue e
    // converterElemento() em api/documentos.js, que por isso nem manda mais este
    // `conteudo` local (potencialmente já desatualizado) no autosave estrutural.
    updateContent(elementId, html) {
      const el = this.findElement(elementId)
      if (el) { el.conteudo = html; this.markUserEdit() }
    },

    // Só pra alimentar a prévia em tempo real de um elemento colaborativo (ver
    // @content-live no WysiwygEditor.vue) -- propositalmente NÃO chama
    // markUserEdit(). O Y.Doc/Hocuspocus já é quem persiste esse conteúdo; marcar
    // isDirty aqui disparia o autosave antigo (PATCH /secoes) à toa a cada
    // tecla digitada, mesmo sabendo que esse payload nem carrega o `conteudo`
    // de elementos já colaborativos (ver comentário de updateContent acima).
    setConteudoAoVivo(elementId, json) {
      const el = this.findElement(elementId)
      if (el) el.conteudo = json
    },

    async save() {
      const store = useDocumentosStore()
      await store.saveDocumento(this.documento)
      // Editar NÃO muda a etapa: o rascunho segue rascunho até ser enviado para aprovação (aí vira Minuta).
      this.hasUserEdit = false
      const atualizado = store.getById(this.documentoId)
      if (atualizado?.situacao_local && this.documento) {
        this.documento.situacao_bca = atualizado.situacao_bca
        this.documento.situacao_local = atualizado.situacao_local
      }
      // Mantém a versão local em dia com a do banco após salvar -- é ela que
      // vai como versaoEsperada no próximo salvamento (ver
      // DocumentoConcorrenciaService no backend).
      if (atualizado?.versao != null && this.documento) {
        this.documento.versao = atualizado.versao
      }
      this.isDirty = false
    },

    addFilho(parentId, tipo) {
      const parent = this.findElement(parentId)
      if (!parent) return
      const novo = makeNormEl(tipo)
      const filhosAtual = parent.filhos ?? []
      // Se o novo elemento não é um agrupamento (ex.: artigo direto num capítulo/seção
      // que já tem subgrupos), insere ANTES do primeiro subgrupo em vez de no final —
      // evita que ele apareça, na renderização, como se pertencesse ao último subgrupo.
      // Na NPA seção, subseção e parágrafo do mesmo pai dividem a sequência, em qualquer ordem: acrescenta no fim.
      if (regrasDoDocumento(this.documento).conteudoAntesDosAgrupamentos
          && GROUPING_TYPES.has(parent.tipo) && !GROUPING_TYPES.has(tipo)) {
        const firstGroupIdx = filhosAtual.findIndex(f => GROUPING_TYPES.has(f.tipo))
        parent.filhos = firstGroupIdx === -1
          ? [...filhosAtual, novo]
          : [...filhosAtual.slice(0, firstGroupIdx), novo, ...filhosAtual.slice(firstGroupIdx)]
      } else {
        parent.filhos = [...filhosAtual, novo]
      }
      const secao = this.normativaSecao
      if (secao) secao.elementos = [...secao.elementos]
      this.renumberNormativa()
      this.selectedElementId = novo.id
      this.markUserEdit()
    },

    addSibling(siblingId, tipo) {
      const secaoNorm = this.normativaSecao
      if (!secaoNorm) return
      const inserted = insertAfterInTree(secaoNorm.elementos, siblingId, makeNormEl(tipo))
      if (inserted) {
        secaoNorm.elementos = [...secaoNorm.elementos]
        this.renumberNormativa()
        this.markUserEdit()
      }
    },

    addCapitulo(titulo = '') {
      const secao = this.normativaSecao
      if (!secao) return
      const novo = { id: crypto.randomUUID(), tipo: 'capitulo', numero: 0, titulo, filhos: [] }
      secao.elementos = [...secao.elementos, novo]
      this.renumberNormativa()
      this.selectedElementId = novo.id
      this.markUserEdit()
    },

    updateTitulo(elementId, titulo) {
      const el = this.findElement(elementId)
      if (el) { el.titulo = titulo; this.markUserEdit() }
    },

    removeElement(id) {
      const normSecao = this.normativaSecao
      for (const secao of this.documento.secoes) {
        const removed = removeById(secao.elementos, id)
        if (removed) {
          if (normSecao) normSecao.elementos = [...normSecao.elementos]
          this.renumberNormativa()
          this.markUserEdit()
          if (this.selectedElementId === id) this.selectedElementId = null
          return
        }
      }
    },

    // Aplica em tempo real (SSE, event: estrutura -- ver DocumentoEditorPage.vue)
    // mudanças estruturais que OUTRA pessoa fez: criar, mover/renomear ou excluir
    // elemento. Nunca chamado para o próprio eco (a página já filtra pelo clientId
    // antes de chegar aqui -- ver frontend/src/utils/clientId.js). Feito por patch
    // incremental na árvore local, não por recarregar o documento inteiro: um
    // reload completo trocaria a identidade (id local) de todo elemento já aberto,
    // remontando o WysiwygEditor de quem estiver editando ao vivo nesse instante e
    // interrompendo a digitação -- exatamente o que este recurso existe para evitar.
    // Retorna true se o elemento removido era o que estava selecionado agora mesmo
    // (a página usa isso para avisar o usuário e fechar o editor).
    aplicarEventosEstrutura(eventos) {
      const secao = this.normativaSecao
      if (!secao || !eventos?.length) return false

      let selecaoRemovida = false

      for (const evento of eventos) {
        if (evento.tipo === 'EXCLUIDO') {
          const achado = localizarPorBackendId(secao.elementos, evento.id)
          if (!achado) continue
          achado.lista.splice(achado.indice, 1)
          if (this.selectedElementId === achado.el.id) {
            this.selectedElementId = null
            selecaoRemovida = true
          }
          continue
        }

        const paiAlvo = evento.parentId != null ? localizarPorBackendId(secao.elementos, evento.parentId) : null
        const achado = localizarPorBackendId(secao.elementos, evento.id)

        if (!achado) {
          // CRIADO por outra pessoa. O evento nunca carrega `conteudo` (ver
          // EventoEstruturaDto no backend) -- um placeholder basta, porque ao abrir
          // este elemento o WysiwygEditor conecta pela sala Yjs e busca o conteúdo
          // real (ver Fase 4); não há necessidade de buscar/duplicar aqui.
          const novo = criarElementoRemoto(evento)
          const listaDestino = paiAlvo ? (paiAlvo.el.filhos ??= []) : secao.elementos
          const posicao = clamp((evento.elementOrder ?? listaDestino.length + 1) - 1, 0, listaDestino.length)
          listaDestino.splice(posicao, 0, novo)
          continue
        }

        // ATUALIZADO -- reposiciona só se o pai realmente mudou (evita
        // splice+insert à toa a cada evento redundante).
        const paiMudou = (achado.pai?.id ?? null) !== (paiAlvo?.el.id ?? null)
        if (paiMudou) {
          achado.lista.splice(achado.indice, 1)
          const listaDestino = paiAlvo ? (paiAlvo.el.filhos ??= []) : secao.elementos
          const posicao = clamp((evento.elementOrder ?? listaDestino.length + 1) - 1, 0, listaDestino.length)
          listaDestino.splice(posicao, 0, achado.el)
        }
        if (evento.elementTitle !== undefined) achado.el.titulo = evento.elementTitle
      }

      secao.elementos = [...secao.elementos]
      this.renumberNormativa()
      return selecaoRemovida
    },

    moveUp(id) {
      const trocaLivre = trocaLivreDoDocumento(this.documento)
      for (const secao of this.documento.secoes) {
        if (moveInTree(secao.elementos, id, -1, trocaLivre)) {
          this.renumberNormativa()
          this.markUserEdit()
          return { ok: true }
        }
      }
      return { ok: false }
    },

    moveDown(id) {
      const trocaLivre = trocaLivreDoDocumento(this.documento)
      for (const secao of this.documento.secoes) {
        if (moveInTree(secao.elementos, id, 1, trocaLivre)) {
          this.renumberNormativa()
          this.markUserEdit()
          return { ok: true }
        }
      }
      return { ok: false }
    },

    promote(id) {
      if (!regrasDoDocumento(this.documento).permitePromoverRebaixar) return { ok: false, reason: 'nao-se-aplica' }
      const normSecao = this.normativaSecao
      for (const secao of this.documento.secoes) {
        const result = promoteInTree(secao.elementos, id)
        if (result === 'ok') {
          if (normSecao) normSecao.elementos = [...normSecao.elementos]
          this.renumberNormativa()
          this.markUserEdit()
          return { ok: true }
        }
        if (result) return { ok: false, reason: result }
      }
      return { ok: false }
    },

    demote(id) {
      if (!regrasDoDocumento(this.documento).permitePromoverRebaixar) return { ok: false, reason: 'nao-se-aplica' }
      const el = this.findElement(id)
      if (!el) return { ok: false }
      if (!canDemoteSubtree(el)) return { ok: false, reason: 'at-bottom' }
      const normSecao = this.normativaSecao
      for (const secao of this.documento.secoes) {
        const result = demoteInTree(secao.elementos, id)
        if (result === 'ok') {
          if (normSecao) normSecao.elementos = [...normSecao.elementos]
          this.renumberNormativa()
          this.markUserEdit()
          return { ok: true }
        }
        if (result) return { ok: false, reason: result }
      }
      return { ok: false }
    },

    getMoveTargets(elementId) {
      const el = this.findElement(elementId)
      const normSecao = this.normativaSecao
      if (!el || !normSecao) return []
      const rule = regrasDeMoverPara(this.documento)[el.tipo]
      if (!rule) return []
      const searchRoots = lineageSearchRoots(normSecao.elementos, elementId, rule)
      const targets = []
      const collect = (elements) => {
        for (const node of elements) {
          if (GROUPING_TYPES.has(node.tipo) && rule.parents.has(node.tipo) && !isSameOrDescendant(el, node.id)) {
            targets.push({ id: node.id, label: formatLabel(node) })
          }
          if (node.filhos?.length) collect(node.filhos)
        }
      }
      collect(searchRoots)
      if (rule.root && !normSecao.elementos.some(n => n.id === el.id)) {
        targets.push({ id: null, label: 'Nível superior (Parte Normativa)' })
      }
      return targets
    },

    moveToParent(elementId, newParentId) {
      const normSecao = this.normativaSecao
      if (!normSecao) return { ok: false }
      const el = findById(normSecao.elementos, elementId)
      if (!el) return { ok: false }

      const rule = regrasDeMoverPara(this.documento)[el.tipo]
      if (!rule) return { ok: false, reason: 'not-movable' }

      if (newParentId) {
        if (isSameOrDescendant(el, newParentId)) return { ok: false, reason: 'cycle' }
        const parent = findById(normSecao.elementos, newParentId)
        if (!parent || !rule.parents.has(parent.tipo)) return { ok: false, reason: 'invalid-parent' }
        if (rule.scopeToLineage) {
          const lineageRoot = findLineageRoot(normSecao.elementos, elementId)
          if (lineageRoot && lineageRoot.id !== elementId && !isSameOrDescendant(lineageRoot, newParentId)) {
            return { ok: false, reason: 'invalid-parent' }
          }
        }
      } else if (!rule.root) {
        return { ok: false, reason: 'invalid-parent' }
      }

      const removed = removeById(normSecao.elementos, elementId)
      if (!removed) return { ok: false }

      if (newParentId) {
        const parent = findById(normSecao.elementos, newParentId)
        if (!parent) {
          normSecao.elementos = [...normSecao.elementos, removed]
          this.renumberNormativa()
          this.markUserEdit()
          return { ok: false, reason: 'invalid-parent' }
        }
        parent.filhos = [...(parent.filhos ?? []), removed]
        normSecao.elementos = [...normSecao.elementos]
      } else {
        normSecao.elementos = [...normSecao.elementos, removed]
      }

      this.renumberNormativa()
      this.markUserEdit()
      return { ok: true }
    },

    renumberNormativa() {
      const secao = this.normativaSecao
      if (secao) renumerarElementos(secao.elementos, this.documento)
    },

    findElement(id) {
      if (!this.documento) return null
      for (const secao of this.documento.secoes) {
        const found = findInElements(secao.elementos, id)
        if (found) return found
      }
      return null
    },

    findSiblings(id) {
      if (!this.documento) return null
      for (const secao of this.documento.secoes) {
        const found = findSiblingsInElements(secao.elementos, id)
        if (found) return found
      }
      return null
    },

    canMoveUp(id) {
      const siblings = this.findSiblings(id)
      if (!siblings) return false
      const idx = siblings.findIndex(el => el.id === id)
      if (idx <= 0) return false
      return trocaLivreDoDocumento(this.documento) || canSwapSiblings(siblings, idx, idx - 1)
    },

    canMoveDown(id) {
      const siblings = this.findSiblings(id)
      if (!siblings) return false
      const idx = siblings.findIndex(el => el.id === id)
      if (idx === -1 || idx >= siblings.length - 1) return false
      return trocaLivreDoDocumento(this.documento) || canSwapSiblings(siblings, idx, idx + 1)
    },

    // Reordenação de artigos INCLUIDO por emenda (ainda não aprovados) entre si —
    // única exceção à vedação de renumeração de artigos. Só é permitido quando o
    // vizinho na direção pedida também for um artigo INCLUIDO (nunca contra um
    // artigo original, cuja posição é fixa). Puramente de leitura: a troca real é
    // persistida via API (emenda de reordenação), não mutação local.
    canReorderIncluido(id, direction) {
      const siblings = this.findSiblings(id)
      if (!siblings) return false
      const idx = siblings.findIndex(el => el.id === id)
      if (idx === -1) return false
      const el = siblings[idx]
      // clausulaEmenda preenchida = já consolidado numa publicação anterior — a posição
      // (e portanto a numeração com sufixo de letra) já é definitiva e não pode mudar.
      if (el.tipo !== 'artigo' || el.emendaStatus !== 'INCLUIDO' || el.clausulaEmenda) return false
      const targetIdx = idx + direction
      if (targetIdx < 0 || targetIdx >= siblings.length) return false
      const target = siblings[targetIdx]
      return target.tipo === 'artigo' && target.emendaStatus === 'INCLUIDO' && !target.clausulaEmenda
    },
  },
})

// ---------- Tree helpers ----------

const GROUPING_TYPES = new Set(['capitulo', 'secao_normativa', 'subsecao_normativa'])

// Regras de "mover para" (reparenteamento sem alterar tipo): para cada tipo de
// elemento, `parents` lista os tipos de agrupamento aos quais ele pode ser filho
// direto, `root` indica se ele pode existir solto no nível raiz da Parte
// Normativa (só capítulo — nunca artigo nem qualquer outro tipo), e
// `scopeToLineage` restringe os destinos ao capítulo em que o elemento já está
// (evita que um artigo "pule" para um capítulo distante e sem relação, mantendo
// o "mover para" como reorganização local). Isso espelha estritamente a
// hierarquia capítulo → seção → subseção → artigo — nunca pode ser violada, sob
// pena de o elemento ficar sem pai válido. Elementos ausentes deste mapa não são
// movíveis (ex.: parágrafo, inciso, alínea e sub-alínea só existem dentro da
// cadeia de um artigo).
const VALID_MOVE_PARENT_TYPES = {
  artigo:              { parents: new Set(['capitulo', 'secao_normativa', 'subsecao_normativa']), root: false, scopeToLineage: true },
  capitulo:            { parents: new Set([]), root: true },
  secao_normativa:     { parents: new Set(['capitulo']), root: false },
  subsecao_normativa:  { parents: new Set(['secao_normativa']), root: false },
}

// Na NPA o parágrafo também é movível (para qualquer capítulo, seção ou subseção): é o dispositivo em si e fica
// direto sob o agrupamento. A alínea segue o parágrafo e não é movida sozinha.
const VALID_MOVE_PARENT_TYPES_NPA = {
  paragrafo:           { parents: new Set(['capitulo', 'secao_normativa', 'subsecao_normativa']), root: false },
  capitulo:            { parents: new Set([]), root: true },
  secao_normativa:     { parents: new Set(['capitulo']), root: false },
  subsecao_normativa:  { parents: new Set(['secao_normativa']), root: false },
}

function regrasDeMoverPara(documento) {
  return regrasDoDocumento(documento).ehNpa ? VALID_MOVE_PARENT_TYPES_NPA : VALID_MOVE_PARENT_TYPES
}

// Na NPA seção, subseção e parágrafo dividem a mesma sequência e trocam de lugar livremente; nos atos normativos o conteúdo
// vem antes dos agrupamentos. É a regra que moveUp/moveDown aplicam e que canMoveUp/canMoveDown (os botões) refletem.
function trocaLivreDoDocumento(documento) {
  return !regrasDoDocumento(documento).conteudoAntesDosAgrupamentos
}

function isSameOrDescendant(el, id) {
  if (el.id === id) return true
  return (el.filhos ?? []).some(child => isSameOrDescendant(child, id))
}

// Retorna o elemento de nível raiz (dentro de `rootElements`) que é o próprio
// `id` ou contém `id` em sua subárvore — ou seja, o "topo da linhagem" dele.
function findLineageRoot(rootElements, id) {
  for (const node of rootElements) {
    if (node.id === id || isSameOrDescendant(node, id)) return node
  }
  return null
}

// Escopo de busca de destinos para "mover para": se a regra exige ficar na
// mesma linhagem e o elemento já está aninhado dentro de um item de nível
// raiz (ex.: um capítulo), restringe a busca à subárvore desse item. Se o
// elemento já É de nível raiz (ex.: artigo solto), ou a regra não exige
// escopo, mantém a busca em todo o documento.
function lineageSearchRoots(rootElements, id, rule) {
  if (!rule.scopeToLineage) return rootElements
  const lineageRoot = findLineageRoot(rootElements, id)
  if (!lineageRoot || lineageRoot.id === id) return rootElements
  return [lineageRoot]
}

function makeNormEl(tipo) {
  return GROUPING_TYPES.has(tipo)
    ? { id: crypto.randomUUID(), tipo, numero: 0, titulo: '', filhos: [] }
    : { id: crypto.randomUUID(), tipo, numero: 0, conteudo: '{"type":"doc","content":[{"type":"paragraph"}]}', filhos: [] }
}

function clamp(n, min, max) {
  return Math.min(Math.max(n, min), max)
}

// Id de backend de um elemento local: já persistido (id numérico vindo do backend,
// ver apiItemParaFrontend em api/documentos.js) ou reconciliado após o primeiro save
// de um elemento novo (backendId, ver aplicarIdsPersistidos) -- null se ainda não
// existe no backend (só id local, um UUID). Usado para casar os eventos SSE
// (identificados só por id de backend, nunca pelo UUID local) com a árvore local.
function backendIdDeElemento(el) {
  return el.backendId ?? idPersistido(el.id)
}

// Busca por id de BACKEND (não o id local/UUID) -- ver backendIdDeElemento.
// Retorna { el, lista, indice, pai } (pai = elemento pai local, ou null se raiz) ou
// null se não encontrado nesta sessão (ex.: o usuário ainda não tinha essa parte da
// árvore carregada -- patch incremental é best-effort, não crítico).
function localizarPorBackendId(elements, backendId, pai = null) {
  if (!elements) return null
  for (let i = 0; i < elements.length; i++) {
    const el = elements[i]
    if (backendIdDeElemento(el) === backendId) return { el, lista: elements, indice: i, pai }
    const achado = localizarPorBackendId(el.filhos, backendId, el)
    if (achado) return achado
  }
  return null
}

// Elemento novo, criado por OUTRA pessoa, chegando via evento estrutural (nunca traz
// `conteudo` -- ver EventoEstruturaDto). Mesmo formato de makeNormEl, mas com id já
// resolvido (backendId), já que este elemento nunca precisa passar por
// aplicarIdsPersistidos -- ele já nasce com o id real.
function criarElementoRemoto(evento) {
  const tipo = (evento.elementType ?? '').toLowerCase()
  const base = { id: String(evento.id), backendId: evento.id, tipo, numero: 0, filhos: [] }
  return GROUPING_TYPES.has(tipo)
    ? { ...base, titulo: evento.elementTitle ?? '' }
    : { ...base, conteudo: '{"type":"doc","content":[{"type":"paragraph"}]}' }
}

function findInElements(elements, id) {
  if (!elements) return null
  for (const el of elements) {
    if (el.id === id) return el
    const found = findInElements(el.filhos, id)
    if (found) return found
  }
  return null
}

// Retorna o array que contém o elemento de id `id` (ou seja, a lista de "irmãos"
// dele, incluindo o próprio), para permitir checar sua posição relativa.
function findSiblingsInElements(elements, id) {
  if (!elements) return null
  if (elements.some(el => el.id === id)) return elements
  for (const el of elements) {
    const found = findSiblingsInElements(el.filhos, id)
    if (found) return found
  }
  return null
}

// Uma troca entre irmãos adjacentes só é válida se ambos forem do mesmo "tipo"
// (agrupamento ou não) — trocar um artigo solto com um capítulo/seção/subseção
// vizinho inverteria a regra de que elementos soltos sempre precedem os subgrupos.
function canSwapSiblings(elements, i, newIdx) {
  return GROUPING_TYPES.has(elements[i].tipo) === GROUPING_TYPES.has(elements[newIdx].tipo)
}

// trocaLivre: na NPA seção, subseção e parágrafo trocam de lugar entre si (dividem a mesma sequência); nos atos
// normativos só se troca agrupamento com agrupamento e conteúdo com conteúdo (canSwapSiblings).
function moveInTree(elements, id, direction, trocaLivre = false) {
  for (let i = 0; i < elements.length; i++) {
    if (elements[i].id === id) {
      const newIdx = i + direction
      if (newIdx < 0 || newIdx >= elements.length) return false
      if (!trocaLivre && !canSwapSiblings(elements, i, newIdx)) return false
      const tmp = elements[i]
      elements[i] = elements[newIdx]
      elements[newIdx] = tmp
      return true
    }
    if (elements[i].filhos?.length && moveInTree(elements[i].filhos, id, direction, trocaLivre)) return true
  }
  return false
}

function insertAfterInTree(elements, afterId, newEl) {
  for (let i = 0; i < elements.length; i++) {
    if (elements[i].id === afterId) {
      elements.splice(i + 1, 0, newEl)
      return true
    }
    if (elements[i].filhos?.length && insertAfterInTree(elements[i].filhos, afterId, newEl)) return true
  }
  return false
}

// Retorna 'ok' em caso de sucesso, ou um código de motivo de bloqueio ('no-parent',
// 'ceiling'), ou null se o id não foi encontrado nesta subárvore.
function promoteInTree(elements, id, parent = null, parentList = null, parentIdx = null) {
  for (let i = 0; i < elements.length; i++) {
    if (elements[i].id === id) {
      if (!parent || !parentList) return 'no-parent'
      // Se o pai imediato é um artigo, promover o elemento o colocaria como filho
      // direto de um agrupamento (capítulo/seção/subseção), o que é inválido —
      // parágrafo/inciso/alínea/sub-alínea só podem existir dentro da cadeia do artigo.
      if (parent.tipo === 'artigo') return 'ceiling'
      const el = elements.splice(i, 1)[0]
      promoteSubtreeTypes(el)
      parentList.splice(parentIdx + 1, 0, el)
      return 'ok'
    }
    if (elements[i].filhos?.length) {
      const result = promoteInTree(elements[i].filhos, id, elements[i], elements, i)
      if (result) return result
    }
  }
  return null
}

function demoteSubtreeTypes(el) {
  el.tipo = demoteType(el.tipo)
  for (const child of (el.filhos ?? [])) demoteSubtreeTypes(child)
}

function promoteSubtreeTypes(el) {
  el.tipo = promoteType(el.tipo)
  for (const child of (el.filhos ?? [])) promoteSubtreeTypes(child)
}

// Retorna 'ok' em caso de sucesso, ou um código de motivo de bloqueio ('no-prev',
// 'invalid-sibling'), ou null se o id não foi encontrado nesta subárvore.
function demoteInTree(elements, id) {
  for (let i = 0; i < elements.length; i++) {
    if (elements[i].id === id) {
      if (i === 0) return 'no-prev'
      const prevSibling = elements[i - 1]
      // Um parágrafo/inciso/alínea/sub-alínea só pode ser filho de outro elemento
      // da cadeia de artigo — nunca de um agrupamento (capítulo/seção/subseção).
      if (GROUPING_TYPES.has(prevSibling.tipo)) return 'invalid-sibling'
      const el = elements.splice(i, 1)[0]
      demoteSubtreeTypes(el)
      prevSibling.filhos = prevSibling.filhos ?? []
      prevSibling.filhos.push(el)
      return 'ok'
    }
    if (elements[i].filhos?.length) {
      const result = demoteInTree(elements[i].filhos, id)
      if (result) return result
    }
  }
  return null
}

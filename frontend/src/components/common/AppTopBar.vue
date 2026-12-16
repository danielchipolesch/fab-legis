<template>
  <q-header elevated class="bg-primary text-white">
    <q-toolbar style="height:60px">
      <q-toolbar-title>
        <div class="row items-center no-wrap" style="gap:12px">
          <q-avatar size="36px" color="white" text-color="primary" rounded>
            <q-icon name="mdi-scale-balance" size="22px" />
          </q-avatar>
          <div>
            <div class="text-subtitle1 text-weight-bold text-white" style="line-height:1">FAB Legis</div>
            <div class="text-caption text-white" style="opacity:.75;line-height:1.1">Gestão de Legislação do COMAER</div>
          </div>
        </div>
      </q-toolbar-title>

      <!-- Ajuda: abre o manual na página da tela em que a pessoa está (meta.manual da rota) -->
      <q-btn v-if="auth.usuario" icon="mdi-help-circle-outline" flat round color="white" :to="paginaDeAjuda" data-testid="botao-ajuda">
        <q-tooltip anchor="bottom middle" self="top middle">Ajuda — Manual do Usuário</q-tooltip>
      </q-btn>

      <q-btn v-if="auth.usuario" icon="mdi-bell-outline" flat round color="white">
        <q-badge v-if="naoLidas.length" floating rounded color="negative">{{ naoLidas.length }}</q-badge>
        <q-tooltip anchor="bottom middle" self="top middle">Notificações</q-tooltip>
        <q-menu anchor="bottom right" self="top right" class="q-mt-sm">
          <q-list style="min-width:340px;max-width:400px">
            <q-item-label header class="row items-center q-pb-none">
              <span class="col">Notificações</span>
              <q-btn
                v-if="naoLidas.length"
                flat dense no-caps size="sm" color="primary"
                @click="marcarTodasLidas"
              >
                Marcar todas como lidas
              </q-btn>
            </q-item-label>

            <q-separator class="q-mt-sm" />

            <q-list separator style="max-height:360px;overflow-y:auto">
              <q-item
                v-for="n in naoLidas"
                :key="n.id"
                clickable
                v-close-popup
                @click="abrirNotificacao(n)"
              >
                <q-item-section avatar>
                  <q-icon :name="notifIcon(n.tipo)" color="primary" />
                </q-item-section>
                <q-item-section>
                  <q-item-label class="text-body2">{{ n.mensagem }}</q-item-label>
                  <q-item-label caption>{{ formatarRelativo(n.dtCriacao) }}</q-item-label>
                </q-item-section>
              </q-item>
              <q-item v-if="!naoLidas.length">
                <q-item-section class="text-grey-6 text-caption text-center q-py-md">
                  Nenhuma notificação nova.
                </q-item-section>
              </q-item>
            </q-list>
          </q-list>
        </q-menu>
      </q-btn>

      <q-btn v-if="auth.usuario" flat no-caps class="q-ml-xs">
        <q-avatar size="26px" color="secondary" text-color="white" class="q-mr-sm">
          <q-icon name="mdi-account" size="16px" />
        </q-avatar>
        <span class="text-body2 text-white">{{ nomeExibicao }}</span>
        <q-icon right name="mdi-chevron-down" color="white" />
        <q-menu anchor="bottom right" self="top right" class="q-mt-sm menu-principal">
          <q-list style="min-width:260px">
            <!-- Cabeçalho com identidade do usuário, em destaque -->
            <q-item class="menu-principal__header q-py-md">
              <q-item-section avatar>
                <q-avatar size="42px" color="white" text-color="primary">
                  <q-icon name="mdi-account" size="24px" />
                </q-avatar>
              </q-item-section>
              <q-item-section>
                <q-item-label class="text-weight-bold text-white">{{ nomeExibicao }}</q-item-label>
                <q-item-label caption class="text-white" style="opacity:.85">{{ ocultarCpf(auth.usuario.cpf) }}</q-item-label>
                <q-item-label caption class="text-white" style="opacity:.85">{{ auth.usuario.omSigla || auth.usuario.omNome }}</q-item-label>
              </q-item-section>
            </q-item>

            <!-- Navegação: Início é sempre visível -- Usuários/Auditoria exigem o papel
                 correspondente (ver stores/auth.js). A Busca Textual saiu deste menu: o acesso é
                 o botão "Busca no conteúdo" do card de filtros da homepage (a rota não tem
                 requiresX nenhum porque visualizar já é liberado a qualquer autenticado, de
                 qualquer OM -- ver DocumentoAcessoService). -->
            <q-item-label header class="text-caption text-weight-medium text-grey-7 q-pb-none">
              Navegação
            </q-item-label>
            <q-item clickable v-close-popup :to="{ name: 'home' }">
              <q-item-section avatar>
                <q-icon name="mdi-home-outline" color="primary" />
              </q-item-section>
              <q-item-section>Início</q-item-section>
            </q-item>
            <q-item v-if="auth.isAprovador" clickable v-close-popup :to="{ name: 'revisao' }">
              <q-item-section avatar>
                <q-icon name="mdi-account-search-outline" color="primary" />
              </q-item-section>
              <q-item-section>Manter Revisão de Documento</q-item-section>
            </q-item>
            <q-item v-if="auth.isPublicador" clickable v-close-popup :to="{ name: 'publicacao' }">
              <q-item-section avatar>
                <q-icon name="mdi-publish" color="primary" />
              </q-item-section>
              <q-item-section>Manter Publicação de Documento</q-item-section>
            </q-item>
            <q-item v-if="auth.isAdmin" clickable v-close-popup :to="{ name: 'usuarios' }">
              <q-item-section avatar>
                <q-icon name="mdi-account-multiple-outline" color="primary" />
              </q-item-section>
              <q-item-section>Manter Usuários</q-item-section>
            </q-item>
            <q-item v-if="auth.isAdminGeral" clickable v-close-popup :to="{ name: 'habilitacao-de-documentos' }" data-testid="menu-habilitacao">
              <q-item-section avatar>
                <q-icon name="mdi-file-check-outline" color="primary" />
              </q-item-section>
              <q-item-section>Manter Habilitação de Espécies Normativas por OM</q-item-section>
            </q-item>
            <q-item v-if="auth.isAdminGeral" clickable v-close-popup :to="{ name: 'distintivos-das-oms' }" data-testid="menu-distintivos">
              <q-item-section avatar>
                <q-icon name="mdi-shield-star-outline" color="primary" />
              </q-item-section>
              <q-item-section>Manter DOM de OM</q-item-section>
            </q-item>
            <q-item v-if="auth.isAuditor" clickable v-close-popup :to="{ name: 'auditoria' }">
              <q-item-section avatar>
                <q-icon name="mdi-text-box-search-outline" color="primary" />
              </q-item-section>
              <q-item-section>Auditoria</q-item-section>
            </q-item>

            <q-separator class="q-my-xs" />

            <q-item clickable v-close-popup @click="sair">
              <q-item-section avatar>
                <q-icon name="mdi-logout" color="negative" />
              </q-item-section>
              <q-item-section class="text-negative">Sair</q-item-section>
            </q-item>
          </q-list>
        </q-menu>
      </q-btn>
    </q-toolbar>
  </q-header>
</template>

<script setup>
import { ref, computed, watch, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useQuasar } from 'quasar'
import { useAuthStore } from '@/stores/auth.js'
import { useDocumentosStore } from '@/stores/documentos.js'
import { useEditorStore } from '@/stores/editor.js'
import { ouvirAvisosAoVivo, juntarRajada, acaoDeAcesso, ehODocumentoAberto, documentoExcluido } from '@/utils/avisosAoVivo.js'
import { ocultarCpf } from '@/utils/cpf.js'
import { caixaAlta } from '@/utils/texto.js'
import * as notificacoesApi from '@/api/notificacoes.js'

const router = useRouter()
const route = useRoute()
const $q = useQuasar()
const auth = useAuthStore()
const documentosStore = useDocumentosStore()
const editorStore = useEditorStore()

// O manual na página da tela atual (meta.manual da rota, 'pagina' ou 'pagina#secao'); sem ela, o início do manual.
const paginaDeAjuda = computed(() => {
  const [pagina, secao] = String(route.meta.manual ?? '').split('#')
  return pagina ? { path: `/manual/${pagina}`, hash: secao ? `#${secao}` : '' } : { name: 'manual' }
})

// Servidores civis podem não ter posto/graduação nem nome de guerra
// cadastrados (ver Usuario.java) -- nesse caso cai para o nome completo.
const nomeExibicao = computed(() => {
  const usuario = auth.usuario
  if (!usuario) return ''
  if (usuario.postoGraduacaoBigrama && usuario.nomeGuerra) {
    return `${usuario.postoGraduacaoBigrama} ${caixaAlta(usuario.nomeGuerra)}`
  }
  return caixaAlta(usuario.nome)
})

// auth.logout() já navega pro /logout do backend (window.location.href) e
// volta sozinho pro /login (logoutSuccessUrl) -- nada a fazer depois daqui,
// a página inteira está prestes a trocar.
function sair() {
  auth.logout()
}

// ── Notificações em tempo real (SSE) ────────────────────────────────────────
// AppTopBar é sempre montado (inclusive na tela de login), então o ciclo de
// vida da conexão acompanha auth.isAuthenticated em vez do mount/unmount do
// componente. EventSource é usado (não WebSocket) porque o fluxo é só
// servidor->cliente -- e ele já reconecta sozinho em queda de conexão, o
// WebSocket não faria isso de graça.
const naoLidas = ref([])
let eventSource = null
let tratandoErroSse = false

const NOTIF_ICON = {
  DOCUMENTO_COMPARTILHADO: 'mdi-account-multiple-plus-outline',
  APROVACAO_PENDENTE: 'mdi-clock-alert-outline',
}
function notifIcon(tipo) {
  return NOTIF_ICON[tipo] ?? 'mdi-bell-outline'
}

function formatarRelativo(iso) {
  if (!iso) return ''
  const diffMs = Date.now() - new Date(iso).getTime()
  const min = Math.floor(diffMs / 60000)
  if (min < 1) return 'agora'
  if (min < 60) return `há ${min} min`
  const h = Math.floor(min / 60)
  if (h < 24) return `há ${h}h`
  return `há ${Math.floor(h / 24)}d`
}

async function carregarNaoLidas() {
  try {
    naoLidas.value = await notificacoesApi.listNaoLidas()
  } catch {
    // Sem lista inicial não impede o resto do app de funcionar -- o SSE
    // ainda traz notificações novas a partir de agora.
  }
}

function conectarSse() {
  if (eventSource || !auth.token) return
  eventSource = new EventSource(notificacoesApi.streamUrl(auth.token))
  eventSource.addEventListener('notificacao', (event) => {
    const notificacao = JSON.parse(event.data)
    naoLidas.value.unshift(notificacao)
    $q.notify({
      type: 'info',
      icon: notifIcon(notificacao.tipo),
      position: 'bottom-right',
      message: notificacao.mensagem,
    })
    // Coautoria muda quem vê o quê em "Meus Documentos" (ver
    // DocumentoSpecifications.aba no backend) -- sem isso, o documento só
    // aparece pro novo coautor depois de trocar de aba ou recarregar a
    // página, mesmo a notificação já tendo chegado na hora.
    if (notificacao.tipo === 'DOCUMENTO_COMPARTILHADO') {
      documentosStore.sinalizarRefresh()
    }
  })
  // Avisos ao vivo (utils/avisosAoVivo.js): o servidor diz "mudou" e a tela lê de novo na API, sem recarregar a página.
  ouvirAvisosAoVivo(eventSource, { aoDocumento, aoAcesso, aoHabilitacao })
  eventSource.onerror = tratarErroSse
}

// Documento criado, mudou de etapa ou excluído (por qualquer pessoa): as listas dos módulos, os cards da Área de Trabalho, as filas de Revisão e de
// Publicação e o Painel Gerencial refazem a leitura (observam refreshSignal) -- numa rajada só, para uma ação em lote não refazer tudo a cada aviso.
const atualizarListas = juntarRajada(() => documentosStore.sinalizarRefresh())

async function aoDocumento(aviso) {
  atualizarListas()
  const abertoId = route.name === 'documento-editar' || route.name === 'documento-visualizar' ? route.params.id : null
  if (!ehODocumentoAberto(aviso, abertoId)) return

  if (documentoExcluido(aviso)) {
    $q.notify({ type: 'warning', icon: 'mdi-file-remove-outline', position: 'bottom-right', message: 'O documento que você estava vendo foi excluído.' })
    router.replace({ name: 'home' })
    return
  }
  // O documento que a pessoa tem aberto mudou de etapa: o visualizador lê do cache (refeito aqui) e o editor aplica só a etapa nova (o texto em
  // edição não é tocado) -- os botões e o modo somente leitura se ajustam na hora.
  // O aviso também chega quando só a autoria muda (alguém adicionou ou desvinculou um coautor): o toast só vale se a etapa mudou de fato.
  const antes = documentosStore.getById(aviso.id)
  const etapaAntes = antes ? `${antes.situacao_local}|${antes.situacao_bca}` : null
  try {
    // Uma leitura só (antes eram duas, e as duas traziam o documento inteiro, 287 KB num documento de 328 elementos). O editor só precisa da
    // etapa (cerca de 1 KB: o texto em edição não é tocado); o visualizador lê o texto do cache, então ele sim refaz o documento.
    const depois = route.name === 'documento-visualizar'
      ? await documentosStore.fetchDocumento(aviso.id)
      : await documentosStore.fetchEtapa(aviso.id)
    await editorStore.aplicarEtapaDoServidor(aviso.id, depois)
    const mudouDeEtapa = !depois || etapaAntes == null || etapaAntes !== `${depois.situacao_local}|${depois.situacao_bca}`
    if (mudouDeEtapa) $q.notify({ type: 'info', icon: 'mdi-swap-horizontal', position: 'bottom-right', message: 'Este documento mudou de etapa.' })
  } catch {
    // Sem a leitura de agora, a tela segue como estava; o próximo aviso ou uma ação da pessoa a corrige.
  }
}

// O acesso da própria pessoa mudou (papéis, OM ou ativação), feito pelo administrador: renova o token (as claims dele são a fonte dos papéis na
// tela) e reavalia a página aberta -- um botão, menu ou rota que ela ganhou ou perdeu muda na hora, sem novo login. O servidor já decide pelo
// banco a cada requisição, então a tela só alcança o que ele já faz. Conta desativada encerra a sessão.
async function aoAcesso(aviso) {
  if (acaoDeAcesso(aviso) === 'encerrar') {
    $q.notify({ type: 'warning', icon: 'mdi-account-off-outline', position: 'bottom-right', message: 'A sua conta foi desativada. A sessão será encerrada.' })
    auth.logout()
    return
  }
  const renovou = await auth.refresh()
  if (!renovou) return   // sem renovar, a tela segue como estava; o servidor continua barrando o que não vale mais
  $q.notify({ type: 'info', icon: 'mdi-shield-account-outline', position: 'bottom-right', message: 'O seu acesso foi atualizado pelo administrador.' })
  router.push({ path: route.fullPath, force: true })   // refaz as guardas da rota: se ela exigia um papel que a pessoa perdeu, sai dela
}

// O Administrador Geral mudou o que a OM da pessoa pode criar (Habilitação de Espécies por OM): recarrega "o que a minha OM pode criar" -- o
// botão Criar do Módulo de Espécies Convencionais, o Novo Documento e os seletores de espécie (todos leem auth.especiesCriaveis) mudam na hora.
// O evento não traz dado: a fonte de verdade é GET /habilitacao-de-documentos/minhas.
async function aoHabilitacao() {
  await auth.carregarEspeciesCriaveis()
  $q.notify({
    type: 'info',
    icon: 'mdi-file-document-edit-outline',
    position: 'bottom-right',
    message: 'As espécies normativas que a sua OM pode criar foram atualizadas.',
  })
}

// O token vai preso na URL da conexão (ver notificacoesApi.streamUrl) --
// quando ele expira (access token de 30 min, sem refresh token, ver
// AuthorizationServerConfig), o servidor responde com erro HTTP na tentativa
// de conexão, e o browser NÃO tenta de novo sozinho nesse caso (só reconecta
// automaticamente em falha de rede/queda de conexão já estabelecida) -- ele
// só encerra: readyState vira CLOSED. Sem esse handler, o stream ficava morto
// pra sempre depois da expiração, sem avisar ninguém (era exatamente o item
// do roadmap "Notificação de sessão expirada via SSE"). readyState CONNECTING
// significa que o próprio browser já está tentando de novo sozinho (queda de
// rede passageira) -- nesse caso não fazemos nada, só evita reautenticar à
// toa a cada soluço de rede.
async function tratarErroSse() {
  if (tratandoErroSse || eventSource?.readyState !== EventSource.CLOSED) return
  tratandoErroSse = true
  desconectarSse()
  try {
    const renovou = await auth.refresh()
    if (renovou) {
      conectarSse()
    } else {
      auth.logout()
    }
  } finally {
    tratandoErroSse = false
  }
}

function desconectarSse() {
  eventSource?.close()
  eventSource = null
  atualizarListas.cancelar()
}

watch(() => auth.isAuthenticated, (autenticado) => {
  if (autenticado) {
    carregarNaoLidas()
    conectarSse()
  } else {
    desconectarSse()
    naoLidas.value = []
  }
}, { immediate: true })

onUnmounted(desconectarSse)

async function marcarTodasLidas() {
  try {
    await notificacoesApi.marcarTodasComoLidas()
    naoLidas.value = []
  } catch (e) {
    $q.notify({ type: 'negative', message: `Erro ao marcar notificações: ${e?.message ?? 'erro desconhecido'}` })
  }
}

async function abrirNotificacao(notificacao) {
  naoLidas.value = naoLidas.value.filter(n => n.id !== notificacao.id)
  try {
    await notificacoesApi.marcarComoLida(notificacao.id)
  } catch {
    // Navegação não deve travar por causa disso -- só fica sem marcar como lida.
  }
  router.push({ name: 'documento-visualizar', params: { id: notificacao.documentoId } })
}
</script>

<style scoped>
.menu-principal :deep(.q-item) {
  border-radius: 6px;
  margin: 2px 6px;
  width: calc(100% - 12px);
}
.menu-principal__header {
  background: var(--q-primary);
  border-radius: 0;
  margin: 0 0 4px;
  width: 100%;
}
</style>

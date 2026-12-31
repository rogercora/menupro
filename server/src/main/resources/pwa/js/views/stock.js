import {
  analyzeShelfPhotos,
  analyzeStockInvoice,
  createStockDelivery,
  createStockProduct,
  createStockSupplier,
  createStockZone,
  deletePurchaseOrder,
  deleteStockProduct,
  deleteStockSupplier,
  deleteStockZone,
  downloadPurchaseOrdersCsv,
  generatePurchaseOrders,
  getPurchaseOrders,
  getStockCurrentSession,
  getStockDashboard,
  getStockDeliveries,
  getStockExpiryBatches,
  getStockProducts,
  getStockSuppliers,
  getStockTeam,
  getStockZones,
  patchStockSession,
  seedStarterStockZones,
  startManualStockSession,
  toggleStockTeamAccess,
  updatePurchaseOrderStatus,
  updateStockBatchStatus,
  updateStockProduct,
  updateStockSupplier,
  updateStockZone,
} from '../api.js';
import { escapeHtml, formatMoney, formatRoleLabel, t } from '../i18n.js';
import {
  compressShelfPhoto,
  downloadBlob,
  formatQty,
  formatShortDate,
  formatShortDateTime,
  getQueuedStockBatches,
  previewRestockCalc,
  queueStockPhotos,
  removeQueuedStockBatch,
} from '../stock-helpers.js';

const REASON_LABELS = {
  low_confidence: 'stkReasonLowConf',
  moderate_confidence: 'stkReasonModConf',
  occlusion: 'stkReasonOcclusion',
  open_box: 'stkReasonOpenBox',
  no_code_read: 'stkReasonNoCode',
  duplicate_reading: 'stkReasonDuplicate',
};

const CATEGORIES = [
  'coffee', 'dairy', 'syrups', 'packaging', 'kitchen', 'bakery', 'drinks', 'cleaning', 'other',
];

export function createStockView({ getUser, getSettings, getCurrency, toast }) {
  let root = null;
  let mounted = false;

  const state = {
    subTab: 'zones', // zones | deliveries | orders | setup
    setupTab: 'zones', // zones | suppliers | products | team
    loading: false,
    busy: false,
    error: '',

    dashboard: null,
    zones: [],
    suppliers: [],
    products: [],
    team: [],
    pos: [],
    deliveries: [],
    expiryBatches: [],

    // Active zone stocktake
    activeZone: null,
    sessionDetail: null,
    zoneMode: 'capture', // capture | review
    photos: [],
    queuedBatches: [],
    edits: {}, // itemId -> { closed, open, hidden, confirmed }
    cameraOpen: false,
    torchSupported: false,
    torchOn: false,

    // Delivery receiving form
    delivSupplierId: '',
    delivPoId: '',
    delivNote: '',
    delivTemp: '',
    delivObs: '',
    delivLines: [],
    delivPhotos: [],
    delivAiBusy: false,
    delivAiSummary: '',
    delivUnmatched: [],
    delivLinkUid: null,
    delivQuickUid: null,
    delivMultiOpen: false,
    delivMultiSearch: '',
    delivMultiChecked: {},

    // Setup edit state
    editZone: null,
    editSupplier: null,
    editProduct: null,
    copiedPoId: null,
  };

  let cameraStream = null;
  let visibilityHandler = null;

  function stopCamera() {
    if (cameraStream) {
      cameraStream.getTracks().forEach((tr) => tr.stop());
      cameraStream = null;
    }
    state.cameraOpen = false;
    state.torchOn = false;
    state.torchSupported = false;
  }

  function isManager() {
    if (state.dashboard?.canManage) return true;
    const role = getUser()?.perfil;
    return role === 'admin' || role === 'gerente';
  }

  function canStock() {
    if (isManager() || state.dashboard?.canStock) return true;
    const u = getUser();
    const mods = u?.modulosPermitidos;
    if (mods && typeof mods === 'object' && Object.prototype.hasOwnProperty.call(mods, 'estoque')) {
      return Boolean(mods.estoque);
    }
    return Boolean(u?.acessoEstoque);
  }

  function canPurchase() {
    if (state.dashboard?.canPurchase) return true;
    const u = getUser();
    if (u?.perfil === 'admin') return true;
    const mods = u?.modulosPermitidos;
    if (mods && typeof mods === 'object' && Object.prototype.hasOwnProperty.call(mods, 'compras')) {
      return Boolean(mods.compras);
    }
    return u?.perfil === 'gerente';
  }

  async function loadAllData(keepErrors = false) {
    state.loading = true;
    if (!keepErrors) state.error = '';
    render();
    try {
      const [dash, zList, sList, pList] = await Promise.all([
        getStockDashboard(),
        canStock() ? getStockZones() : Promise.resolve([]),
        getStockSuppliers(),
        getStockProducts(),
      ]);
      state.dashboard = dash;
      state.zones = zList;
      state.suppliers = sList;
      state.products = pList;

      if (!canStock() && canPurchase() && state.subTab !== 'orders') {
        state.subTab = 'orders';
      }

      if (state.subTab === 'expiry' && canStock()) {
        state.expiryBatches = await getStockExpiryBatches();
      } else if (state.subTab === 'deliveries' && canStock()) {
        const [delivs, poList] = await Promise.all([
          getStockDeliveries(),
          canPurchase() ? getPurchaseOrders() : Promise.resolve([]),
        ]);
        state.deliveries = delivs;
        state.pos = poList;
      } else if (state.subTab === 'orders' && canPurchase()) {
        state.pos = await getPurchaseOrders();
      } else if (state.subTab === 'setup' && isManager()) {
        state.team = await getStockTeam();
      }
    } catch (err) {
      state.error = err?.message || t('networkError');
    } finally {
      state.loading = false;
      render();
    }
  }

  async function openZoneStocktake(zone) {
    stopCamera();
    state.activeZone = zone;
    state.photos = [];
    state.error = '';
    state.loading = true;
    render();
    try {
      const [detail, queued] = await Promise.all([
        getStockCurrentSession(zone.id),
        getQueuedStockBatches(zone.id).catch(() => []),
      ]);
      state.sessionDetail = detail;
      state.queuedBatches = queued;
      initEditsFromDetail(detail);
      state.zoneMode = detail?.items?.length ? 'review' : 'capture';
    } catch (err) {
      state.error = err?.message || t('networkError');
    } finally {
      state.loading = false;
      render();
    }
  }

  function initEditsFromDetail(detail) {
    const map = {};
    for (const it of detail?.items || []) {
      map[it.itemId] = {
        closed: Number(it.finalFechadas) || 0,
        open: Number(it.finalFracaoAberta) || 0,
        hidden: Number(it.ocultasFundo) || 0,
        confirmed: Boolean(it.revisado || it.status === 'confirmed'),
      };
    }
    state.edits = map;
  }

  function ensureDefaultDeliveryLine() {
    if (state.delivLines.length === 0) {
      const firstProd = state.delivSupplierId
        ? state.products.find((p) => p.fornecedorId === state.delivSupplierId) || state.products[0]
        : state.products[0];
      if (firstProd) {
        state.delivLines.push({
          produtoId: firstProd.id,
          quantidade: '1',
          modoUnidade: 'order',
          dataValidade: '',
          lote: '',
          condicao: 'ok',
        });
      }
    }
  }

  function poStatusBadge(status) {
    const map = {
      draft: ['stkPoStatusDraft', 'warn'],
      approved: ['stkPoStatusApproved', 'info'],
      sent: ['stkPoStatusSent', 'ok'],
      partially_received: ['stkPoStatusPartial', 'warn'],
      received: ['stkPoStatusReceived', 'ok'],
    };
    const [key, cls] = map[status] || ['stkPoStatusDraft', ''];
    return `<span class="stk-pill ${cls}">${escapeHtml(t(key))}</span>`;
  }

  function renderSubTabs() {
    const expiryTotal =
      (state.dashboard?.expirySummary?.expiredCount || 0) +
      (state.dashboard?.expirySummary?.expiringSoonCount || 0);
    const tabs = [];
    if (canStock()) {
      tabs.push({ key: 'zones', label: t('stkSubZones') });
      tabs.push({ key: 'expiry', label: t('stkSubExpiry'), badge: expiryTotal });
      tabs.push({ key: 'deliveries', label: t('stkSubDeliveries') });
    }
    if (canPurchase()) {
      tabs.push({ key: 'orders', label: t('stkSubOrders'), badge: state.dashboard?.openPoCount || 0 });
    }
    if (isManager()) tabs.push({ key: 'setup', label: t('stkSubSetup') });

    return `
      <div class="stk-subtabs" role="tablist">
        ${tabs
          .map(
            (tb) => `
            <button type="button" class="stk-subtab ${state.subTab === tb.key ? 'active' : ''}" data-stk-tab="${tb.key}">
              ${escapeHtml(tb.label)}
              ${tb.badge > 0 ? `<span class="stk-badge-dot">${tb.badge}</span>` : ''}
            </button>`
          )
          .join('')}
      </div>
    `;
  }

  function renderZonesTab() {
    const expired = state.dashboard?.expirySummary?.expiredCount || 0;
    const soon = state.dashboard?.expirySummary?.expiringSoonCount || 0;

    const alertBanner =
      expired > 0
        ? `<button type="button" class="stk-alert-banner" data-goto-expiry="1">
            <span>⚠️ ${escapeHtml(t('stkExpiryBannerExpired', { count: expired }))}</span>
            <span>${escapeHtml(t('stkViewExpiry'))}</span>
          </button>`
        : soon > 0
          ? `<button type="button" class="stk-alert-banner warn" data-goto-expiry="1">
              <span>⏰ ${escapeHtml(t('stkExpiryBannerSoon', { count: soon }))}</span>
              <span>${escapeHtml(t('stkViewExpiry'))}</span>
            </button>`
          : '';

    const zones = state.dashboard?.zones || [];
    if (!zones.length) {
      const titleKey = isManager() ? 'stkNoZonesTitle' : 'stkRestrictedNoZonesTitle';
      const bodyKey = isManager() ? 'stkNoZonesBody' : 'stkRestrictedNoZonesBody';
      return `
        ${alertBanner}
        <div class="empty-state">
          <div class="empty-icon">📦</div>
          <h3>${escapeHtml(t(titleKey))}</h3>
          <p>${escapeHtml(t(bodyKey))}</p>
          ${
            isManager()
              ? `<button type="button" class="btn btn-primary mt-3" id="btn-seed-zones" ${state.busy ? 'disabled' : ''}>
                  ${escapeHtml(t('stkSeedZones'))}
                </button>`
              : ''
          }
        </div>
      `;
    }

    const lowStockProducts = (state.products || []).filter(
      (p) => Number(p.estoqueAtual) < Number(p.estoqueMinimo)
    );
    const lowStockCard =
      lowStockProducts.length > 0
        ? `<div class="stk-card" style="border-color:var(--danger-border);margin-top:12px">
            <h3 style="margin:0 0 8px;font-size:15px;color:#FECACA">📉 ${escapeHtml(t('stkLowStockTitle'))} (${lowStockProducts.length})</h3>
            ${lowStockProducts
              .slice(0, 12)
              .map(
                (p) => `
                <div class="stk-po-line">
                  <div>
                    <span class="stk-code-pill">${escapeHtml(p.codigoTag)}</span>
                    <strong>${escapeHtml(p.nome)}</strong>
                    <div class="muted text-xs">
                      ${escapeHtml(p.zonaNome || '')} · ${escapeHtml(
                        t('stkLowStockItem', {
                          cur: formatQty(p.estoqueAtual),
                          u: p.unidadeContagem,
                          min: formatQty(p.estoqueMinimo),
                          target: formatQty(p.estoqueAlvo),
                        })
                      )}
                    </div>
                  </div>
                  <button type="button" class="btn btn-outline btn-sm" data-open-zone="${escapeHtml(p.zonaId)}">${escapeHtml(t('stkSubZones'))} →</button>
                </div>`
              )
              .join('')}
          </div>`
        : '';

    return `
      ${alertBanner}
      <div class="stk-zone-grid">
        ${zones
          .map((z) => {
            const stClass = z.sessaoHojeStatus === 'completed' ? 'completed' : z.sessaoHojeStatus === 'draft' ? 'draft' : '';
            const stBadge =
              z.sessaoHojeStatus === 'completed'
                ? `<span class="stk-pill ok">${escapeHtml(t('stkStatusCompleted'))}</span>`
                : z.sessaoHojeStatus === 'draft'
                  ? `<span class="stk-pill warn">${escapeHtml(t('stkStatusDraft'))}</span>`
                  : `<span class="stk-pill">${escapeHtml(t('stkStatusNotCounted'))}</span>`;
            return `
              <button type="button" class="stk-zone-card ${stClass}" data-open-zone="${escapeHtml(z.id)}">
                <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px;width:100%">
                  <strong style="font-size:16px">${escapeHtml(z.nome)}</strong>
                  ${stBadge}
                </div>
                ${z.descricao ? `<span class="muted text-xs">${escapeHtml(z.descricao)}</span>` : ''}
                <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:2px">
                  <span class="stk-pill info">${escapeHtml(t('stkProductsCount', { count: z.totalProdutos }))}</span>
                  ${
                    z.abaixoMinimo > 0
                      ? `<span class="stk-pill danger">${escapeHtml(t('stkLowCount', { count: z.abaixoMinimo }))}</span>`
                      : ''
                  }
                </div>
                ${
                  z.sessaoHojePor
                    ? `<span class="dim text-xs">${escapeHtml(z.sessaoHojePor)} · ${escapeHtml(formatShortDateTime(z.sessaoHojeEm))}</span>`
                    : ''
                }
              </button>
            `;
          })
          .join('')}
      </div>
      ${lowStockCard}
    `;
  }

  function renderZoneStocktake() {
    const z = state.activeZone;
    const detail = state.sessionDetail;
    const items = detail?.items || [];
    const aiConfigured = Boolean(state.dashboard?.aiConfigured);
    const queuedCount = state.queuedBatches.reduce((sum, b) => sum + (b.photos?.length || 0), 0);

    const header = `
      <div class="stk-card" style="padding:12px">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px">
          <button type="button" class="btn btn-outline btn-sm" id="btn-back-zones">${escapeHtml(t('stkBackToZones'))}</button>
          <span class="muted text-xs">${escapeHtml(t('stkProductsCount', { count: detail?.totalProdutos ?? z.totalProdutos }))}</span>
        </div>
        <h2 style="margin:10px 0 2px;font-size:20px">${escapeHtml(z.nome)}</h2>
        ${
          detail?.lastCompletedAt
            ? `<p class="dim text-xs" style="margin:0">${escapeHtml(detail.lastCompletedBy || '')} · ${escapeHtml(formatShortDateTime(detail.lastCompletedAt))}</p>`
            : ''
        }
      </div>
    `;

    const queuedBanner =
      queuedCount > 0
        ? `<div class="stk-alert-banner warn" style="cursor:default">
            <span>📡 ${escapeHtml(t('stkQueuedBanner', { count: queuedCount }))}</span>
            ${navigator.onLine ? `<button type="button" class="btn btn-outline btn-sm" id="btn-flush-queue" ${state.busy ? 'disabled' : ''}>${escapeHtml(t('stkRetryNow'))}</button>` : ''}
          </div>`
        : '';

    if (state.zoneMode === 'capture') {
      return `
        ${header}
        ${queuedBanner}
        <div class="stk-card">
          <h3 style="margin:0 0 4px;font-size:16px">${escapeHtml(t('stkCaptureTitle'))}</h3>
          <p class="muted text-xs" style="margin:0 0 10px">${escapeHtml(t('stkCaptureHint'))}</p>
          ${
            !aiConfigured
              ? `<div class="error-box" style="border-color:var(--amber-border);background:var(--amber-soft);color:#FDE68A;margin-bottom:10px">${escapeHtml(t('stkAiNotConfigured'))}</div>`
              : ''
          }
          <p class="dim text-xs" style="margin:0 0 10px">ℹ️ ${escapeHtml(t('stkPhotoStoredHint'))}</p>

          ${
            state.cameraOpen
              ? `<div class="stk-camera-box">
                  <video id="stk-video" autoplay playsinline muted></video>
                </div>
                <div class="stk-btn-row mt-2">
                  <button type="button" class="btn btn-primary" id="btn-snap-photo" ${state.photos.length >= 4 ? 'disabled' : ''}>${escapeHtml(t('stkTakePhoto'))}</button>
                  <button type="button" class="btn btn-outline" id="btn-close-cam">${escapeHtml(t('stkCloseCamera'))}</button>
                </div>
                ${
                  state.torchSupported
                    ? `<button type="button" class="btn btn-outline btn-block btn-sm mt-2" id="btn-toggle-torch">${escapeHtml(state.torchOn ? t('stkTorchOn') : t('stkTorchOff'))}</button>`
                    : ''
                }`
              : `<button type="button" class="btn btn-primary btn-block" id="btn-open-cam" ${state.photos.length >= 4 ? 'disabled' : ''}>
                  📷 ${escapeHtml(t('stkOpenCamera'))}
                </button>
                <div class="stk-btn-row mt-2">
                  <label class="btn btn-outline btn-sm" style="cursor:pointer;text-align:center">
                    ${escapeHtml(t('stkUsePhoneCam'))}
                    <input type="file" accept="image/*" capture="environment" id="stk-file-cam" hidden ${state.photos.length >= 4 ? 'disabled' : ''} />
                  </label>
                  <label class="btn btn-outline btn-sm" style="cursor:pointer;text-align:center">
                    ${escapeHtml(t('stkGallery'))}
                    <input type="file" accept="image/*" multiple id="stk-file-gallery" hidden ${state.photos.length >= 4 ? 'disabled' : ''} />
                  </label>
                </div>`
          }

          ${
            state.photos.length > 0
              ? `<div class="mt-3">
                  <div class="muted text-xs" style="font-weight:700">${escapeHtml(t('stkReadyPhotos', { count: state.photos.length }))}</div>
                  <div class="stk-photo-grid">
                    ${state.photos
                      .map(
                        (p) => `
                        <div class="stk-photo-thumb">
                          <img src="${p.previewUrl}" alt="Shelf" />
                          <button type="button" class="stk-photo-remove" data-rm-photo="${escapeHtml(p.id)}">×</button>
                        </div>`
                      )
                      .join('')}
                  </div>
                  <button type="button" class="btn btn-success btn-block mt-3" id="btn-analyse-ai" ${state.busy ? 'disabled' : ''}>
                    ${escapeHtml(state.busy ? t('stkAnalysing') : t('stkAnalyseBtn', { count: state.photos.length }))}
                  </button>
                </div>`
              : ''
          }

          <div style="border-top:1px solid var(--border);margin-top:14px;padding-top:12px;display:flex;flex-direction:column;gap:8px">
            ${
              items.length > 0
                ? `<button type="button" class="btn btn-outline btn-block" id="btn-goto-review">${escapeHtml(t('stkBackReview', { count: items.length }))}</button>`
                : ''
            }
            <button type="button" class="btn btn-outline btn-block" id="btn-manual-count" ${state.busy ? 'disabled' : ''}>
              ✍️ ${escapeHtml(t('stkManualCount'))}
            </button>
          </div>
        </div>
      `;
    }

    // Review mode
    const reviewCount = items.filter((i) => !state.edits[i.itemId]?.confirmed && i.status === 'needs_review').length;
    const confirmedCount = items.filter((i) => state.edits[i.itemId]?.confirmed).length;
    const unseenCount = items.filter((i) => i.status === 'unseen' && !state.edits[i.itemId]?.confirmed).length;

    let estTotal = 0;
    const cardsHtml = items
      .map((it) => {
        const e = state.edits[it.itemId] || { closed: 0, open: 0, hidden: 0, confirmed: false };
        const totalCounted = (Number(e.closed) || 0) + (Number(e.open) || 0) + (Number(e.hidden) || 0);
        const calc = previewRestockCalc(it, totalCounted);
        estTotal += calc.estimatedCost;
        const borderStatus = e.confirmed ? 'confirmed' : it.status;
        const reasonPills = (it.reasons || [])
          .map((r) => `<span class="stk-pill warn">${escapeHtml(t(REASON_LABELS[r] || r))}</span>`)
          .join('');

        return `
          <div class="stk-review-card ${borderStatus}" data-item-card="${escapeHtml(it.itemId)}">
            <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:8px">
              <div>
                <span class="stk-code-pill">${escapeHtml(it.codigoTag)}</span>
                <strong>${escapeHtml(it.nome)}</strong>
                <div class="muted text-xs mt-2" style="margin-top:3px">
                  ${escapeHtml(t('stkCurrentStock', { qty: `${formatQty(it.estoqueAtual)} ${it.unidadeContagem}` }))}
                  ${it.aiConfianca != null ? ` · IA ${Math.round(it.aiConfianca * 100)}%` : ''}
                </div>
              </div>
              <button type="button" class="stk-chip-btn ${e.confirmed ? 'active' : ''}" data-toggle-confirm="${escapeHtml(it.itemId)}" style="${e.confirmed ? 'border-color:var(--emerald);background:var(--emerald-soft);color:#A7F3D0' : ''}">
                ${e.confirmed ? '✓ ' : ''}${escapeHtml(t('stkConfirmItem'))}
              </button>
            </div>

            ${it.aiEvidencia ? `<p class="dim text-xs" style="margin:6px 0 0">“${escapeHtml(it.aiEvidencia)}”</p>` : ''}
            ${reasonPills ? `<div style="display:flex;flex-wrap:wrap;gap:5px;margin-top:8px">${reasonPills}</div>` : ''}

            <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-top:10px;flex-wrap:wrap">
              <div>
                <div class="muted text-xs" style="font-weight:700;margin-bottom:4px">${escapeHtml(t('stkClosedUnits'))} (${escapeHtml(it.unidadeContagem)})</div>
                <div class="stk-stepper">
                  <button type="button" data-step="-1" data-field="closed" data-item="${escapeHtml(it.itemId)}">−</button>
                  <input type="number" step="any" min="0" value="${escapeHtml(formatQty(e.closed))}" data-num="closed" data-item="${escapeHtml(it.itemId)}" />
                  <button type="button" data-step="1" data-field="closed" data-item="${escapeHtml(it.itemId)}">+</button>
                </div>
              </div>
              <div>
                <div class="muted text-xs" style="font-weight:700;margin-bottom:4px">${escapeHtml(t('stkHiddenBack'))}</div>
                <div class="stk-stepper">
                  <button type="button" data-step="-1" data-field="hidden" data-item="${escapeHtml(it.itemId)}">−</button>
                  <input type="number" step="any" min="0" value="${escapeHtml(formatQty(e.hidden))}" data-num="hidden" data-item="${escapeHtml(it.itemId)}" />
                  <button type="button" data-step="1" data-field="hidden" data-item="${escapeHtml(it.itemId)}">+</button>
                </div>
              </div>
            </div>

            ${
              it.permiteFracaoAberta
                ? `<div style="margin-top:8px">
                    <div class="muted text-xs" style="font-weight:700;margin-bottom:4px">${escapeHtml(t('stkOpenFraction'))}</div>
                    <div class="stk-frac-row">
                      ${[0, 0.25, 0.5, 0.75]
                        .map(
                          (f) => `<button type="button" class="stk-chip-btn ${Math.abs((Number(e.open) || 0) - f) < 0.01 ? 'active' : ''}" data-frac="${f}" data-item="${escapeHtml(it.itemId)}">${f}</button>`
                        )
                        .join('')}
                    </div>
                  </div>`
                : ''
            }

            <div style="display:flex;justify-content:space-between;align-items:center;margin-top:10px;padding-top:8px;border-top:1px solid var(--border);font-size:12px">
              <span class="tabular">Total: <strong>${formatQty(totalCounted)} ${escapeHtml(it.unidadeContagem)}</strong></span>
              ${
                calc.orderQty > 0
                  ? `<span class="stk-pill warn">${escapeHtml(t('stkSuggestedOrder', { qty: formatQty(calc.orderQty), unit: it.unidadePedido, cost: formatMoney(calc.estimatedCost, getCurrency()) }))}</span>`
                  : `<span class="stk-pill ok">${escapeHtml(t('stkNoOrderNeeded'))}</span>`
              }
            </div>
          </div>
        `;
      })
      .join('');

    const aiMeta = detail?.aiMeta;
    const unmatchedHtml =
      aiMeta?.unmatchedTagsSeen?.length > 0
        ? `<div class="stk-alert-banner warn" style="cursor:default">${escapeHtml(t('stkUnmatchedTags', { tags: aiMeta.unmatchedTagsSeen.join(', ') }))}</div>`
        : '';
    const qualityHtml =
      aiMeta?.imageQualityIssues?.length > 0
        ? `<div class="stk-alert-banner warn" style="cursor:default">${escapeHtml(t('stkQualityIssues', { issues: aiMeta.imageQualityIssues.join(', ') }))}</div>`
        : '';

    return `
      ${header}
      <div style="display:flex;gap:6px;flex-wrap:wrap;margin-bottom:10px;align-items:center">
        <span class="stk-pill warn">${reviewCount} ${escapeHtml(t('stkToCheck'))}</span>
        <span class="stk-pill ok">${confirmedCount} ${escapeHtml(t('stkConfirmed'))}</span>
        <span class="stk-pill">${unseenCount} ${escapeHtml(t('stkUnseen'))}</span>
        <button type="button" class="btn btn-outline btn-sm" id="btn-add-more-photos" style="margin-left:auto">📷 +</button>
      </div>
      ${unmatchedHtml}
      ${qualityHtml}
      ${cardsHtml}
      <div class="stk-sticky-bar">
        <div style="display:flex;justify-content:space-between;font-size:13px">
          <span class="muted">${escapeHtml(t('stkEstOrderTotal'))}</span>
          <strong class="tabular">${escapeHtml(formatMoney(estTotal, getCurrency()))}</strong>
        </div>
        <div class="stk-btn-row">
          <button type="button" class="btn btn-outline" id="btn-save-draft" ${state.busy ? 'disabled' : ''}>
            ${escapeHtml(state.busy ? t('stkSaving') : t('stkSaveDraft'))}
          </button>
          <button type="button" class="btn btn-success" id="btn-complete-session" ${state.busy ? 'disabled' : ''}>
            ${escapeHtml(state.busy ? t('stkSaving') : t('stkCompleteBtn'))}
          </button>
        </div>
      </div>
    `;
  }

  function renderExpiryTab() {
    const expiryHtml =
      state.expiryBatches.length === 0
        ? `<div class="empty-state">
            <div class="empty-icon">⏰</div>
            <h3>${escapeHtml(t('stkExpiryTitle'))}</h3>
            <p>${escapeHtml(t('stkExpiryEmpty'))}</p>
          </div>`
        : state.expiryBatches
            .slice(0, 40)
            .map((b) => {
              const cls =
                b.expiryStatus === 'expired'
                  ? 'danger'
                  : b.expiryStatus === 'expiring_soon'
                    ? 'warn'
                    : b.expiryStatus === 'upcoming'
                      ? 'info'
                      : 'ok';
              const label =
                b.daysRemaining < 0
                  ? t('stkExpired')
                  : b.daysRemaining === 0
                    ? t('stkExpiresToday')
                    : t('stkExpiringDays', { days: b.daysRemaining });
              return `
                <div class="stk-po-line" style="flex-wrap:wrap">
                  <div style="min-width:160px;flex:1">
                    <span class="stk-code-pill">${escapeHtml(b.codigoTag)}</span>
                    <strong>${escapeHtml(b.nome)}</strong>
                    <div class="muted text-xs">${escapeHtml(b.fornecedorNome)} · ${formatQty(b.qtdRecebidaContagem)} ${escapeHtml(b.unidadeContagem)} · ${escapeHtml(formatShortDate(b.dataValidade))}</div>
                  </div>
                  <div style="display:flex;align-items:center;gap:6px">
                    <span class="stk-pill ${cls}">${escapeHtml(label)}</span>
                    <button type="button" class="btn btn-outline btn-sm" data-batch-act="consumed" data-batch-id="${escapeHtml(b.id)}">${escapeHtml(t('stkMarkUsed'))}</button>
                    <button type="button" class="btn btn-danger btn-sm" data-batch-act="discarded" data-batch-id="${escapeHtml(b.id)}">${escapeHtml(t('stkMarkDiscarded'))}</button>
                  </div>
                </div>
              `;
            })
            .join('');

    return `
      <div class="stk-card" id="stk-expiry-card">
        <h3 style="margin:0 0 8px;font-size:16px">⏰ ${escapeHtml(t('stkExpiryTitle'))}</h3>
        ${expiryHtml}
      </div>
    `;
  }

  function renderDeliveriesTab() {
    const openPos = state.pos.filter((po) => po.status !== 'received');
    const purchaseAllowed = canPurchase();
    const addedSet = new Set(state.delivLines.map((l) => l.produtoId));
    const searchQ = (state.delivMultiSearch || '').trim().toLowerCase();
    const multiFiltered = !searchQ
      ? state.products
      : state.products.filter(
          (p) =>
            p.nome.toLowerCase().includes(searchQ) ||
            p.codigoTag.toLowerCase().includes(searchQ) ||
            (p.marca && p.marca.toLowerCase().includes(searchQ))
        );
    const checkedIds = Object.keys(state.delivMultiChecked).filter((id) => state.delivMultiChecked[id] && !addedSet.has(id));

    const aiBoxHtml = `
      <div class="stk-line-box" style="border:1px solid rgba(56,189,248,.35);margin-bottom:10px">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
          <strong class="text-xs" style="color:#38bdf8">${escapeHtml(t('stkInvAiTitle'))}</strong>
          <span class="dim text-xs">${state.delivPhotos.length}/4</span>
        </div>
        <p class="muted text-xs" style="margin:4px 0 8px">${escapeHtml(t('stkInvAiHint'))}</p>
        <div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center">
          <label class="btn btn-outline btn-sm" style="cursor:pointer;margin:0">
            📷 Camera
            <input type="file" id="deliv-cam-input" accept="image/*" capture="environment" multiple style="display:none" ${state.delivPhotos.length >= 4 || state.delivAiBusy ? 'disabled' : ''} />
          </label>
          <label class="btn btn-outline btn-sm" style="cursor:pointer;margin:0">
            🖼️ Gallery
            <input type="file" id="deliv-gal-input" accept="image/*" multiple style="display:none" ${state.delivPhotos.length >= 4 || state.delivAiBusy ? 'disabled' : ''} />
          </label>
          <button type="button" class="btn btn-primary btn-sm" id="btn-deliv-scan-ai" ${state.delivPhotos.length === 0 || state.delivAiBusy ? 'disabled' : ''} style="margin-left:auto">
            ${escapeHtml(state.delivAiBusy ? t('stkInvScanning') : t('stkInvScanBtn'))}
          </button>
        </div>
        ${
          state.delivPhotos.length > 0
            ? `<div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:8px">
                ${state.delivPhotos
                  .map(
                    (ph, idx) => `<div style="position:relative;width:58px;height:58px;border-radius:6px;overflow:hidden;border:1px solid #334155">
                      <img src="data:${escapeHtml(ph.mimeType)};base64,${ph.base64}" alt="Page ${idx + 1}" style="width:100%;height:100%;object-fit:cover" />
                      <button type="button" data-rm-deliv-photo="${idx}" style="position:absolute;top:2px;right:2px;background:rgba(0,0,0,.75);color:#fca5a5;border:0;border-radius:4px;font-size:11px;padding:1px 5px;cursor:pointer">×</button>
                    </div>`
                  )
                  .join('')}
              </div>`
            : ''
        }
        ${
          state.delivAiSummary
            ? `<div style="margin-top:8px;padding:8px;border-radius:6px;background:rgba(16,185,129,.12);color:#6ee7b7;font-size:12px">${escapeHtml(state.delivAiSummary)}</div>`
            : ''
        }
      </div>
    `;

    const unmatchedHtml =
      state.delivUnmatched.length === 0
        ? ''
        : `<div class="stk-line-box" style="border:1px solid rgba(245,158,11,.55);background:rgba(245,158,11,.08);margin-bottom:10px">
            <strong class="text-xs" style="color:#fcd34d">${escapeHtml(t('stkInvUnmatchedTitle', { n: state.delivUnmatched.length }))}</strong>
            ${state.delivUnmatched
              .map((u) => {
                const isLinking = state.delivLinkUid === u.uid;
                const isCreating = state.delivQuickUid === u.uid;
                return `<div style="margin-top:8px;padding:8px;border-radius:6px;background:#181b22">
                  <div style="font-weight:600;font-size:13px">${escapeHtml(u.rawDescription)}</div>
                  <div class="muted text-xs" style="margin:2px 0 6px">${formatQty(u.quantidade)} ${escapeHtml(u.unitLabel)}${u.dataValidade ? ` · ${escapeHtml(u.dataValidade)}` : ''}${purchaseAllowed && u.precoNota ? ` · ${formatMoney(u.precoNota, getCurrency())}` : ''}</div>
                  <div style="display:flex;gap:6px;flex-wrap:wrap">
                    <button type="button" class="btn btn-outline btn-sm" data-u-link="${u.uid}">${escapeHtml(t('stkInvLinkBtn'))}</button>
                    <button type="button" class="btn btn-primary btn-sm" data-u-create="${u.uid}">${escapeHtml(t('stkInvCreateBtn'))}</button>
                    <button type="button" class="btn btn-danger btn-sm" data-u-ignore="${u.uid}" style="margin-left:auto">${escapeHtml(t('stkInvIgnoreBtn'))}</button>
                  </div>
                  ${
                    isLinking
                      ? `<div style="margin-top:6px;display:flex;gap:6px">
                          <select class="input" id="u-link-select-${u.uid}">
                            ${state.products.map((p) => `<option value="${escapeHtml(p.id)}">[${escapeHtml(p.codigoTag)}] ${escapeHtml(p.nome)}</option>`).join('')}
                          </select>
                          <button type="button" class="btn btn-success btn-sm" data-u-link-confirm="${u.uid}">OK</button>
                        </div>`
                      : ''
                  }
                  ${
                    isCreating
                      ? `<div style="margin-top:6px;padding:8px;border:1px solid #334155;border-radius:6px;display:grid;grid-template-columns:1fr 1fr;gap:6px">
                          <input class="input" id="u-qc-tag-${u.uid}" value="${escapeHtml((u.rawDescription.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 3) || 'NEW') + '01')}" placeholder="Code Tag" maxlength="12" />
                          <select class="input" id="u-qc-zone-${u.uid}">
                            ${state.zones.map((z) => `<option value="${escapeHtml(z.id)}">${escapeHtml(z.nome)}</option>`).join('')}
                          </select>
                          <input class="input" id="u-qc-name-${u.uid}" value="${escapeHtml(u.rawDescription.slice(0, 120))}" style="grid-column:span 2" />
                          <input class="input" id="u-qc-unit-${u.uid}" value="${escapeHtml(u.unitLabel || 'case')}" placeholder="Order Unit" />
                          <input class="input" type="number" step="0.01" id="u-qc-cost-${u.uid}" value="${purchaseAllowed && u.precoNota ? u.precoNota : 0}" placeholder="Cost" />
                          <button type="button" class="btn btn-success btn-sm" data-u-qc-save="${u.uid}" style="grid-column:span 2">Save Product & Add Line</button>
                        </div>`
                      : ''
                  }
                </div>`;
              })
              .join('')}
          </div>`;

    const multiPickerHtml = `
      <div class="stk-line-box" style="margin-bottom:10px">
        <div style="display:flex;justify-content:space-between;align-items:center;cursor:pointer" id="btn-toggle-multi">
          <strong class="text-xs">${escapeHtml(t('stkMultiPickTitle'))}</strong>
          <span class="text-xs" style="color:#38bdf8">${state.delivMultiOpen ? '▲' : '▼'}</span>
        </div>
        ${
          state.delivMultiOpen
            ? `<div style="margin-top:8px">
                <input class="input" type="text" id="deliv-multi-search" value="${escapeHtml(state.delivMultiSearch)}" placeholder="${escapeHtml(t('stkMultiSearchPh'))}" />
                <div style="max-height:170px;overflow-y:auto;margin-top:6px;display:flex;flex-direction:column;gap:4px">
                  ${multiFiltered
                    .slice(0, 60)
                    .map((p) => {
                      const inList = addedSet.has(p.id);
                      const checked = Boolean(state.delivMultiChecked[p.id]);
                      return `<label style="display:flex;align-items:center;gap:8px;padding:4px 6px;border-radius:6px;background:#181b22;opacity:${inList ? '0.5' : '1'};cursor:pointer">
                        <input type="checkbox" data-multi-chk="${escapeHtml(p.id)}" ${checked || inList ? 'checked' : ''} ${inList ? 'disabled' : ''} />
                        <span class="text-xs" style="flex:1">[${escapeHtml(p.codigoTag)}] ${escapeHtml(p.nome)}</span>
                        <span class="dim text-xs">${inList ? '✓' : `${escapeHtml(p.unidadePedido)}/${escapeHtml(p.unidadeContagem)}`}</span>
                      </label>`;
                    })
                    .join('')}
                </div>
                <button type="button" class="btn btn-primary btn-sm btn-block mt-2" id="btn-multi-add" ${checkedIds.length === 0 ? 'disabled' : ''}>
                  ${escapeHtml(t('stkMultiAddBtn', { n: checkedIds.length }))}
                </button>
              </div>`
            : ''
        }
      </div>
    `;

    const linesHtml = state.delivLines
      .map((line, idx) => {
        const prod = state.products.find((p) => p.id === line.produtoId);
        return `
          <div class="stk-line-box" data-dline="${idx}">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">
              <strong class="text-xs">#${idx + 1} ${prod ? `[${escapeHtml(prod.codigoTag)}] ${escapeHtml(prod.nome)}` : ''}</strong>
              <button type="button" class="btn btn-danger btn-sm" data-rm-dline="${idx}" style="min-height:26px;padding:2px 8px">×</button>
            </div>
            <div class="stk-form-grid">
              <div class="stk-field">
                <label>${escapeHtml(t('stkQty'))}</label>
                <input class="input" type="number" step="any" min="0" value="${escapeHtml(line.quantidade)}" data-dline-field="quantidade" data-dline-idx="${idx}" />
              </div>
              <div class="stk-field">
                <label>${escapeHtml(t('stkCondition'))}</label>
                <select class="input" data-dline-field="condicao" data-dline-idx="${idx}">
                  <option value="ok" ${line.condicao === 'ok' ? 'selected' : ''}>${escapeHtml(t('stkCondOk'))}</option>
                  <option value="short" ${line.condicao === 'short' ? 'selected' : ''}>${escapeHtml(t('stkCondShort'))}</option>
                  <option value="damaged" ${line.condicao === 'damaged' ? 'selected' : ''}>${escapeHtml(t('stkCondDamaged'))}</option>
                  <option value="rejected" ${line.condicao === 'rejected' ? 'selected' : ''}>${escapeHtml(t('stkCondRejected'))}</option>
                </select>
              </div>
              <div class="stk-field span-2">
                <div class="stk-frac-row">
                  <button type="button" class="stk-chip-btn ${line.modoUnidade === 'order' ? 'active' : ''}" data-dline-unit="order" data-dline-idx="${idx}">${escapeHtml(t('stkUnitOrder', { u: prod?.unidadePedido || 'case' }))}</button>
                  <button type="button" class="stk-chip-btn ${line.modoUnidade === 'count' ? 'active' : ''}" data-dline-unit="count" data-dline-idx="${idx}">${escapeHtml(t('stkUnitCount', { u: prod?.unidadeContagem || 'unit' }))}</button>
                </div>
              </div>
              <div class="stk-field">
                <label>${escapeHtml(t('stkExpiryDate'))}</label>
                <input class="input" type="date" value="${escapeHtml(line.dataValidade)}" data-dline-field="dataValidade" data-dline-idx="${idx}" />
              </div>
              <div class="stk-field">
                <label>${escapeHtml(t('stkBatchLot'))}</label>
                <input class="input" type="text" value="${escapeHtml(line.lote)}" placeholder="LOT-01" data-dline-field="lote" data-dline-idx="${idx}" />
              </div>
              ${
                purchaseAllowed && line.precoNota !== undefined && line.precoNota !== ''
                  ? `<div class="stk-field span-2" style="display:flex;align-items:center;gap:8px;flex-direction:row">
                      <input type="checkbox" data-dline-cost-chk="${idx}" ${line.atualizarCusto ? 'checked' : ''} />
                      <span class="muted text-xs" style="flex:1">${escapeHtml(t('stkUpdateCostLabel', { old: formatMoney(line.custoAtual ?? prod?.custoUnitario ?? 0, getCurrency()) }))}</span>
                      <input class="input" type="number" step="0.01" min="0" style="width:95px" value="${escapeHtml(line.precoNota)}" ${line.atualizarCusto ? '' : 'disabled'} data-dline-field="precoNota" data-dline-idx="${idx}" />
                    </div>`
                  : ''
              }
            </div>
          </div>
        `;
      })
      .join('');

    const recentsHtml =
      state.deliveries.length === 0
        ? `<p class="muted text-xs" style="margin:0">${escapeHtml(t('stkNoDeliv'))}</p>`
        : state.deliveries
            .slice(0, 15)
            .map(
              (d) => `
              <div class="stk-po-line" style="flex-direction:column;align-items:stretch;gap:4px">
                <div style="display:flex;justify-content:space-between;gap:8px">
                  <strong>${escapeHtml(d.fornecedorNome)}</strong>
                  <span class="dim text-xs">${escapeHtml(formatShortDateTime(d.recebidoEm))}</span>
                </div>
                <div class="muted text-xs">
                  ${escapeHtml(d.recebidoPorNome || '')}
                  ${d.notaEntrega ? ` · #${escapeHtml(d.notaEntrega)}` : ''}
                  ${d.temperaturaC != null ? ` · ${d.temperaturaC}°C` : ''}
                </div>
                <div style="display:flex;flex-wrap:wrap;gap:6px;margin-top:2px">
                  ${d.itens
                    .map(
                      (li) => `<span class="stk-pill ${li.condicao === 'rejected' ? 'danger' : li.condicao === 'damaged' || li.condicao === 'short' ? 'warn' : 'ok'}">
                        ${escapeHtml(li.codigoTag)}: +${formatQty(li.qtdRecebidaContagem)} ${escapeHtml(li.unidadeContagem)}
                        ${li.dataValidade ? ` (${escapeHtml(formatShortDate(li.dataValidade))})` : ''}
                      </span>`
                    )
                    .join('')}
                </div>
              </div>`
            )
            .join('');

    return `
      <form class="stk-card" id="stk-delivery-form">
        <h3 style="margin:0 0 10px;font-size:16px">🚚 ${escapeHtml(t('stkRecDelivTitle'))}</h3>
        <div class="stk-form-grid">
          ${
            canPurchase()
              ? `<div class="stk-field span-2">
                  <label>${escapeHtml(t('stkLinkPo'))}</label>
                  <select class="input" id="deliv-po-select">
                    <option value="">${escapeHtml(t('stkNoPo'))}</option>
                    ${openPos
                      .map(
                        (po) => `<option value="${escapeHtml(po.id)}" ${state.delivPoId === po.id ? 'selected' : ''}>${escapeHtml(po.fornecedorNome)} — ${formatMoney(po.totalEstimado, getCurrency())} (${po.itens.length} items)</option>`
                      )
                      .join('')}
                  </select>
                </div>`
              : ''
          }
          <div class="stk-field span-2">
            <label>${escapeHtml(t('stkSupplier'))} *</label>
            <select class="input" id="deliv-supplier-select" required>
              <option value="">${escapeHtml(t('stkSelectSupplier'))}</option>
              ${state.suppliers
                .map(
                  (s) => `<option value="${escapeHtml(s.id)}" ${state.delivSupplierId === s.id ? 'selected' : ''}>${escapeHtml(s.nome)}</option>`
                )
                .join('')}
            </select>
          </div>
          <div class="stk-field">
            <label>${escapeHtml(t('stkDeliveryNote'))}</label>
            <input class="input" type="text" id="deliv-note" value="${escapeHtml(state.delivNote)}" placeholder="DN-12345" />
          </div>
          <div class="stk-field">
            <label>${escapeHtml(t('stkTempC'))}</label>
            <input class="input" type="number" step="0.1" id="deliv-temp" value="${escapeHtml(state.delivTemp)}" placeholder="3.5" />
          </div>
        </div>

        <div class="mt-3">
          ${aiBoxHtml}
          ${unmatchedHtml}
          ${multiPickerHtml}
          ${linesHtml}
        </div>

        <button type="submit" class="btn btn-success btn-block mt-3" ${state.busy || !state.suppliers.length || !state.products.length ? 'disabled' : ''}>
          ${escapeHtml(state.busy ? t('stkSaving') : t('stkSaveDelivery'))}
        </button>
      </form>

      <div class="stk-card">
        <h3 style="margin:0 0 8px;font-size:16px">${escapeHtml(t('stkRecentDeliv'))}</h3>
        ${recentsHtml}
      </div>
    `;
  }

  function buildPoText(po) {
    const storeName = getSettings()?.nomeEstabelecimento || 'MesaDigital Pro';
    const lines = po.itens.map(
      (l) => `- [${l.codigoTag}] ${l.nome}: ${formatQty(l.qtdPedida)} ${l.unidadePedido} (${formatMoney(l.totalLinha, getCurrency())})`
    );
    return [
      `Purchase Order — ${po.fornecedorNome}`,
      `Date: ${formatShortDateTime(po.createdAt)}`,
      '',
      ...lines,
      '',
      `Total: ${formatMoney(po.totalEstimado, getCurrency())}`,
      storeName,
    ].join('\n');
  }

  function renderOrdersTab() {
    const actions = `
      <div class="stk-card">
        <button type="button" class="btn btn-primary btn-block" id="btn-gen-pos" ${state.busy ? 'disabled' : ''}>
          ${escapeHtml(t('stkGenPoBtn'))}
        </button>
        <button type="button" class="btn btn-outline btn-block btn-sm mt-2" id="btn-export-csv">
          ⬇ ${escapeHtml(t('stkExportCsv'))}
        </button>
      </div>
    `;

    if (!state.pos.length) {
      return `${actions}
        <div class="empty-state">
          <div class="empty-icon">🧾</div>
          <h3>${escapeHtml(t('stkNoPoTitle'))}</h3>
          <p>${escapeHtml(t('stkNoPoBody'))}</p>
        </div>`;
    }

    const cards = state.pos
      .map(
        (po) => `
        <div class="stk-card">
          <div class="stk-card-head">
            <div>
              <strong style="font-size:16px">${escapeHtml(po.fornecedorNome)}</strong>
              <div class="dim text-xs">${escapeHtml(formatShortDateTime(po.createdAt))}</div>
            </div>
            ${poStatusBadge(po.status)}
          </div>
          <div>
            ${po.itens
              .map(
                (l) => `
                <div class="stk-po-line">
                  <div>
                    <span class="stk-code-pill">${escapeHtml(l.codigoTag)}</span>
                    <span>${escapeHtml(l.nome)}</span>
                    ${
                      l.qtdRecebida > 0
                        ? `<div class="muted text-xs">${formatQty(l.qtdRecebida)} / ${formatQty(l.qtdPedida)} ${escapeHtml(l.unidadePedido)}</div>`
                        : ''
                    }
                  </div>
                  <span class="tabular" style="white-space:nowrap">
                    ${formatQty(l.qtdPedida)} ${escapeHtml(l.unidadePedido)} · <strong>${escapeHtml(formatMoney(l.totalLinha, getCurrency()))}</strong>
                  </span>
                </div>`
              )
              .join('')}
          </div>
          <div style="display:flex;justify-content:space-between;align-items:center;margin-top:10px;padding-top:8px;border-top:1px solid var(--border)">
            <strong class="tabular" style="font-size:16px">${escapeHtml(formatMoney(po.totalEstimado, getCurrency()))}</strong>
            <div style="display:flex;gap:6px;flex-wrap:wrap;justify-content:flex-end">
              ${
                po.status !== 'received'
                  ? `<button type="button" class="btn btn-outline btn-sm" data-receive-po="${escapeHtml(po.id)}">🚚 ${escapeHtml(t('stkReceiveThisPo'))}</button>`
                  : ''
              }
              ${
                isManager() && po.status === 'draft'
                  ? `<button type="button" class="btn btn-success btn-sm" data-po-status="approved" data-po-id="${escapeHtml(po.id)}">${escapeHtml(t('stkApprove'))}</button>`
                  : ''
              }
              ${
                isManager() && (po.status === 'draft' || po.status === 'approved')
                  ? `<button type="button" class="btn btn-primary btn-sm" data-po-status="sent" data-po-id="${escapeHtml(po.id)}">${escapeHtml(t('stkMarkSent'))}</button>`
                  : ''
              }
            </div>
          </div>
          <div style="display:flex;gap:12px;margin-top:10px;font-size:12px;font-weight:700;flex-wrap:wrap">
            <button type="button" class="btn btn-outline btn-sm" data-copy-po="${escapeHtml(po.id)}">${escapeHtml(state.copiedPoId === po.id ? t('stkCopied') : t('stkCopyText'))}</button>
            ${
              po.fornecedorEmail
                ? `<a class="btn btn-outline btn-sm" href="mailto:${encodeURIComponent(po.fornecedorEmail)}?subject=${encodeURIComponent('Purchase Order')}&body=${encodeURIComponent(buildPoText(po))}">${escapeHtml(t('stkEmailSupplier'))}</a>`
                : ''
            }
            ${
              isManager() && po.status === 'draft'
                ? `<button type="button" class="btn btn-danger btn-sm" data-del-po="${escapeHtml(po.id)}" style="margin-left:auto">${escapeHtml(t('stkDeleteDraft'))}</button>`
                : ''
            }
          </div>
        </div>`
      )
      .join('');

    return `${actions}${cards}`;
  }

  function renderSetupTab() {
    const subNav = `
      <div class="stk-frac-row mb-3">
        ${[
          ['zones', 'stkSetupZones'],
          ['suppliers', 'stkSetupSuppliers'],
          ['products', 'stkSetupProducts'],
          ['team', 'stkSetupTeam'],
        ]
          .map(
            ([k, lbl]) => `<button type="button" class="stk-chip-btn ${state.setupTab === k ? 'active' : ''}" data-setup-tab="${k}">${escapeHtml(t(lbl))}</button>`
          )
          .join('')}
      </div>
    `;

    if (state.setupTab === 'zones') {
      const ez = state.editZone;
      return `
        ${subNav}
        <form class="stk-card" id="stk-zone-form">
          <div class="stk-card-head">
            <h3 style="margin:0;font-size:15px">${escapeHtml(ez ? t('stkEdit') : t('stkAddZone'))}</h3>
            ${ez ? `<button type="button" class="stk-chip-btn" id="btn-cancel-zone">${escapeHtml(t('stkCancel'))}</button>` : ''}
          </div>
          <div class="stk-form-grid">
            <div class="stk-field">
              <label>${escapeHtml(t('stkName'))} *</label>
              <input class="input" name="nome" required value="${escapeHtml(ez?.nome || '')}" placeholder="Dry Store" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkOrder'))}</label>
              <input class="input" name="ordem" type="number" value="${escapeHtml(String(ez?.ordem ?? 10))}" />
            </div>
            <div class="stk-field span-2">
              <label>${escapeHtml(t('stkDesc'))}</label>
              <input class="input" name="descricao" value="${escapeHtml(ez?.descricao || '')}" />
            </div>
          </div>
          <button type="submit" class="btn btn-primary btn-block mt-2" ${state.busy ? 'disabled' : ''}>${escapeHtml(t('stkSave'))}</button>
          ${!state.zones.length ? `<button type="button" class="btn btn-outline btn-block btn-sm mt-2" id="btn-seed-zones">${escapeHtml(t('stkSeedZones'))}</button>` : ''}
        </form>
        <div class="stk-card">
          ${state.zones
            .map(
              (z) => `
              <div class="stk-po-line">
                <div>
                  <strong>${escapeHtml(z.nome)}</strong>
                  <div class="muted text-xs">${escapeHtml(t('stkProductsCount', { count: z.totalProdutos }))}</div>
                </div>
                <div style="display:flex;gap:6px">
                  <button type="button" class="btn btn-outline btn-sm" data-edit-zone="${escapeHtml(z.id)}">${escapeHtml(t('stkEdit'))}</button>
                  <button type="button" class="btn btn-danger btn-sm" data-del-zone="${escapeHtml(z.id)}">${escapeHtml(t('stkDelete'))}</button>
                </div>
              </div>`
            )
            .join('')}
        </div>
      `;
    }

    if (state.setupTab === 'suppliers') {
      const es = state.editSupplier;
      return `
        ${subNav}
        <form class="stk-card" id="stk-supplier-form">
          <div class="stk-card-head">
            <h3 style="margin:0;font-size:15px">${escapeHtml(es ? t('stkEdit') : t('stkAddSupplier'))}</h3>
            ${es ? `<button type="button" class="stk-chip-btn" id="btn-cancel-sup">${escapeHtml(t('stkCancel'))}</button>` : ''}
          </div>
          <div class="stk-form-grid">
            <div class="stk-field span-2">
              <label>${escapeHtml(t('stkName'))} *</label>
              <input class="input" name="nome" required value="${escapeHtml(es?.nome || '')}" placeholder="Fresh Dairy Ltd" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkEmail'))}</label>
              <input class="input" name="email" type="email" value="${escapeHtml(es?.email || '')}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkPhone'))}</label>
              <input class="input" name="telefone" value="${escapeHtml(es?.telefone || '')}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkLeadDays'))}</label>
              <input class="input" name="prazoDias" type="number" min="0" value="${escapeHtml(String(es?.prazoDias ?? 1))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkNotes'))}</label>
              <input class="input" name="observacoes" value="${escapeHtml(es?.observacoes || '')}" />
            </div>
          </div>
          <button type="submit" class="btn btn-primary btn-block mt-2" ${state.busy ? 'disabled' : ''}>${escapeHtml(t('stkSave'))}</button>
        </form>
        <div class="stk-card">
          ${state.suppliers
            .map(
              (s) => `
              <div class="stk-po-line">
                <div>
                  <strong>${escapeHtml(s.nome)}</strong>
                  <div class="muted text-xs">${escapeHtml([s.email, s.telefone, `${s.prazoDias}d`].filter(Boolean).join(' · '))}</div>
                </div>
                <div style="display:flex;gap:6px">
                  <button type="button" class="btn btn-outline btn-sm" data-edit-sup="${escapeHtml(s.id)}">${escapeHtml(t('stkEdit'))}</button>
                  <button type="button" class="btn btn-danger btn-sm" data-del-sup="${escapeHtml(s.id)}">${escapeHtml(t('stkDelete'))}</button>
                </div>
              </div>`
            )
            .join('')}
        </div>
      `;
    }

    if (state.setupTab === 'products') {
      const ep = state.editProduct;
      return `
        ${subNav}
        <form class="stk-card" id="stk-product-form">
          <div class="stk-card-head">
            <h3 style="margin:0;font-size:15px">${escapeHtml(ep ? t('stkEdit') : t('stkAddProduct'))}</h3>
            ${ep ? `<button type="button" class="stk-chip-btn" id="btn-cancel-prod">${escapeHtml(t('stkCancel'))}</button>` : ''}
          </div>
          <div class="stk-form-grid">
            <div class="stk-field">
              <label>${escapeHtml(t('stkCodeTag'))} *</label>
              <input class="input" name="codigoTag" required maxlength="12" value="${escapeHtml(ep?.codigoTag || '')}" placeholder="CF01" style="text-transform:uppercase" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkCategory'))}</label>
              <select class="input" name="categoria">
                ${CATEGORIES.map((c) => `<option value="${c}" ${(ep?.categoria || 'other') === c ? 'selected' : ''}>${c}</option>`).join('')}
              </select>
            </div>
            <div class="stk-field span-2">
              <label>${escapeHtml(t('stkName'))} *</label>
              <input class="input" name="nome" required value="${escapeHtml(ep?.nome || '')}" placeholder="Oat Milk 1L" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkSubZones'))} *</label>
              <select class="input" name="zonaId" required>
                ${state.zones.map((z) => `<option value="${escapeHtml(z.id)}" ${ep?.zonaId === z.id ? 'selected' : ''}>${escapeHtml(z.nome)}</option>`).join('')}
              </select>
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkSupplier'))}</label>
              <select class="input" name="fornecedorId">
                <option value="">—</option>
                ${state.suppliers.map((s) => `<option value="${escapeHtml(s.id)}" ${ep?.fornecedorId === s.id ? 'selected' : ''}>${escapeHtml(s.nome)}</option>`).join('')}
              </select>
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkBrand'))}</label>
              <input class="input" name="marca" value="${escapeHtml(ep?.marca || '')}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkUnitCost'))}</label>
              <input class="input" name="custoUnitario" type="number" step="0.01" min="0" value="${escapeHtml(String(ep?.custoUnitario ?? 0))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkCountUnit'))}</label>
              <input class="input" name="unidadeContagem" value="${escapeHtml(ep?.unidadeContagem || 'unit')}" placeholder="bottle / box" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkOrderUnit'))}</label>
              <input class="input" name="unidadePedido" value="${escapeHtml(ep?.unidadePedido || 'case')}" placeholder="case" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkConvFactor'))}</label>
              <input class="input" name="fatorConversao" type="number" step="any" min="0.001" value="${escapeHtml(String(ep?.fatorConversao ?? 1))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkShelfDepth'))}</label>
              <input class="input" name="profundidadePrateleira" type="number" min="1" value="${escapeHtml(String(ep?.profundidadePrateleira ?? 1))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkMinStock'))}</label>
              <input class="input" name="estoqueMinimo" type="number" step="any" min="0" value="${escapeHtml(String(ep?.estoqueMinimo ?? 0))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkTargetStock'))}</label>
              <input class="input" name="estoqueAlvo" type="number" step="any" min="0" value="${escapeHtml(String(ep?.estoqueAlvo ?? 0))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkSafetyMargin'))}</label>
              <input class="input" name="margemSeguranca" type="number" step="any" min="0" value="${escapeHtml(String(ep?.margemSeguranca ?? 0))}" />
            </div>
            <div class="stk-field">
              <label>${escapeHtml(t('stkCurrentStock', { qty: '' }).replace(':', '').trim())}</label>
              <input class="input" name="estoqueAtual" type="number" step="any" min="0" value="${escapeHtml(String(ep?.estoqueAtual ?? 0))}" />
            </div>
            <div class="stk-field span-2">
              <label>${escapeHtml(t('stkVisualHints'))}</label>
              <textarea class="input" name="dicasVisuais" placeholder="Brown cardboard box with CF01 written on front">${escapeHtml(ep?.dicasVisuais || '')}</textarea>
            </div>
            <div class="span-2" style="display:flex;flex-direction:column;gap:6px;font-size:13px">
              <label style="display:flex;align-items:center;gap:8px;cursor:pointer">
                <input type="checkbox" name="etiquetaManuscrita" ${ep?.etiquetaManuscrita ? 'checked' : ''} />
                ${escapeHtml(t('stkHandwritten'))}
              </label>
              <label style="display:flex;align-items:center;gap:8px;cursor:pointer">
                <input type="checkbox" name="permiteFracaoAberta" ${ep?.permiteFracaoAberta !== false ? 'checked' : ''} />
                ${escapeHtml(t('stkAllowOpen'))}
              </label>
              <label style="display:flex;align-items:center;gap:8px;cursor:pointer">
                <input type="checkbox" name="arredondarPedido" ${ep?.arredondarPedido !== false ? 'checked' : ''} />
                ${escapeHtml(t('stkRoundUp'))}
              </label>
            </div>
          </div>
          <button type="submit" class="btn btn-primary btn-block mt-3" ${state.busy || !state.zones.length ? 'disabled' : ''}>${escapeHtml(t('stkSave'))}</button>
        </form>
        <div class="stk-card">
          ${state.products
            .map(
              (p) => `
              <div class="stk-po-line">
                <div>
                  <span class="stk-code-pill">${escapeHtml(p.codigoTag)}</span>
                  <strong>${escapeHtml(p.nome)}</strong>
                  <div class="muted text-xs">${escapeHtml(p.zonaNome || '')} · ${formatQty(p.estoqueAtual)} / ${formatQty(p.estoqueAlvo)} ${escapeHtml(p.unidadeContagem)}</div>
                </div>
                <div style="display:flex;gap:6px">
                  <button type="button" class="btn btn-outline btn-sm" data-edit-prod="${escapeHtml(p.id)}">${escapeHtml(t('stkEdit'))}</button>
                  <button type="button" class="btn btn-danger btn-sm" data-del-prod="${escapeHtml(p.id)}">${escapeHtml(t('stkDelete'))}</button>
                </div>
              </div>`
            )
            .join('')}
        </div>
      `;
    }

    // Team access tab
    const callerRole = getUser()?.perfil || '';
    return `
      ${subNav}
      <div class="stk-card">
        <h3 style="margin:0 0 4px;font-size:16px">${escapeHtml(t('stkTeamAccessTitle'))}</h3>
        <p class="muted text-xs" style="margin:0 0 12px">${escapeHtml(t('stkTeamAccessHint'))}</p>
        ${state.team
          .map((m) => {
            const lockedAdmin = callerRole === 'gerente' && m.perfil === 'admin';
            const assignedZones = Array.isArray(m.estoqueZonasPermitidas) ? m.estoqueZonasPermitidas : [];
            const hasAllZones = assignedZones.includes('*');
            return `
            <div style="padding:10px 0;border-bottom:1px solid var(--border-subtle)">
              <div class="stk-switch-row" style="padding:0;border-bottom:none">
                <div>
                  <strong>${escapeHtml(m.nome)}</strong>
                  <div class="muted text-xs">${escapeHtml(m.cargoNome || formatRoleLabel(m.perfil))} · ${escapeHtml(m.email)}</div>
                  ${m.alwaysAllowed ? `<span class="stk-pill ok" style="margin-top:4px">${escapeHtml(t('stkAlwaysOn'))}</span>` : ''}
                  ${lockedAdmin ? `<div class="muted text-xs" style="margin-top:4px">${escapeHtml(t('stkLockedAdmin'))}</div>` : ''}
                </div>
                <button
                  type="button"
                  class="stk-toggle ${m.acessoEstoque ? 'on' : ''}"
                  data-team-toggle="${escapeHtml(m.id)}"
                  data-team-next="${m.acessoEstoque ? '0' : '1'}"
                  ${m.alwaysAllowed || lockedAdmin ? 'disabled' : ''}
                  aria-label="${escapeHtml(m.nome)}"
                ></button>
              </div>
              ${
                !m.alwaysAllowed && m.acessoEstoque && !lockedAdmin
                  ? `
                  <div style="margin-top:8px">
                    <div class="muted text-xs" style="margin-bottom:6px">${escapeHtml(t('stkAllowedZonesHint'))}</div>
                    <div style="display:flex;flex-wrap:wrap;gap:6px">
                      <button
                        type="button"
                        class="stk-chip-btn ${hasAllZones ? 'active' : ''}"
                        data-team-zone-all="${escapeHtml(m.id)}"
                      >${escapeHtml(t('stkAllZones'))}</button>
                      ${state.zones
                        .map((z) => {
                          const zSelected = !hasAllZones && assignedZones.includes(z.id);
                          return `<button
                            type="button"
                            class="stk-chip-btn ${zSelected ? 'active' : ''}"
                            data-team-zone-item="${escapeHtml(m.id)}"
                            data-zone-id="${escapeHtml(z.id)}"
                          >${escapeHtml(z.nome)}</button>`;
                        })
                        .join('')}
                    </div>
                    ${
                      !hasAllZones && assignedZones.length === 0
                        ? `<div class="text-xs" style="margin-top:6px;color:#FBBF24">${escapeHtml(t('stkNoZonesAssignedHint'))}</div>`
                        : ''
                    }
                  </div>`
                  : ''
              }
            </div>`;
          })
          .join('')}
      </div>
    `;
  }

  function render() {
    if (!mounted || !root) return;

    const errHtml = state.error ? `<div class="error-box mb-3">${escapeHtml(state.error)}</div>` : '';
    const loader = state.loading
      ? `<div class="empty-state"><div class="boot-spinner" style="margin:0 auto 12px"></div><p>${escapeHtml(t('loading'))}</p></div>`
      : '';

    let content = '';
    if (state.loading && !state.dashboard && !state.activeZone) {
      content = loader;
    } else if (state.subTab === 'zones' && state.activeZone) {
      content = renderZoneStocktake();
    } else if (state.subTab === 'zones') {
      content = renderZonesTab();
    } else if (state.subTab === 'expiry') {
      content = renderExpiryTab();
    } else if (state.subTab === 'deliveries') {
      content = renderDeliveriesTab();
    } else if (state.subTab === 'orders') {
      content = renderOrdersTab();
    } else if (state.subTab === 'setup') {
      content = renderSetupTab();
    }

    root.innerHTML = `
      <section class="view-section">
        ${!state.activeZone ? renderSubTabs() : ''}
        ${errHtml}
        ${content}
      </section>
    `;

    bindEvents();
    if (state.cameraOpen && cameraStream) {
      const video = root.querySelector('#stk-video');
      if (video && video.srcObject !== cameraStream) {
        video.srcObject = cameraStream;
        video.play().catch(() => {});
      }
    }
  }

  async function handleFiles(fileList) {
    const files = Array.from(fileList || []).slice(0, Math.max(0, 4 - state.photos.length));
    for (const f of files) {
      try {
        const compressed = await compressShelfPhoto(f);
        state.photos.push(compressed);
      } catch {
        toast('Could not read photo', 'error');
      }
    }
    render();
  }

  async function openCamera() {
    if (!navigator.mediaDevices?.getUserMedia) {
      state.error = 'Camera not available here. Use Phone camera button.';
      render();
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 960 } },
        audio: false,
      });
      cameraStream = stream;
      const track = stream.getVideoTracks()[0];
      const caps = track?.getCapabilities?.();
      state.torchSupported = Boolean(caps?.torch);
      state.cameraOpen = true;
      state.error = '';
      render();
    } catch {
      state.error = 'Camera permission denied. Use Phone camera or Gallery button.';
      render();
    }
  }

  async function snapPhoto() {
    const video = root?.querySelector('#stk-video');
    if (!video || !video.videoWidth || state.photos.length >= 4) return;
    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
    canvas.getContext('2d').drawImage(video, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise((r) => canvas.toBlob(r, 'image/jpeg', 0.85));
    if (blob) {
      const compressed = await compressShelfPhoto(blob);
      state.photos.push(compressed);
    }
    stopCamera();
    render();
  }

  async function runAnalyseAi() {
    if (!state.photos.length || !state.activeZone) return;
    if (!navigator.onLine) {
      await queueStockPhotos(state.activeZone.id, state.sessionDetail?.sessionId, state.photos);
      state.photos = [];
      state.queuedBatches = await getQueuedStockBatches(state.activeZone.id).catch(() => []);
      toast(t('stkQueuedToast'), 'info');
      render();
      return;
    }
    state.busy = true;
    state.error = '';
    render();
    try {
      const detail = await analyzeShelfPhotos(
        state.activeZone.id,
        state.photos.map((p) => ({ mimeType: p.mimeType, base64: p.base64 })),
        state.sessionDetail?.sessionId || null
      );
      state.photos = [];
      state.sessionDetail = detail;
      initEditsFromDetail(detail);
      state.zoneMode = 'review';
    } catch (err) {
      if (err?.status === 0) {
        await queueStockPhotos(state.activeZone.id, state.sessionDetail?.sessionId, state.photos);
        state.photos = [];
        state.queuedBatches = await getQueuedStockBatches(state.activeZone.id).catch(() => []);
        toast(t('stkQueuedToast'), 'info');
      } else {
        state.error = err?.message || 'AI analysis failed';
      }
    } finally {
      state.busy = false;
      render();
    }
  }

  async function saveSession(complete) {
    if (!state.sessionDetail?.sessionId) return;
    state.busy = true;
    state.error = '';
    render();
    try {
      const items = Object.entries(state.edits).map(([itemId, e]) => ({
        itemId,
        finalFechadas: Number(e.closed) || 0,
        finalFracaoAberta: Number(e.open) || 0,
        ocultasFundo: Number(e.hidden) || 0,
        revisado: complete ? true : Boolean(e.confirmed),
      }));
      await patchStockSession(state.sessionDetail.sessionId, { complete, items });
      toast(complete ? t('stkCompletedToast') : t('stkDraftSaved'), 'success');
      if (complete) {
        state.activeZone = null;
        state.sessionDetail = null;
        await loadAllData();
      }
    } catch (err) {
      state.error = err?.message || t('networkError');
    } finally {
      state.busy = false;
      render();
    }
  }

  function bindEvents() {
    root.querySelectorAll('[data-stk-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        stopCamera();
        state.activeZone = null;
        state.subTab = btn.getAttribute('data-stk-tab');
        state.error = '';
        loadAllData();
      });
    });

    root.querySelector('[data-goto-expiry]')?.addEventListener('click', () => {
      state.subTab = 'expiry';
      loadAllData();
    });

    root.querySelectorAll('#btn-seed-zones').forEach((btn) => {
      btn.addEventListener('click', async () => {
        state.busy = true;
        render();
        try {
          await seedStarterStockZones();
          await loadAllData();
        } catch (err) {
          state.error = err?.message || t('networkError');
        } finally {
          state.busy = false;
          render();
        }
      });
    });

    root.querySelectorAll('[data-open-zone]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const zId = btn.getAttribute('data-open-zone');
        const z = (state.dashboard?.zones || []).find((x) => x.id === zId);
        if (z) openZoneStocktake(z);
      });
    });

    root.querySelector('#btn-back-zones')?.addEventListener('click', () => {
      stopCamera();
      state.activeZone = null;
      state.sessionDetail = null;
      loadAllData();
    });

    root.querySelector('#btn-open-cam')?.addEventListener('click', openCamera);
    root.querySelector('#btn-close-cam')?.addEventListener('click', () => {
      stopCamera();
      render();
    });
    root.querySelector('#btn-snap-photo')?.addEventListener('click', snapPhoto);
    root.querySelector('#btn-toggle-torch')?.addEventListener('click', async () => {
      const tr = cameraStream?.getVideoTracks()[0];
      if (!tr) return;
      try {
        await tr.applyConstraints({ advanced: [{ torch: !state.torchOn }] });
        state.torchOn = !state.torchOn;
        render();
      } catch {
        // Not supported
      }
    });
    root.querySelector('#stk-file-cam')?.addEventListener('change', (e) => handleFiles(e.target.files));
    root.querySelector('#stk-file-gallery')?.addEventListener('change', (e) => handleFiles(e.target.files));
    root.querySelectorAll('[data-rm-photo]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-rm-photo');
        state.photos = state.photos.filter((p) => p.id !== id);
        render();
      });
    });
    root.querySelector('#btn-analyse-ai')?.addEventListener('click', runAnalyseAi);
    root.querySelector('#btn-flush-queue')?.addEventListener('click', syncOffline);
    root.querySelector('#btn-goto-review')?.addEventListener('click', () => {
      state.zoneMode = 'review';
      render();
    });
    root.querySelector('#btn-add-more-photos')?.addEventListener('click', () => {
      state.zoneMode = 'capture';
      render();
    });
    root.querySelector('#btn-manual-count')?.addEventListener('click', async () => {
      state.busy = true;
      state.error = '';
      render();
      try {
        const detail = await startManualStockSession(state.activeZone.id);
        state.sessionDetail = detail;
        initEditsFromDetail(detail);
        state.zoneMode = 'review';
      } catch (err) {
        state.error = err?.message || t('networkError');
      } finally {
        state.busy = false;
        render();
      }
    });

    // Review item controls
    root.querySelectorAll('[data-toggle-confirm]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-toggle-confirm');
        if (!state.edits[id]) return;
        state.edits[id].confirmed = !state.edits[id].confirmed;
        render();
      });
    });
    root.querySelectorAll('[data-step]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-item');
        const field = btn.getAttribute('data-field');
        const delta = Number(btn.getAttribute('data-step'));
        if (!state.edits[id]) return;
        state.edits[id][field] = Math.max(0, Math.round(((Number(state.edits[id][field]) || 0) + delta) * 1000) / 1000);
        render();
      });
    });
    root.querySelectorAll('[data-num]').forEach((inp) => {
      inp.addEventListener('change', () => {
        const id = inp.getAttribute('data-item');
        const field = inp.getAttribute('data-num');
        if (!state.edits[id]) return;
        state.edits[id][field] = Math.max(0, parseFloat(inp.value) || 0);
        render();
      });
    });
    root.querySelectorAll('[data-frac]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-item');
        if (!state.edits[id]) return;
        state.edits[id].open = Number(btn.getAttribute('data-frac')) || 0;
        render();
      });
    });
    root.querySelector('#btn-save-draft')?.addEventListener('click', () => saveSession(false));
    root.querySelector('#btn-complete-session')?.addEventListener('click', () => saveSession(true));

    // Deliveries & Expiry
    root.querySelectorAll('[data-batch-act]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-batch-id');
        const act = btn.getAttribute('data-batch-act');
        try {
          await updateStockBatchStatus(id, act);
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });

    root.querySelector('#deliv-po-select')?.addEventListener('change', (e) => {
      const poId = e.target.value;
      state.delivPoId = poId;
      if (poId) {
        const po = state.pos.find((p) => p.id === poId);
        if (po) {
          state.delivSupplierId = po.fornecedorId;
          state.delivLines = po.itens.map((l) => ({
            produtoId: l.produtoId,
            quantidade: String(Math.max(0, l.qtdPedida - l.qtdRecebida) || l.qtdPedida),
            modoUnidade: 'order',
            dataValidade: '',
            lote: '',
            condicao: 'ok',
          }));
        }
      }
      render();
    });
    root.querySelector('#deliv-supplier-select')?.addEventListener('change', (e) => {
      state.delivSupplierId = e.target.value;
    });
    root.querySelector('#deliv-note')?.addEventListener('input', (e) => {
      state.delivNote = e.target.value;
    });
    root.querySelector('#deliv-temp')?.addEventListener('input', (e) => {
      state.delivTemp = e.target.value;
    });
    async function handleInvoicePhotoSelect(files) {
      const list = Array.from(files || []);
      for (const f of list) {
        if (state.delivPhotos.length >= 4) break;
        try {
          const compressed = await compressShelfPhoto(f);
          state.delivPhotos.push(compressed);
        } catch (err) {
          toast(err?.message || 'Image error', 'error');
        }
      }
      render();
    }
    root.querySelector('#deliv-cam-input')?.addEventListener('change', (e) => handleInvoicePhotoSelect(e.target.files));
    root.querySelector('#deliv-gal-input')?.addEventListener('change', (e) => handleInvoicePhotoSelect(e.target.files));
    root.querySelectorAll('[data-rm-deliv-photo]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-rm-deliv-photo'));
        state.delivPhotos.splice(idx, 1);
        render();
      });
    });
    root.querySelector('#btn-deliv-scan-ai')?.addEventListener('click', async () => {
      if (state.delivPhotos.length === 0 || state.delivAiBusy) return;
      state.delivAiBusy = true;
      state.error = '';
      render();
      try {
        const res = await analyzeStockInvoice({
          photos: state.delivPhotos.map((p) => ({ mimeType: p.mimeType, base64: p.base64 })),
        });
        if (res.matchedSupplierId) state.delivSupplierId = res.matchedSupplierId;
        if (res.deliveryNoteNumber) state.delivNote = res.deliveryNoteNumber;
        if (res.temperatureC != null) state.delivTemp = String(res.temperatureC);
        if (Array.isArray(res.matchedLines) && res.matchedLines.length > 0) {
          state.delivLines = res.matchedLines.map((m) => ({
            produtoId: m.produtoId,
            quantidade: String(m.quantidade),
            modoUnidade: m.modoUnidade || 'order',
            dataValidade: m.dataValidade || '',
            lote: m.lote || '',
            condicao: m.condicao || 'ok',
            custoAtual: m.custoAtual,
            precoNota: res.canPurchase && m.precoNota > 0 ? String(m.precoNota) : '',
            atualizarCusto: false,
          }));
        }
        state.delivUnmatched = (res.unmatchedLines || []).map((u, i) => ({
          uid: `u-${Date.now()}-${i}`,
          rawDescription: u.rawDescription,
          quantidade: u.quantidade,
          unitLabel: u.unitLabel || 'case',
          dataValidade: u.dataValidade || '',
          lote: u.lote || '',
          precoNota: res.canPurchase ? u.precoNota : null,
        }));
        const supHint = !res.matchedSupplierId && res.supplierNameRaw ? ` (${res.supplierNameRaw})` : '';
        state.delivAiSummary = `AI: ${res.matchedLines?.length || 0} matched, ${state.delivUnmatched.length} to review${supHint}`;
      } catch (err) {
        state.error = err?.message || t('networkError');
      } finally {
        state.delivAiBusy = false;
        render();
      }
    });
    root.querySelectorAll('[data-u-link]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const uid = btn.getAttribute('data-u-link');
        state.delivLinkUid = state.delivLinkUid === uid ? null : uid;
        state.delivQuickUid = null;
        render();
      });
    });
    root.querySelectorAll('[data-u-create]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const uid = btn.getAttribute('data-u-create');
        state.delivQuickUid = state.delivQuickUid === uid ? null : uid;
        state.delivLinkUid = null;
        render();
      });
    });
    root.querySelectorAll('[data-u-ignore]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const uid = btn.getAttribute('data-u-ignore');
        state.delivUnmatched = state.delivUnmatched.filter((x) => x.uid !== uid);
        render();
      });
    });
    root.querySelectorAll('[data-u-link-confirm]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const uid = btn.getAttribute('data-u-link-confirm');
        const sel = root.querySelector(`#u-link-select-${uid}`);
        const item = state.delivUnmatched.find((x) => x.uid === uid);
        const prod = state.products.find((p) => p.id === sel?.value);
        if (!item || !prod) return;
        state.delivLines.push({
          produtoId: prod.id,
          quantidade: String(item.quantidade || 1),
          modoUnidade: 'order',
          dataValidade: item.dataValidade || '',
          lote: item.lote || '',
          condicao: 'ok',
          custoAtual: canPurchase() ? prod.custoUnitario : null,
          precoNota: canPurchase() && item.precoNota ? String(item.precoNota) : '',
          atualizarCusto: false,
        });
        state.delivUnmatched = state.delivUnmatched.filter((x) => x.uid !== uid);
        state.delivLinkUid = null;
        render();
      });
    });
    root.querySelectorAll('[data-u-qc-save]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const uid = btn.getAttribute('data-u-qc-save');
        const item = state.delivUnmatched.find((x) => x.uid === uid);
        if (!item) return;
        const tag = root.querySelector(`#u-qc-tag-${uid}`)?.value?.trim()?.toUpperCase();
        const zoneId = root.querySelector(`#u-qc-zone-${uid}`)?.value;
        const nome = root.querySelector(`#u-qc-name-${uid}`)?.value?.trim();
        const orderUnit = root.querySelector(`#u-qc-unit-${uid}`)?.value?.trim() || 'case';
        const cost = parseFloat(root.querySelector(`#u-qc-cost-${uid}`)?.value || '0') || 0;
        if (!tag || !zoneId || !nome) {
          toast('Fill tag, zone, and name', 'error');
          return;
        }
        try {
          const createdRes = await createStockProduct({
            zonaId: zoneId,
            fornecedorId: state.delivSupplierId || null,
            codigoTag: tag,
            nome,
            unidadeContagem: 'unit',
            unidadePedido: orderUnit,
            fatorConversao: 1,
            custoUnitario: cost,
            estoqueMinimo: 0,
            estoqueAlvo: 0,
            estoqueAtual: 0,
          });
          state.products = await getStockProducts();
          const newId = createdRes?.id || state.products.find((p) => p.codigoTag === tag)?.id;
          if (newId) {
            state.delivLines.push({
              produtoId: newId,
              quantidade: String(item.quantidade || 1),
              modoUnidade: 'order',
              dataValidade: item.dataValidade || '',
              lote: item.lote || '',
              condicao: 'ok',
            });
          }
          state.delivUnmatched = state.delivUnmatched.filter((x) => x.uid !== uid);
          state.delivQuickUid = null;
          render();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });
    root.querySelector('#btn-toggle-multi')?.addEventListener('click', () => {
      state.delivMultiOpen = !state.delivMultiOpen;
      render();
    });
    root.querySelector('#deliv-multi-search')?.addEventListener('input', (e) => {
      const pos = e.target.selectionStart || e.target.value.length;
      state.delivMultiSearch = e.target.value;
      render();
      const inp = root.querySelector('#deliv-multi-search');
      if (inp) {
        inp.focus();
        inp.setSelectionRange(pos, pos);
      }
    });
    root.querySelectorAll('[data-multi-chk]').forEach((chk) => {
      chk.addEventListener('change', () => {
        const pid = chk.getAttribute('data-multi-chk');
        state.delivMultiChecked[pid] = chk.checked;
        render();
      });
    });
    root.querySelector('#btn-multi-add')?.addEventListener('click', () => {
      const existing = new Set(state.delivLines.map((l) => l.produtoId));
      const picked = state.products.filter((p) => state.delivMultiChecked[p.id] && !existing.has(p.id));
      picked.forEach((p) => {
        state.delivLines.push({
          produtoId: p.id,
          quantidade: '1',
          modoUnidade: 'order',
          dataValidade: '',
          lote: '',
          condicao: 'ok',
        });
      });
      state.delivMultiChecked = {};
      state.delivMultiOpen = false;
      render();
    });
    root.querySelectorAll('[data-dline-cost-chk]').forEach((chk) => {
      chk.addEventListener('change', () => {
        const idx = Number(chk.getAttribute('data-dline-cost-chk'));
        if (state.delivLines[idx]) state.delivLines[idx].atualizarCusto = chk.checked;
        render();
      });
    });
    root.querySelectorAll('[data-rm-dline]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-rm-dline'));
        state.delivLines.splice(idx, 1);
        render();
      });
    });
    root.querySelectorAll('[data-dline-field]').forEach((el) => {
      const evt = el.tagName === 'SELECT' || el.type === 'date' ? 'change' : 'input';
      el.addEventListener(evt, () => {
        const idx = Number(el.getAttribute('data-dline-idx'));
        const field = el.getAttribute('data-dline-field');
        if (state.delivLines[idx]) state.delivLines[idx][field] = el.value;
      });
    });
    root.querySelectorAll('[data-dline-unit]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-dline-idx'));
        if (state.delivLines[idx]) state.delivLines[idx].modoUnidade = btn.getAttribute('data-dline-unit');
        render();
      });
    });
    root.querySelector('#stk-delivery-form')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.delivSupplierId) return;
      if (state.delivUnmatched.length > 0) {
        state.error = t('stkInvResolveFirst');
        render();
        return;
      }
      state.busy = true;
      state.error = '';
      render();
      try {
        const purchaseAllowed = canPurchase();
        await createStockDelivery({
          fornecedorId: state.delivSupplierId,
          pedidoCompraId: state.delivPoId || null,
          notaEntrega: state.delivNote || null,
          temperaturaC: state.delivTemp !== '' ? parseFloat(state.delivTemp) : null,
          observacoes: state.delivObs || null,
          itens: state.delivLines.map((l) => {
            const parsedCost = purchaseAllowed && l.atualizarCusto ? parseFloat(l.precoNota || '0') : null;
            return {
              produtoId: l.produtoId,
              quantidade: parseFloat(l.quantidade) || 0,
              modoUnidade: l.modoUnidade,
              dataValidade: l.dataValidade || null,
              lote: l.lote || null,
              condicao: l.condicao,
              atualizarCusto: Boolean(purchaseAllowed && l.atualizarCusto && parsedCost > 0),
              novoCustoUnitario: parsedCost > 0 ? parsedCost : null,
            };
          }),
        });
        toast(t('stkDeliverySaved'), 'success');
        state.delivPoId = '';
        state.delivNote = '';
        state.delivTemp = '';
        state.delivLines = [];
        state.delivPhotos = [];
        state.delivUnmatched = [];
        state.delivAiSummary = '';
        await loadAllData();
      } catch (err) {
        state.error = err?.message || t('networkError');
      } finally {
        state.busy = false;
        render();
      }
    });

    // Purchase Orders
    root.querySelector('#btn-gen-pos')?.addEventListener('click', async () => {
      state.busy = true;
      state.error = '';
      render();
      try {
        const res = await generatePurchaseOrders();
        if (res?.message) toast(res.message, 'info');
        else toast(`Created ${res?.createdIds?.length || 0} PO(s)`, 'success');
        await loadAllData();
      } catch (err) {
        state.error = err?.message || t('networkError');
      } finally {
        state.busy = false;
        render();
      }
    });
    root.querySelector('#btn-export-csv')?.addEventListener('click', async () => {
      try {
        const blob = await downloadPurchaseOrdersCsv();
        downloadBlob(blob, 'purchase-orders.csv');
      } catch (err) {
        toast(err?.message || t('networkError'), 'error');
      }
    });
    root.querySelectorAll('[data-po-status]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        try {
          await updatePurchaseOrderStatus(btn.getAttribute('data-po-id'), btn.getAttribute('data-po-status'));
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });
    root.querySelectorAll('[data-del-po]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        try {
          await deletePurchaseOrder(btn.getAttribute('data-del-po'));
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });
    root.querySelectorAll('[data-receive-po]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const poId = btn.getAttribute('data-receive-po');
        const po = state.pos.find((p) => p.id === poId);
        if (po) {
          state.delivPoId = po.id;
          state.delivSupplierId = po.fornecedorId;
          state.delivLines = po.itens.map((l) => ({
            produtoId: l.produtoId,
            quantidade: String(Math.max(0, l.qtdPedida - l.qtdRecebida) || l.qtdPedida),
            modoUnidade: 'order',
            dataValidade: '',
            lote: '',
            condicao: 'ok',
          }));
          state.subTab = 'deliveries';
          loadAllData();
        }
      });
    });
    root.querySelectorAll('[data-copy-po]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-copy-po');
        const po = state.pos.find((p) => p.id === id);
        if (!po) return;
        await navigator.clipboard?.writeText(buildPoText(po)).catch(() => {});
        state.copiedPoId = id;
        render();
        setTimeout(() => {
          state.copiedPoId = null;
          render();
        }, 1800);
      });
    });

    // Setup tab
    root.querySelectorAll('[data-setup-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.setupTab = btn.getAttribute('data-setup-tab');
        state.editZone = null;
        state.editSupplier = null;
        state.editProduct = null;
        render();
      });
    });

    root.querySelector('#btn-cancel-zone')?.addEventListener('click', () => { state.editZone = null; render(); });
    root.querySelector('#btn-cancel-sup')?.addEventListener('click', () => { state.editSupplier = null; render(); });
    root.querySelector('#btn-cancel-prod')?.addEventListener('click', () => { state.editProduct = null; render(); });

    root.querySelectorAll('[data-edit-zone]').forEach((b) => b.addEventListener('click', () => {
      state.editZone = state.zones.find((z) => z.id === b.getAttribute('data-edit-zone')) || null;
      render();
    }));
    root.querySelectorAll('[data-del-zone]').forEach((b) => b.addEventListener('click', async () => {
      try { await deleteStockZone(b.getAttribute('data-del-zone')); await loadAllData(); }
      catch (err) { toast(err?.message || t('networkError'), 'error'); }
    }));
    root.querySelector('#stk-zone-form')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const payload = { nome: fd.get('nome'), descricao: fd.get('descricao') || null, ordem: Number(fd.get('ordem') || 0) };
      try {
        if (state.editZone) await updateStockZone(state.editZone.id, payload);
        else await createStockZone(payload);
        state.editZone = null;
        await loadAllData();
      } catch (err) { state.error = err?.message || t('networkError'); render(); }
    });

    root.querySelectorAll('[data-edit-sup]').forEach((b) => b.addEventListener('click', () => {
      state.editSupplier = state.suppliers.find((s) => s.id === b.getAttribute('data-edit-sup')) || null;
      render();
    }));
    root.querySelectorAll('[data-del-sup]').forEach((b) => b.addEventListener('click', async () => {
      try { await deleteStockSupplier(b.getAttribute('data-del-sup')); await loadAllData(); }
      catch (err) { toast(err?.message || t('networkError'), 'error'); }
    }));
    root.querySelector('#stk-supplier-form')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const payload = {
        nome: fd.get('nome'),
        email: fd.get('email') || null,
        telefone: fd.get('telefone') || null,
        prazoDias: Number(fd.get('prazoDias') || 1),
        observacoes: fd.get('observacoes') || null,
      };
      try {
        if (state.editSupplier) await updateStockSupplier(state.editSupplier.id, payload);
        else await createStockSupplier(payload);
        state.editSupplier = null;
        await loadAllData();
      } catch (err) { state.error = err?.message || t('networkError'); render(); }
    });

    root.querySelectorAll('[data-edit-prod]').forEach((b) => b.addEventListener('click', () => {
      state.editProduct = state.products.find((p) => p.id === b.getAttribute('data-edit-prod')) || null;
      render();
    }));
    root.querySelectorAll('[data-del-prod]').forEach((b) => b.addEventListener('click', async () => {
      try { await deleteStockProduct(b.getAttribute('data-del-prod')); await loadAllData(); }
      catch (err) { toast(err?.message || t('networkError'), 'error'); }
    }));
    root.querySelector('#stk-product-form')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const payload = {
        codigoTag: String(fd.get('codigoTag') || '').toUpperCase().trim(),
        nome: fd.get('nome'),
        zonaId: fd.get('zonaId'),
        fornecedorId: fd.get('fornecedorId') || null,
        marca: fd.get('marca') || null,
        categoria: fd.get('categoria') || 'other',
        dicasVisuais: fd.get('dicasVisuais') || null,
        unidadeContagem: fd.get('unidadeContagem') || 'unit',
        unidadePedido: fd.get('unidadePedido') || 'case',
        fatorConversao: parseFloat(fd.get('fatorConversao')) || 1,
        profundidadePrateleira: Number(fd.get('profundidadePrateleira') || 1),
        estoqueMinimo: parseFloat(fd.get('estoqueMinimo')) || 0,
        estoqueAlvo: parseFloat(fd.get('estoqueAlvo')) || 0,
        margemSeguranca: parseFloat(fd.get('margemSeguranca')) || 0,
        custoUnitario: parseFloat(fd.get('custoUnitario')) || 0,
        estoqueAtual: parseFloat(fd.get('estoqueAtual')) || 0,
        etiquetaManuscrita: Boolean(fd.get('etiquetaManuscrita')),
        permiteFracaoAberta: Boolean(fd.get('permiteFracaoAberta')),
        arredondarPedido: Boolean(fd.get('arredondarPedido')),
      };
      try {
        if (state.editProduct) await updateStockProduct(state.editProduct.id, payload);
        else await createStockProduct(payload);
        state.editProduct = null;
        await loadAllData();
      } catch (err) { state.error = err?.message || t('networkError'); render(); }
    });

    root.querySelectorAll('[data-team-toggle]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const userId = btn.getAttribute('data-team-toggle');
        const next = btn.getAttribute('data-team-next') === '1';
        const member = state.team.find((m) => m.id === userId);
        try {
          await toggleStockTeamAccess(userId, {
            acessoEstoque: next,
            estoqueZonasPermitidas: member?.estoqueZonasPermitidas || [],
          });
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });

    root.querySelectorAll('[data-team-zone-all]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const userId = btn.getAttribute('data-team-zone-all');
        const member = state.team.find((m) => m.id === userId);
        const cur = Array.isArray(member?.estoqueZonasPermitidas) ? member.estoqueZonasPermitidas : [];
        const nextZones = cur.includes('*') ? [] : ['*'];
        try {
          await toggleStockTeamAccess(userId, {
            acessoEstoque: true,
            estoqueZonasPermitidas: nextZones,
          });
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });

    root.querySelectorAll('[data-team-zone-item]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const userId = btn.getAttribute('data-team-zone-item');
        const zoneId = btn.getAttribute('data-zone-id');
        const member = state.team.find((m) => m.id === userId);
        const cur = Array.isArray(member?.estoqueZonasPermitidas) ? member.estoqueZonasPermitidas : [];
        const explicit = cur.filter((id) => id !== '*');
        const nextZones = explicit.includes(zoneId)
          ? explicit.filter((id) => id !== zoneId)
          : [...explicit, zoneId];
        try {
          await toggleStockTeamAccess(userId, {
            acessoEstoque: true,
            estoqueZonasPermitidas: nextZones,
          });
          await loadAllData();
        } catch (err) {
          toast(err?.message || t('networkError'), 'error');
        }
      });
    });
  }

  async function syncOffline() {
    if (!navigator.onLine || !state.activeZone) return;
    const batches = await getQueuedStockBatches(state.activeZone.id).catch(() => []);
    if (!batches.length) return;
    state.busy = true;
    render();
    for (const batch of batches) {
      try {
        const detail = await analyzeShelfPhotos(batch.zoneId, batch.photos, batch.sessionId);
        await removeQueuedStockBatch(batch.id);
        state.sessionDetail = detail;
        initEditsFromDetail(detail);
        state.zoneMode = 'review';
      } catch (err) {
        state.error = err?.message || t('networkError');
        break;
      }
    }
    state.queuedBatches = await getQueuedStockBatches(state.activeZone.id).catch(() => []);
    state.busy = false;
    render();
  }

  return {
    mount(el) {
      root = el;
      mounted = true;
      visibilityHandler = () => {
        if (document.visibilityState === 'hidden') stopCamera();
      };
      document.addEventListener('visibilitychange', visibilityHandler);
      loadAllData();
    },
    unmount() {
      mounted = false;
      stopCamera();
      if (visibilityHandler) document.removeEventListener('visibilitychange', visibilityHandler);
      root = null;
    },
    refresh() {
      if (state.activeZone) openZoneStocktake(state.activeZone);
      else loadAllData();
    },
    rerender() {
      render();
    },
    syncOffline,
    onRealtimeEvent() {
      // Stock is manual/API-driven; no WebSocket auto-overwrite during editing
    },
  };
}


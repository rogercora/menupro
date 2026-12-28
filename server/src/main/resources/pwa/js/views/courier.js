import {
  courierArrived,
  courierDeliver,
  courierPickup,
  getCourierDashboard,
  isTransientNetworkError,
  toggleCourierAvailability,
} from '../api.js';
import { escapeHtml, formatMoney, formatPaymentMethod, t } from '../i18n.js';
import {
  applyOptimisticOutbox,
  enqueueCourierAction,
  flushCourierOutbox,
  listOutbox,
  loadCourierCache,
  makeCourierScopeKey,
  saveCourierCache,
} from '../offline-outbox.js';

function normalizePhoneForWhatsApp(rawPhone, country) {
  let digits = String(rawPhone || '').replace(/\D+/g, '');
  if (!digits) return '';
  if (country === 'UK') {
    if (digits.startsWith('0')) digits = `44${digits.slice(1)}`;
    else if (!digits.startsWith('44') && digits.length <= 10) digits = `44${digits}`;
  } else {
    if (!digits.startsWith('55') && (digits.length === 10 || digits.length === 11)) {
      digits = `55${digits}`;
    }
  }
  return digits;
}

function buildLocalizedPaymentBanner(route, currency) {
  const isPaid = route.statusPagamento === 'pago' || !route.pagamentoNaEntrega;
  if (isPaid) {
    return { cls: 'paid', text: t('payAlreadyPaid') };
  }

  const totalFmt = formatMoney(route.total, currency);
  const method = String(route.formaPagamento || 'dinheiro').toLowerCase();

  if (method === 'dinheiro') {
    const change =
      route.trocoLevar != null && Number(route.trocoLevar) > 0
        ? Number(route.trocoLevar)
        : route.trocoPara != null && Number(route.trocoPara) > Number(route.total)
          ? Number(route.trocoPara) - Number(route.total)
          : 0;
    if (change > 0) {
      return {
        cls: 'collect',
        text: t('payCollectCashChange', {
          amount: totalFmt,
          change: formatMoney(change, currency),
        }),
      };
    }
    return { cls: 'collect', text: t('payCollectCash', { amount: totalFmt }) };
  }

  const methodLabel = formatPaymentMethod(method).toUpperCase();
  if (method === 'cartao_credito' || method === 'cartao_debito' || method === 'voucher') {
    return {
      cls: 'collect',
      text: t('payBringCardMachine', { method: methodLabel, amount: totalFmt }),
    };
  }

  return {
    cls: 'collect',
    text: t('payCollectMethod', { method: methodLabel, amount: totalFmt }),
  };
}

function formatVariation(v) {
  if (!v) return '';
  if (v.nomeOpcao && v.nomeVariacao) return `${v.nomeVariacao}: ${v.nomeOpcao}`;
  return v.nomeOpcao || v.nomeVariacao || '';
}

export function createCourierView({ getUser, getSettings, getCurrency, toast }) {
  let root = null;
  let data = null;
  let previewCourierId = '';
  let loading = false;
  let busyKey = null;
  let errorMsg = '';
  let showingCached = false;
  let cachedAt = null;
  let syncingOutbox = false;

  function isManagerPreview() {
    const role = getUser()?.perfil;
    return role === 'admin' || role === 'gerente';
  }

  function effectiveCourierId() {
    return isManagerPreview() ? previewCourierId || '' : '';
  }

  function scopeKey() {
    return makeCourierScopeKey(getUser()?.id, effectiveCourierId());
  }

  function formatCachedTime(iso) {
    if (!iso) return '--:--';
    try {
      return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    } catch {
      return '--:--';
    }
  }

  function createIdempotencyKey() {
    if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
      return crypto.randomUUID();
    }
    return `off-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
  }

  async function flushOutbox(showSuccessToast = true) {
    const key = scopeKey();
    const pending = listOutbox(key);
    if (!pending.length) return { syncedCount: 0, remainingCount: 0, droppedConflicts: 0 };

    syncingOutbox = true;
    render();
    try {
      const result = await flushCourierOutbox(key, async (item) => {
        const opts = { idempotencyKey: item.id, occurredAt: item.occurredAt };
        if (item.action === 'cheguei') {
          return courierArrived(item.rotaId, item.entregadorId || effectiveCourierId(), opts);
        }
        return courierDeliver(item.rotaId, item.entregadorId || effectiveCourierId(), opts);
      });
      if (showSuccessToast && result.syncedCount > 0) {
        toast(t('syncedOfflineToast', { count: result.syncedCount }), 'success');
      }
      return result;
    } finally {
      syncingOutbox = false;
      render();
    }
  }

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    const key = scopeKey();
    if (navigator.onLine && listOutbox(key).length > 0) {
      await flushOutbox(true);
    }
    try {
      const fresh = await getCourierDashboard(effectiveCourierId());
      data = fresh;
      saveCourierCache(key, fresh);
      if (isManagerPreview() && !previewCourierId && fresh?.entregador?.id) {
        previewCourierId = fresh.entregador.id;
        saveCourierCache(scopeKey(), fresh);
      }
      showingCached = false;
      cachedAt = null;
      errorMsg = '';
    } catch (err) {
      const cached = loadCourierCache(key);
      if (isTransientNetworkError(err) && cached?.data) {
        data = cached.data;
        showingCached = true;
        cachedAt = cached.savedAt;
        errorMsg = '';
      } else {
        errorMsg = err?.message || t('networkError');
        if (silent) toast(errorMsg, 'error');
      }
    } finally {
      loading = false;
      render();
    }
  }

  async function runOfflineCapableAction({ action, rotaId, numeroPedido }) {
    const busyId = `${action === 'cheguei' ? 'arr' : 'del'}-${rotaId}`;
    if (busyKey) return;
    const key = scopeKey();
    const courierId = effectiveCourierId();
    const idempotencyKey = createIdempotencyKey();
    const occurredAt = new Date().toISOString();

    if (!navigator.onLine) {
      enqueueCourierAction(key, {
        rotaId,
        action,
        entregadorId: courierId,
        numeroPedido,
        idempotencyKey,
        occurredAt,
      });
      toast(t('queuedOfflineToast'), 'info');
      render();
      return;
    }

    busyKey = busyId;
    render();
    try {
      const opts = { idempotencyKey, occurredAt };
      const res =
        action === 'cheguei'
          ? await courierArrived(rotaId, courierId, opts)
          : await courierDeliver(rotaId, courierId, opts);
      if (res?.message) toast(res.message, 'success');
      await load(true);
    } catch (err) {
      if (isTransientNetworkError(err)) {
        enqueueCourierAction(key, {
          rotaId,
          action,
          entregadorId: courierId,
          numeroPedido,
          idempotencyKey,
          occurredAt,
        });
        toast(t('queuedOfflineToast'), 'info');
      } else {
        toast(err?.message || t('networkError'), 'error');
      }
    } finally {
      busyKey = null;
      render();
    }
  }

  async function runAction(key, fn) {
    if (busyKey) return;
    busyKey = key;
    render();
    try {
      const res = await fn();
      if (res?.message) toast(res.message, 'success');
      await load(true);
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
    } finally {
      busyKey = null;
      render();
    }
  }

  function renderOrderItems(route) {
    const items = Array.isArray(route.itens) ? route.itens : [];
    if (!items.length) return '';
    return `
      <ul class="item-list">
        ${items
          .map((item) => {
            const vars = Array.isArray(item.variacoes)
              ? item.variacoes.map(formatVariation).filter(Boolean).join(', ')
              : '';
            return `
              <li>
                <div><strong class="tabular">${escapeHtml(item.quantidade)}x</strong> ${escapeHtml(item.nomeProduto)}</div>
                ${vars ? `<div class="item-meta">${escapeHtml(vars)}</div>` : ''}
                ${item.observacao ? `<div class="kds-obs">${escapeHtml(t('noteLabel'))}: ${escapeHtml(item.observacao)}</div>` : ''}
              </li>
            `;
          })
          .join('')}
      </ul>
    `;
  }

  function renderActiveCard(route, currency, country) {
    const payBanner = buildLocalizedPaymentBanner(route, currency);
    const addr = route.enderecoEntrega || '';
    const encAddr = encodeURIComponent(addr);
    const waPhone = normalizePhoneForWhatsApp(route.clienteTelefone, country);
    const waText = encodeURIComponent(
      t('whatsappDoorMsg', {
        name: route.clienteNome || '',
        num: route.numeroPedido,
      })
    );
    const telHref = route.clienteTelefone
      ? `tel:${escapeHtml(String(route.clienteTelefone).replace(/[^\d+]/g, ''))}`
      : '';
    const isArrived = route.statusRota === 'chegou_no_destino';
    const isBusyArrived = busyKey === `arr-${route.id}`;
    const isBusyDeliver = busyKey === `del-${route.id}`;

    return `
      <article class="card" style="border-color:${isArrived ? 'var(--emerald-border)' : 'var(--sky-border)'}">
        <div class="row-between">
          <div>
            <div style="font-size:18px;font-weight:900" class="tabular">${escapeHtml(t('orderPrefix', { num: route.numeroPedido }))}</div>
            <div class="text-sm muted">${escapeHtml(route.clienteNome)}</div>
          </div>
          <div style="display:flex;gap:6px;align-items:center;flex-wrap:wrap;justify-content:flex-end">
            ${route._pendingSync ? `<span class="badge badge-amber">${escapeHtml(t('pendingSyncBadge'))}</span>` : ''}
            <span class="badge ${isArrived ? 'badge-emerald' : 'badge-sky'}">
              ${escapeHtml(isArrived ? t('statusArrived') : t('statusLeftStore'))}
            </span>
          </div>
        </div>

        <div class="pay-banner ${payBanner.cls}">${escapeHtml(payBanner.text)}</div>

        <div class="address-box">${escapeHtml(addr)}</div>

        <div class="quick-actions">
          <a class="qa-btn" href="https://www.google.com/maps/search/?api=1&query=${encAddr}" target="_blank" rel="noopener noreferrer">
            <span>🗺️</span><span>${escapeHtml(t('maps'))}</span>
          </a>
          <a class="qa-btn" href="https://waze.com/ul?q=${encAddr}&navigate=yes" target="_blank" rel="noopener noreferrer">
            <span>🧭</span><span>${escapeHtml(t('waze'))}</span>
          </a>
          ${
            waPhone
              ? `<a class="qa-btn whatsapp" href="https://wa.me/${waPhone}?text=${waText}" target="_blank" rel="noopener noreferrer">
                  <span>💬</span><span>${escapeHtml(t('whatsapp'))}</span>
                </a>`
              : `<span class="qa-btn" style="opacity:.4"><span>💬</span><span>${escapeHtml(t('whatsapp'))}</span></span>`
          }
          ${
            telHref
              ? `<a class="qa-btn" href="${telHref}">
                  <span>📞</span><span>${escapeHtml(t('call'))}</span>
                </a>`
              : `<span class="qa-btn" style="opacity:.4"><span>📞</span><span>${escapeHtml(t('call'))}</span></span>`
          }
        </div>

        ${route.observacoes ? `<div class="warn-box mt-2">${escapeHtml(t('noteLabel'))}: ${escapeHtml(route.observacoes)}</div>` : ''}
        ${renderOrderItems(route)}

        <div class="row-between text-xs muted mt-2">
          <span>${escapeHtml(t('total'))}</span>
          <strong class="tabular" style="font-size:15px;color:var(--text)">${escapeHtml(formatMoney(route.total, currency))}</strong>
        </div>

        <div class="grid-2 mt-3">
          <button
            type="button"
            class="btn ${isArrived ? 'btn-surface' : 'btn-sky'}"
            data-arrived="${escapeHtml(route.id)}"
            data-order-num="${escapeHtml(route.numeroPedido)}"
            ${isArrived || busyKey ? 'disabled' : ''}
          >
            ${isBusyArrived ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('arrivedDoor'))}
          </button>
          <button
            type="button"
            class="btn btn-emerald"
            data-deliver="${escapeHtml(route.id)}"
            data-order-num="${escapeHtml(route.numeroPedido)}"
            ${busyKey ? 'disabled' : ''}
          >
            ${isBusyDeliver ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('confirmDelivered'))}
          </button>
        </div>
      </article>
    `;
  }

  function renderReadyCard(route, myCourier, currency) {
    const isMyTurn = myCourier && route.sugeridoEntregadorId === myCourier.id;
    const payBanner = buildLocalizedPaymentBanner(route, currency);
    const turnBadge = isMyTurn
      ? `<span class="badge badge-emerald">${escapeHtml(t('yourTurn'))}</span>`
      : route.sugeridoEntregadorNome
        ? `<span class="badge badge-amber">${escapeHtml(t('turnOf', { name: route.sugeridoEntregadorNome }))}</span>`
        : '';
    const isBusy = busyKey === `pick-${route.id}`;

    return `
      <article class="card" style="border-color:${isMyTurn ? 'var(--emerald-border)' : 'var(--border)'}">
        <div class="row-between">
          <div>
            <strong class="tabular" style="font-size:17px">${escapeHtml(t('orderPrefix', { num: route.numeroPedido }))}</strong>
            <div class="text-sm muted">${escapeHtml(route.clienteNome)}</div>
          </div>
          ${turnBadge}
        </div>
        <div class="pay-banner ${payBanner.cls}">${escapeHtml(payBanner.text)}</div>
        <div class="address-box text-sm">${escapeHtml(route.enderecoEntrega)}</div>
        <div class="row-between text-xs muted mb-2">
          <span>${escapeHtml(t('total'))}: <strong class="tabular" style="color:var(--text)">${escapeHtml(formatMoney(route.total, currency))}</strong></span>
          ${route.horaPedido ? `<span>${escapeHtml(route.horaPedido)}</span>` : ''}
        </div>
        <button
          type="button"
          class="btn ${isMyTurn ? 'btn-primary' : 'btn-surface'} btn-block"
          data-pickup="${escapeHtml(route.id)}"
          ${!isMyTurn || busyKey ? 'disabled' : ''}
        >
          ${isBusy ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('pickUpOrder'))}
        </button>
      </article>
    `;
  }

  function render() {
    if (!root) return;

    const currency = getCurrency();
    const country = String(getSettings()?.pais || 'BR').toUpperCase();
    const pendingQueue = listOutbox(scopeKey());
    const viewData = data ? applyOptimisticOutbox(data, pendingQueue) : null;

    const offlineNotice = showingCached
      ? `<div class="warn-box mb-2">${escapeHtml(t('offlineCachedBanner', { time: formatCachedTime(cachedAt) }))}</div>`
      : '';

    const outboxBanner = pendingQueue.length
      ? `
        <div class="warn-box mb-2" style="display:flex;align-items:center;justify-content:space-between;gap:10px">
          <span class="text-sm">${escapeHtml(t('outboxPendingBanner', { count: pendingQueue.length }))}</span>
          <button
            type="button"
            class="btn btn-surface"
            style="min-height:36px;padding:6px 12px;font-size:12px;white-space:nowrap"
            data-sync-outbox="1"
            ${syncingOutbox ? 'disabled' : ''}
          >
            ${syncingOutbox ? `<span class="spinner spinner-sm"></span> ${escapeHtml(t('syncing'))}` : escapeHtml(t('syncNow'))}
          </button>
        </div>
      `
      : '';

    const previewSelect =
      isManagerPreview() && Array.isArray(viewData?.todosEntregadores) && viewData.todosEntregadores.length
        ? `
          <div class="form-field mb-3">
            <label for="courier-preview-select">${escapeHtml(t('previewCourier'))}</label>
            <select id="courier-preview-select" class="select">
              ${viewData.todosEntregadores
                .map(
                  (c) =>
                    `<option value="${escapeHtml(c.id)}" ${c.id === (previewCourierId || viewData?.entregador?.id) ? 'selected' : ''}>${escapeHtml(c.nome)}${c.ativo ? '' : ' (off)'}</option>`
                )
                .join('')}
            </select>
          </div>
        `
        : '';

    if (loading && !viewData) {
      root.innerHTML = `<div class="loading-state"><div class="spinner"></div><span>${escapeHtml(t('loading'))}</span></div>`;
      return;
    }

    if (errorMsg && !viewData) {
      root.innerHTML = `
        <div class="error-box">${escapeHtml(errorMsg)}</div>
        <button type="button" class="btn btn-surface btn-block" data-retry="1">${escapeHtml(t('retry'))}</button>
      `;
      bindEvents();
      return;
    }

    const me = viewData?.entregador;
    if (!me) {
      root.innerHTML = `
        ${previewSelect}
        <div class="empty-state">
          <div class="empty-icon">🛵</div>
          <h3>${escapeHtml(t('noCourierLinked'))}</h3>
          <p>${escapeHtml(t('noCourierLinkedBody'))}</p>
        </div>
      `;
      bindEvents();
      return;
    }

    let heroCls = 'paused';
    let statusText = t('statusPaused');
    if (me.acertosPendentes > 0) {
      heroCls = 'paused';
      statusText = t('statusPendingSettle', { count: me.acertosPendentes });
    } else if (me.entregasAtivas > 0) {
      heroCls = 'busy';
      statusText = t('statusOnRoute', { count: me.entregasAtivas });
    } else if (me.disponivel) {
      heroCls = 'online';
      statusText = me.posicaoFila
        ? t('statusOnlineQueue', { pos: me.posicaoFila })
        : t('statusOnlineWaiting');
    }

    const queue = Array.isArray(viewData?.filaEntregadores) ? viewData.filaEntregadores : [];
    const ready = Array.isArray(viewData?.pedidosProntos) ? viewData.pedidosProntos : [];
    const active = Array.isArray(viewData?.minhasEntregas) ? viewData.minhasEntregas : [];
    const pendingSettle = Array.isArray(viewData?.aguardandoAcerto) ? viewData.aguardandoAcerto : [];

    root.innerHTML = `
      ${previewSelect}
      ${offlineNotice}
      ${outboxBanner}

      <section class="courier-hero ${heroCls}">
        <div class="row-between">
          <div style="min-width:0">
            <div style="font-size:18px;font-weight:800">${escapeHtml(me.nome)}</div>
            <div class="text-sm muted">${escapeHtml(statusText)}</div>
          </div>
          <button
            type="button"
            class="toggle-pill ${me.disponivel ? 'is-online' : 'is-paused'}"
            data-toggle-avail="${me.disponivel ? '0' : '1'}"
            ${busyKey ? 'disabled' : ''}
          >
            ${me.disponivel ? `● ${escapeHtml(t('goPaused'))}` : `○ ${escapeHtml(t('goOnline'))}`}
          </button>
        </div>
        <div class="row-between text-xs muted">
          <span>${escapeHtml(t('doneToday'))}: <strong class="tabular" style="color:var(--text);font-size:14px">${escapeHtml(viewData?.concluidasHoje ?? 0)}</strong></span>
          ${me.tipoVeiculo ? `<span>${escapeHtml(me.tipoVeiculo)}${me.placaVeiculo ? ` • ${escapeHtml(me.placaVeiculo)}` : ''}</span>` : ''}
        </div>
      </section>

      <div class="section-header">
        <h2 class="section-title">${escapeHtml(t('queueLabel'))}</h2>
        <span class="badge">${escapeHtml(queue.length)}</span>
      </div>
      ${
        queue.length
          ? `<div class="queue-strip">
              ${queue
                .map(
                  (q) => `
                  <div class="queue-pill ${q.id === me.id ? 'me' : ''}">
                    <strong class="tabular" style="color:var(--accent)">#${escapeHtml(q.posicaoFila)}</strong>
                    <span>${escapeHtml(q.id === me.id ? `${q.nome} (${t('queueYou')})` : q.nome)}</span>
                    ${q.minutosNaFila != null ? `<span class="text-xs dim tabular">${escapeHtml(t('queueWaitMin', { min: q.minutosNaFila }))}</span>` : ''}
                  </div>
                `
                )
                .join('')}
            </div>`
          : `<div class="text-sm muted">${escapeHtml(t('queueEmpty'))}</div>`
      }

      ${
        pendingSettle.length
          ? `
            <div class="section-header">
              <h2 class="section-title">${escapeHtml(t('pendingSettlementTitle'))}</h2>
              <span class="badge badge-amber">${escapeHtml(pendingSettle.length)}</span>
            </div>
            <div class="warn-box mb-2">${escapeHtml(t('pendingSettlementBody'))}</div>
            <div class="stack">
              ${pendingSettle
                .map(
                  (r) => `
                  <article class="card" style="border-color:var(--amber-border)">
                    <div class="row-between">
                      <strong class="tabular">${escapeHtml(t('orderPrefix', { num: r.numeroPedido }))}</strong>
                      <div style="display:flex;gap:6px;align-items:center">
                        ${r._pendingSync ? `<span class="badge badge-amber">${escapeHtml(t('pendingSyncBadge'))}</span>` : ''}
                        <strong class="tabular" style="color:#FCD34D">${escapeHtml(formatMoney(r.total, currency))}</strong>
                      </div>
                    </div>
                    <div class="text-xs muted mt-2">${escapeHtml(r.clienteNome)} • ${escapeHtml(formatPaymentMethod(r.formaPagamento))}</div>
                  </article>
                `
                )
                .join('')}
            </div>
          `
          : ''
      }

      <div class="section-header">
        <h2 class="section-title">${escapeHtml(t('activeDeliveries'))}</h2>
        <span class="badge badge-sky">${escapeHtml(active.length)}</span>
      </div>
      ${
        active.length
          ? `<div class="stack">${active.map((r) => renderActiveCard(r, currency, country)).join('')}</div>`
          : `<div class="empty-state">
              <div class="empty-icon">🛵</div>
              <h3>${escapeHtml(t('noActiveDeliveries'))}</h3>
              <p>${escapeHtml(t('noActiveDeliveriesBody'))}</p>
            </div>`
      }

      ${
        ready.length
          ? `
            <div class="section-header">
              <h2 class="section-title">${escapeHtml(t('readyForPickup'))}</h2>
              <span class="badge badge-emerald">${escapeHtml(ready.length)}</span>
            </div>
            <div class="stack">${ready.map((r) => renderReadyCard(r, me, currency)).join('')}</div>
          `
          : ''
      }
    `;

    bindEvents();
  }

  function bindEvents() {
    if (!root) return;

    root.querySelector('[data-retry]')?.addEventListener('click', () => load());
    root.querySelector('[data-sync-outbox]')?.addEventListener('click', async () => {
      if (!navigator.onLine) {
        toast(t('networkError'), 'error');
        return;
      }
      await flushOutbox(true);
      await load(true);
    });

    root.querySelector('#courier-preview-select')?.addEventListener('change', (e) => {
      previewCourierId = e.target.value;
      load();
    });

    root.querySelector('[data-toggle-avail]')?.addEventListener('click', (e) => {
      if (!navigator.onLine) {
        toast(t('onlineRequiredForStatus'), 'error');
        return;
      }
      const next = e.currentTarget.getAttribute('data-toggle-avail') === '1';
      runAction('avail', () => toggleCourierAvailability(next, effectiveCourierId()));
    });

    root.querySelectorAll('[data-pickup]').forEach((btn) => {
      btn.addEventListener('click', () => {
        if (!navigator.onLine) {
          toast(t('onlineRequiredForPickup'), 'error');
          return;
        }
        const rotaId = btn.getAttribute('data-pickup');
        runAction(`pick-${rotaId}`, () => courierPickup(rotaId, effectiveCourierId()));
      });
    });

    root.querySelectorAll('[data-arrived]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const rotaId = btn.getAttribute('data-arrived');
        const numeroPedido = btn.getAttribute('data-order-num') || '';
        runOfflineCapableAction({ action: 'cheguei', rotaId, numeroPedido });
      });
    });

    root.querySelectorAll('[data-deliver]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const rotaId = btn.getAttribute('data-deliver');
        const numeroPedido = btn.getAttribute('data-order-num') || '';
        runOfflineCapableAction({ action: 'entregar', rotaId, numeroPedido });
      });
    });
  }

  return {
    mount(el) {
      root = el;
      load();
    },
    refresh() {
      return load(true);
    },
    syncOffline() {
      return flushOutbox(true).then(() => load(true));
    },
    rerender() {
      render();
    },
    unmount() {
      root = null;
    },
    onRealtimeEvent(event) {
      if (!event?.type) return;
      if (
        event.type === 'delivery_updated' ||
        event.type === 'delivery_ready_for_pickup' ||
        event.type === 'delivery_settlement_pending' ||
        event.type === 'order_status_updated'
      ) {
        load(true);
      }
    },
  };
}


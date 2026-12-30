import { getHospitalityKitchenPrep, getKitchenQueue, postHospitalityMessage, updateKitchenStatus } from '../api.js';
import { escapeHtml, t } from '../i18n.js';

const SOUND_KEY = 'md_kds_sound';

function formatElapsed(startMs) {
  const diffSec = Math.max(0, Math.floor((Date.now() - Number(startMs || Date.now())) / 1000));
  const mins = Math.floor(diffSec / 60);
  const secs = diffSec % 60;
  return {
    mins,
    label: `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`,
    level: mins >= 15 ? 'late' : mins >= 10 ? 'warn' : 'ok',
  };
}

function formatVariation(v) {
  if (!v) return '';
  if (v.nomeOpcao && v.nomeVariacao) return `${v.nomeVariacao}: ${v.nomeOpcao}`;
  return v.nomeOpcao || v.nomeVariacao || '';
}

export function createKitchenView({ toast }) {
  let root = null;
  let orders = [];
  let hospPrep = [];
  let filter = 'all';
  let loading = false;
  let errorMsg = '';
  let busyOrderId = null;
  let timerInterval = null;
  let seenPendingIds = new Set();
  let initialLoaded = false;
  let soundEnabled = false;
  let audioCtx = null;

  try {
    soundEnabled = localStorage.getItem(SOUND_KEY) === '1';
  } catch {
    soundEnabled = false;
  }

  function playChime() {
    if (!soundEnabled) return;
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      if (!audioCtx) audioCtx = new Ctx();
      if (audioCtx.state === 'suspended') audioCtx.resume();

      const now = audioCtx.currentTime;
      [660, 880].forEach((freq, idx) => {
        const osc = audioCtx.createOscillator();
        const gain = audioCtx.createGain();
        osc.type = 'sine';
        osc.frequency.value = freq;
        gain.gain.setValueAtTime(0.001, now + idx * 0.14);
        gain.gain.exponentialRampToValueAtTime(0.18, now + idx * 0.14 + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.14 + 0.25);
        osc.connect(gain);
        gain.connect(audioCtx.destination);
        osc.start(now + idx * 0.14);
        osc.stop(now + idx * 0.14 + 0.28);
      });
    } catch {
      // Ignore audio errors on restricted devices
    }
  }

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    try {
      const [next, nextHosp] = await Promise.all([
        getKitchenQueue(),
        getHospitalityKitchenPrep().catch(() => []),
      ]);
      const pendingNow = next.filter((o) => o.status === 'pendente');
      if (initialLoaded) {
        const newPending = pendingNow.filter((o) => !seenPendingIds.has(o.id));
        if (newPending.length) {
          playChime();
          toast(t('kdsNewOrderToast', { num: newPending[0].numeroPedido }), 'info');
        }
      }
      seenPendingIds = new Set(pendingNow.map((o) => o.id));
      initialLoaded = true;
      orders = next;
      hospPrep = Array.isArray(nextHosp) ? nextHosp : [];
      errorMsg = '';
    } catch (err) {
      errorMsg = err?.message || t('networkError');
      if (silent) toast(errorMsg, 'error');
    } finally {
      loading = false;
      render();
    }
  }

  async function advance(orderId, nextStatus) {
    if (busyOrderId) return;
    busyOrderId = orderId;
    render();
    try {
      await updateKitchenStatus(orderId, nextStatus);
      await load(true);
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
    } finally {
      busyOrderId = null;
      render();
    }
  }

  function updateTimersInPlace() {
    if (!root) return;
    root.querySelectorAll('[data-order-timer]').forEach((el) => {
      const started = Number(el.getAttribute('data-started') || 0);
      if (!started) return;
      const elapsed = formatElapsed(started);
      el.textContent = elapsed.label;
      el.classList.toggle('warn', elapsed.level === 'warn');
      el.classList.toggle('late', elapsed.level === 'late');
    });
    root.querySelectorAll('[data-order-card]').forEach((card) => {
      const started = Number(card.getAttribute('data-started') || 0);
      if (!started) return;
      const elapsed = formatElapsed(started);
      card.classList.toggle('timer-warn', elapsed.level === 'warn');
      card.classList.toggle('timer-late', elapsed.level === 'late');
    });
  }

  function typeLabel(order) {
    if (order.tipo === 'delivery') return `🛵 ${t('kdsTypeDelivery')}`;
    if (order.mesaNumero) return `🍽️ ${t('kdsTypeMesa', { num: order.mesaNumero })}`;
    return `🛍️ ${t('kdsTypeTakeaway')}`;
  }

  function renderOrderCard(order) {
    const elapsed = formatElapsed(order.horaPedido);
    const statusCls =
      order.status === 'em_preparo'
        ? 'preparing'
        : order.status === 'pronto'
          ? 'ready'
          : 'pending';
    const isBusy = busyOrderId === order.id;

    let actionHtml = '';
    if (order.status === 'pendente') {
      actionHtml = `
        <button type="button" class="btn btn-sky btn-block mt-3" data-advance="${escapeHtml(order.id)}" data-status="em_preparo" ${isBusy ? 'disabled' : ''}>
          ${isBusy ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('kdsStartPrep'))}
        </button>
      `;
    } else if (order.status === 'em_preparo') {
      actionHtml = `
        <button type="button" class="btn btn-emerald btn-block mt-3" data-advance="${escapeHtml(order.id)}" data-status="pronto" ${isBusy ? 'disabled' : ''}>
          ${isBusy ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('kdsMarkReady'))}
        </button>
      `;
    } else if (order.tipo === 'delivery') {
      // Server blocks marking delivery orders as entregue from KDS (must go through Delivery/Courier)
      actionHtml = `
        <div class="badge badge-amber mt-3" style="width:100%;justify-content:center;padding:10px">
          🛵 ${escapeHtml(t('kdsAwaitingCourier'))}
        </div>
      `;
    } else {
      actionHtml = `
        <button type="button" class="btn btn-surface btn-block mt-3" data-advance="${escapeHtml(order.id)}" data-status="entregue" ${isBusy ? 'disabled' : ''}>
          ${isBusy ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('kdsMarkServed'))}
        </button>
      `;
    }

    return `
      <article
        class="kds-card ${statusCls} ${elapsed.level === 'warn' ? 'timer-warn' : ''} ${elapsed.level === 'late' ? 'timer-late' : ''}"
        data-order-card="${escapeHtml(order.id)}"
        data-started="${escapeHtml(order.horaPedido)}"
      >
        <div class="row-between">
          <div class="kds-order-num tabular">#${escapeHtml(order.numeroPedido)}</div>
          <span
            class="kds-timer tabular ${elapsed.level === 'warn' ? 'warn' : ''} ${elapsed.level === 'late' ? 'late' : ''}"
            data-order-timer="${escapeHtml(order.id)}"
            data-started="${escapeHtml(order.horaPedido)}"
          >${escapeHtml(elapsed.label)}</span>
        </div>

        <div class="row-wrap mt-2">
          <span class="badge">${escapeHtml(typeLabel(order))}</span>
          ${order.clienteNome ? `<span class="text-xs muted">${escapeHtml(order.clienteNome)}</span>` : ''}
        </div>

        <ul class="item-list">
          ${(order.itens || [])
            .map((item) => {
              const vars = Array.isArray(item.variacoes)
                ? item.variacoes.map(formatVariation).filter(Boolean).join(', ')
                : '';
              return `
                <li>
                  <div><span class="kds-qty tabular">${escapeHtml(item.quantidade)}x</span><strong>${escapeHtml(item.nomeProduto)}</strong></div>
                  ${vars ? `<div class="item-meta">${escapeHtml(vars)}</div>` : ''}
                  ${item.observacao ? `<div class="kds-obs">${escapeHtml(t('noteLabel'))}: ${escapeHtml(item.observacao)}</div>` : ''}
                </li>
              `;
            })
            .join('')}
        </ul>

        ${actionHtml}
      </article>
    `;
  }

  function renderColumn(key, titleKey, list) {
    const hiddenMobile = filter !== 'all' && filter !== key ? 'hidden-mobile' : '';
    return `
      <section class="kds-col ${hiddenMobile}" ${hiddenMobile ? 'style="display:none"' : ''}>
        <div class="kds-col-header ${key}">
          <span>${escapeHtml(t(titleKey))}</span>
          <span class="tabular">${escapeHtml(list.length)}</span>
        </div>
        <div class="stack">
          ${list.map(renderOrderCard).join('')}
        </div>
      </section>
    `;
  }

  function render() {
    if (!root) return;

    const pending = orders.filter((o) => o.status === 'pendente');
    const preparing = orders.filter((o) => o.status === 'em_preparo');
    const ready = orders.filter((o) => o.status === 'pronto');

    const toolbar = `
      <div class="kds-toolbar">
        <div class="row-wrap">
          <span class="badge badge-amber tabular">${escapeHtml(t('kdsColPending'))}: ${pending.length}</span>
          <span class="badge badge-sky tabular">${escapeHtml(t('kdsColPreparing'))}: ${preparing.length}</span>
          <span class="badge badge-emerald tabular">${escapeHtml(t('kdsColReady'))}: ${ready.length}</span>
        </div>
        <button type="button" class="btn btn-sm ${soundEnabled ? 'btn-emerald' : 'btn-ghost'}" data-toggle-sound="1">
          ${soundEnabled ? `🔔 ${escapeHtml(t('kdsSoundOn'))}` : `🔕 ${escapeHtml(t('kdsSoundOff'))}`}
        </button>
      </div>
    `;

    if (loading && !initialLoaded) {
      root.innerHTML = `${toolbar}<div class="loading-state"><div class="spinner"></div><span>${escapeHtml(t('loading'))}</span></div>`;
      bindEvents();
      return;
    }

    if (errorMsg && !initialLoaded) {
      root.innerHTML = `
        ${toolbar}
        <div class="error-box">${escapeHtml(errorMsg)}</div>
        <button type="button" class="btn btn-surface btn-block" data-retry="1">${escapeHtml(t('retry'))}</button>
      `;
      bindEvents();
      return;
    }

    const hospBlock = hospPrep.length ? `
      <section class="card mt-2" style="margin-top:16px;border-left:4px solid #F59E0B;">
        <div class="row-between">
          <strong>🥂 Hospitality Prep (${hospPrep.length})</strong>
        </div>
        ${hospPrep.map((ev) => `
          <div style="margin-top:10px;padding-top:10px;border-top:1px solid rgba(255,255,255,0.08);">
            <div class="row-between">
              <strong>${escapeHtml(ev.codigo)} · ${escapeHtml(ev.tituloEvento)}</strong>
              <span class="badge">${escapeHtml(ev.dataEvento)} • ${escapeHtml(ev.horaInicio)} • ${ev.quantidadePessoas} pax</span>
            </div>
            ${ev.itens?.length ? `<div class="muted" style="margin-top:4px;">${ev.itens.map((i) => `${i.quantidade}× ${escapeHtml(i.nome)}`).join(' · ')}</div>` : ''}
            ${ev.alergenosEvento?.length ? `<div style="color:#F87171;font-size:0.82rem;margin-top:4px;">⚠️ ${escapeHtml(ev.alergenosEvento.join(', '))}</div>` : ''}
            ${ev.notasCozinhaChef ? `<div style="color:#FBBF24;font-size:0.82rem;margin-top:4px;">📝 ${escapeHtml(ev.notasCozinhaChef)}</div>` : ''}
            <div style="display:flex;gap:8px;margin-top:6px;">
              <input type="text" class="input" data-kds-hosp-note="${ev.id}" placeholder="${escapeHtml(t('hospChefNotePh'))}" style="flex:1;" />
              <button type="button" class="btn btn-sm" data-kds-hosp-send="${ev.id}">💬</button>
            </div>
          </div>
        `).join('')}
      </section>
    ` : '';

    if (!orders.length) {
      root.innerHTML = `
        ${toolbar}
        ${hospBlock}
        <div class="empty-state">
          <div class="empty-icon">👨‍🍳</div>
          <h3>${escapeHtml(t('kdsEmpty'))}</h3>
          <p>${escapeHtml(t('kdsEmptyBody'))}</p>
        </div>
      `;
      bindEvents();
      return;
    }

    const mobileFilters = `
      <div class="kds-mobile-filters">
        ${[
          ['all', 'kdsFilterAll', orders.length],
          ['pending', 'kdsFilterPending', pending.length],
          ['preparing', 'kdsFilterPreparing', preparing.length],
          ['ready', 'kdsFilterReady', ready.length],
        ]
          .map(
            ([k, lbl, cnt]) => `
              <button type="button" class="chip ${filter === k ? 'active' : ''}" data-filter="${k}">
                ${escapeHtml(t(lbl))} (${cnt})
              </button>
            `
          )
          .join('')}
      </div>
    `;

    root.innerHTML = `
      ${toolbar}
      ${mobileFilters}
      <div class="kds-board">
        ${renderColumn('pending', 'kdsColPending', pending)}
        ${renderColumn('preparing', 'kdsColPreparing', preparing)}
        ${renderColumn('ready', 'kdsColReady', ready)}
      </div>
      ${hospBlock}
    `;

    bindEvents();
  }

  function bindEvents() {
    if (!root) return;

    root.querySelector('[data-retry]')?.addEventListener('click', () => load());

    root.querySelector('[data-toggle-sound]')?.addEventListener('click', () => {
      soundEnabled = !soundEnabled;
      try {
        localStorage.setItem(SOUND_KEY, soundEnabled ? '1' : '0');
      } catch {
        // Ignore storage errors
      }
      if (soundEnabled) playChime();
      render();
    });

    root.querySelectorAll('[data-filter]').forEach((btn) => {
      btn.addEventListener('click', () => {
        filter = btn.getAttribute('data-filter') || 'all';
        render();
      });
    });

    root.querySelectorAll('[data-advance]').forEach((btn) => {
      btn.addEventListener('click', () => {
        advance(btn.getAttribute('data-advance'), btn.getAttribute('data-status'));
      });
    });

    root.querySelectorAll('[data-kds-hosp-send]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const eid = btn.getAttribute('data-kds-hosp-send');
        const inp = root.querySelector(`[data-kds-hosp-note="${eid}"]`);
        const msg = inp?.value?.trim();
        if (!msg) return;
        await postHospitalityMessage(eid, msg, 'internal_prep');
        if (inp) inp.value = '';
        await load(true);
        toast('✓', 'success');
      });
    });
  }

  return {
    mount(el) {
      root = el;
      clearInterval(timerInterval);
      timerInterval = setInterval(updateTimersInPlace, 1000);
      load();
    },
    refresh() {
      return load(true);
    },
    rerender() {
      render();
    },
    unmount() {
      clearInterval(timerInterval);
      timerInterval = null;
      root = null;
    },
    onRealtimeEvent(event) {
      if (!event?.type) return;
      if (
        event.type === 'new_order' ||
        event.type === 'order_created' ||
        event.type === 'order_status_updated' ||
        event.type === 'payment_registered' ||
        event.type === 'delivery_updated' ||
        event.type === 'HOSPITALITY_EVENT_UPDATED'
      ) {
        load(true);
      }
    },
  };
}


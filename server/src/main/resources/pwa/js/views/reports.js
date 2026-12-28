import { getFullReport } from '../api.js';
import {
  escapeHtml,
  formatChannel,
  formatMoney,
  formatPaymentMethod,
  formatRoleLabel,
  t,
} from '../i18n.js';

const PERIODS = [
  { key: 'hoje', labelKey: 'repPeriodToday' },
  { key: '7d', labelKey: 'repPeriod7d' },
  { key: '30d', labelKey: 'repPeriod30d' },
  { key: 'mes_anterior', labelKey: 'repPeriodPrevMonth' },
  { key: 'todos', labelKey: 'repPeriodAll' },
];

export function createReportsView({ getCurrency, toast }) {
  let root = null;
  let data = null;
  let periodo = 'hoje';
  let subTab = 'summary';
  let loading = false;
  let errorMsg = '';

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    try {
      data = await getFullReport(periodo);
      errorMsg = '';
    } catch (err) {
      errorMsg = err?.message || t('networkError');
      if (silent) toast(errorMsg, 'error');
    } finally {
      loading = false;
      render();
    }
  }

  function renderBars(items, labelFn, colorClass = '') {
    if (!Array.isArray(items) || !items.length) {
      return `<p class="text-sm muted" style="margin:6px 0">${escapeHtml(t('repNoData'))}</p>`;
    }
    const cur = getCurrency();
    return items
      .map((item) => {
        const pct = Math.max(0, Math.min(100, Number(item.percentual ?? 0)));
        const amount = item.valor ?? item.receita ?? 0;
        const count = item.quantidade ?? item.itensVendidos ?? 0;
        return `
          <div class="stat-row">
            <div class="row-between text-sm">
              <strong>${escapeHtml(labelFn(item))}</strong>
              <span class="tabular"><strong>${escapeHtml(formatMoney(amount, cur))}</strong> <span class="muted">(${pct.toFixed(1)}%)</span></span>
            </div>
            <div class="bar-track"><div class="bar-fill ${colorClass}" style="width:${pct}%"></div></div>
            <div class="text-xs muted tabular">${escapeHtml(count)}x</div>
          </div>
        `;
      })
      .join('');
  }

  function renderSummary() {
    const r = data?.resumo || {};
    const cur = getCurrency();
    return `
      <div class="grid-kpi">
        <div class="kpi-card accent">
          <div class="kpi-label">${escapeHtml(t('repNetRevenue'))}</div>
          <div class="kpi-value tabular">${escapeHtml(formatMoney(r.faturamentoLiquido, cur))}</div>
          <div class="kpi-sub tabular">${escapeHtml(t('repGrossRevenue'))}: ${escapeHtml(formatMoney(r.faturamentoBruto, cur))}</div>
        </div>
        <div class="kpi-card emerald">
          <div class="kpi-label">${escapeHtml(t('repTotalReceived'))}</div>
          <div class="kpi-value tabular">${escapeHtml(formatMoney(r.totalRecebido, cur))}</div>
          <div class="kpi-sub">${escapeHtml(t('repPaidOrders', { count: r.pedidosPagos ?? 0 }))} • ${escapeHtml(t('repOpenOrders', { count: r.pedidosPendentes ?? 0 }))}</div>
        </div>
        <div class="kpi-card sky">
          <div class="kpi-label">${escapeHtml(t('repAvgTicket'))}</div>
          <div class="kpi-value tabular">${escapeHtml(formatMoney(r.ticketMedio, cur))}</div>
          <div class="kpi-sub">${escapeHtml(t('netOrders'))}: ${escapeHtml(r.totalPedidos ?? 0)}</div>
        </div>
        <div class="kpi-card ${(r.pedidosCancelados ?? 0) > 0 ? 'danger' : ''}">
          <div class="kpi-label">${escapeHtml(t('netCancelled'))}</div>
          <div class="kpi-value tabular">${escapeHtml(r.pedidosCancelados ?? 0)}</div>
          <div class="kpi-sub tabular">${escapeHtml(formatMoney(r.valorCancelados, cur))}</div>
        </div>
      </div>

      <div class="card mt-3">
        <div class="grid-2 text-sm">
          <div><span class="muted">${escapeHtml(t('repDiscounts'))}:</span> <strong class="tabular">${escapeHtml(formatMoney(r.totalDescontos, cur))}</strong></div>
          <div><span class="muted">${escapeHtml(t('repTips'))}:</span> <strong class="tabular">${escapeHtml(formatMoney(r.totalGorjetas, cur))}</strong></div>
          <div><span class="muted">${escapeHtml(t('repServiceFee'))}:</span> <strong class="tabular">${escapeHtml(formatMoney(r.totalTaxasServico, cur))}</strong></div>
          <div><span class="muted">${escapeHtml(t('repDeliveryFee'))}:</span> <strong class="tabular">${escapeHtml(formatMoney(r.totalTaxasEntrega, cur))}</strong></div>
        </div>
      </div>

      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(t('repByPayment'))}</h3>
        ${renderBars(data?.porFormaPagamento, (i) => formatPaymentMethod(i.codigo), 'emerald')}
      </div>

      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(t('repByChannel'))}</h3>
        ${renderBars(data?.porCanal, (i) => formatChannel(i.codigo), 'sky')}
      </div>
    `;
  }

  function renderProducts() {
    const cur = getCurrency();
    const top = Array.isArray(data?.topProdutos) ? data.topProdutos : [];
    return `
      <div class="card">
        <h3 class="section-title mb-2">${escapeHtml(t('repTopProducts'))}</h3>
        ${
          top.length
            ? top
                .map(
                  (p, idx) => `
                  <div class="stat-row">
                    <div class="row-between text-sm">
                      <div style="min-width:0">
                        <strong class="tabular" style="color:var(--accent)">#${idx + 1}</strong>
                        <strong>${escapeHtml(p.nome)}</strong>
                        ${p.categoria ? `<div class="text-xs muted">${escapeHtml(p.categoria)}</div>` : ''}
                      </div>
                      <div style="text-align:right;flex-shrink:0">
                        <div class="tabular"><strong>${escapeHtml(formatMoney(p.receita, cur))}</strong></div>
                        <div class="text-xs muted tabular">${escapeHtml(p.quantidade)}x</div>
                      </div>
                    </div>
                  </div>
                `
                )
                .join('')
            : `<p class="text-sm muted">${escapeHtml(t('repNoData'))}</p>`
        }
      </div>

      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(t('repByCategory'))}</h3>
        ${renderBars(data?.porCategoria, (c) => c.nome, '')}
      </div>
    `;
  }

  function renderStaffGroup(title, list) {
    const cur = getCurrency();
    if (!Array.isArray(list) || !list.length) return '';
    return `
      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(title)}</h3>
        ${list
          .map(
            (s) => `
            <div class="stat-row">
              <div class="row-between text-sm">
                <strong>${escapeHtml(s.nome)}</strong>
                <span class="tabular"><strong>${escapeHtml(formatMoney(s.valorTotal, cur))}</strong></span>
              </div>
              <div class="text-xs muted tabular">
                ${escapeHtml(s.quantidade)}x
                ${s.tempoMedioMin != null ? ` • ${Number(s.tempoMedioMin).toFixed(1)} min` : ''}
              </div>
            </div>
          `
          )
          .join('')}
      </div>
    `;
  }

  function renderTeam() {
    const eq = data?.equipe || {};
    const op = data?.operacao || {};
    const cur = getCurrency();
    return `
      <div class="grid-kpi">
        <div class="kpi-card sky">
          <div class="kpi-label">${escapeHtml(t('repAvgPrepTime'))}</div>
          <div class="kpi-value tabular">${eq.tempoMedioPreparoMin != null ? `${Number(eq.tempoMedioPreparoMin).toFixed(1)} min` : '—'}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">${escapeHtml(t('repDeliveryOps'))}</div>
          <div class="kpi-value tabular">${escapeHtml(op.deliveryTotalPedidos ?? 0)}</div>
          <div class="kpi-sub tabular">${escapeHtml(formatMoney(op.deliveryReceita, cur))}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">${escapeHtml(t('repReservations'))}</div>
          <div class="kpi-value tabular">${escapeHtml(op.reservasTotal ?? 0)}</div>
          <div class="kpi-sub">${escapeHtml(op.reservasTotalPessoas ?? 0)} pax</div>
        </div>
        <div class="kpi-card emerald">
          <div class="kpi-label">${escapeHtml(t('repFeedback'))}</div>
          <div class="kpi-value tabular">${op.avaliacoesTotal ? `★ ${Number(op.avaliacoesMedia || 0).toFixed(1)}` : '—'}</div>
          <div class="kpi-sub">${escapeHtml(op.avaliacoesTotal ?? 0)}</div>
        </div>
      </div>

      ${renderStaffGroup(t('repTeamWaiters'), eq.atendentes)}
      ${renderStaffGroup(t('repTeamKitchen'), eq.cozinha)}
      ${renderStaffGroup(t('repTeamTill'), eq.caixaOperadores)}
      ${renderStaffGroup(t('repTeamCouriers'), eq.entregadores)}
    `;
  }

  function renderCancelled() {
    const list = Array.isArray(data?.cancelamentos) ? data.cancelamentos : [];
    const cur = getCurrency();
    if (!list.length) {
      return `
        <div class="empty-state">
          <div class="empty-icon">✅</div>
          <h3>${escapeHtml(t('repCancelledEmpty'))}</h3>
        </div>
      `;
    }
    return `
      <div class="stack">
        ${list
          .map(
            (c) => `
            <article class="card" style="border-color:var(--danger-border)">
              <div class="row-between">
                <strong>${escapeHtml(t('orderPrefix', { num: c.numeroPedido }))}</strong>
                <span class="tabular" style="color:#FCA5A5;font-weight:800">${escapeHtml(formatMoney(c.valorTotal, cur))}</span>
              </div>
              <div class="row-wrap mt-2">
                <span class="badge">${escapeHtml(c.mesaNumero ? t('kdsTypeMesa', { num: c.mesaNumero }) : formatChannel(c.tipo))}</span>
                ${c.isPerdaEvasao ? `<span class="badge badge-danger">${escapeHtml(t('repLossTag'))}</span>` : ''}
                ${c.canceladoEm ? `<span class="badge">${escapeHtml(c.canceladoEm)}</span>` : ''}
              </div>
              ${
                c.motivoCancelamento
                  ? `<div class="text-sm mt-2"><span class="muted">${escapeHtml(t('repReason'))}:</span> ${escapeHtml(c.motivoCancelamento)}</div>`
                  : ''
              }
              ${
                c.canceladoPorNome
                  ? `<div class="text-xs muted mt-2">${escapeHtml(t('repBy'))}: ${escapeHtml(c.canceladoPorNome)} ${c.canceladoPorPerfil ? `(${escapeHtml(formatRoleLabel(c.canceladoPorPerfil))})` : ''}</div>`
                  : ''
              }
            </article>
          `
          )
          .join('')}
      </div>
    `;
  }

  function render() {
    if (!root) return;

    const periodChips = `
      <div class="chips mb-2">
        ${PERIODS.map(
          (p) => `
            <button type="button" class="chip ${periodo === p.key ? 'active' : ''}" data-period="${p.key}">
              ${escapeHtml(t(p.labelKey))}
            </button>
          `
        ).join('')}
      </div>
    `;

    if (loading && !data) {
      root.innerHTML = `${periodChips}<div class="loading-state"><div class="spinner"></div><span>${escapeHtml(t('loading'))}</span></div>`;
      bindEvents();
      return;
    }

    if (errorMsg && !data) {
      root.innerHTML = `
        ${periodChips}
        <div class="error-box">${escapeHtml(errorMsg)}</div>
        <button type="button" class="btn btn-surface btn-block" data-retry="1">${escapeHtml(t('retry'))}</button>
      `;
      bindEvents();
      return;
    }

    const rangeLabel =
      data?.dataInicioLabel && data?.dataFimLabel
        ? `${data.dataInicioLabel} — ${data.dataFimLabel}`
        : '';

    const subTabs = [
      { key: 'summary', labelKey: 'repTabSummary' },
      { key: 'products', labelKey: 'repTabProducts' },
      { key: 'team', labelKey: 'repTabTeam' },
      { key: 'cancelled', labelKey: 'repTabCancelled' },
    ];

    let body = '';
    if (subTab === 'summary') body = renderSummary();
    else if (subTab === 'products') body = renderProducts();
    else if (subTab === 'team') body = renderTeam();
    else body = renderCancelled();

    root.innerHTML = `
      ${periodChips}
      ${rangeLabel ? `<div class="text-xs muted mb-2">${escapeHtml(rangeLabel)}</div>` : ''}
      <div class="chips mb-3">
        ${subTabs
          .map(
            (st) => `
              <button type="button" class="chip ${subTab === st.key ? 'active' : ''}" data-subtab="${st.key}">
                ${escapeHtml(t(st.labelKey))}${st.key === 'cancelled' && data?.cancelamentos?.length ? ` (${data.cancelamentos.length})` : ''}
              </button>
            `
          )
          .join('')}
      </div>
      ${body}
    `;

    bindEvents();
  }

  function bindEvents() {
    if (!root) return;
    root.querySelectorAll('[data-period]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const next = btn.getAttribute('data-period');
        if (next && next !== periodo) {
          periodo = next;
          load();
        }
      });
    });
    root.querySelectorAll('[data-subtab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        subTab = btn.getAttribute('data-subtab');
        render();
      });
    });
    root.querySelector('[data-retry]')?.addEventListener('click', () => load());
  }

  return {
    mount(el) {
      root = el;
      load();
    },
    refresh() {
      return load(true);
    },
    rerender() {
      render();
    },
    unmount() {
      root = null;
    },
    onRealtimeEvent(event) {
      if (event?.type === 'payment_registered' || event?.type === 'order_created' || event?.type === 'new_order') {
        load(true);
      }
    },
  };
}


import { getNetworkOverview, selectNetworkBranch } from '../api.js';
import { escapeHtml, formatMoney, t } from '../i18n.js';

const PERIODS = [
  { key: 'hoje', labelKey: 'repPeriodToday' },
  { key: '7d', labelKey: 'repPeriod7d' },
  { key: '30d', labelKey: 'repPeriod30d' },
  { key: 'mes_atual', labelKey: 'repPeriodCurMonth' },
  { key: 'mes_anterior', labelKey: 'repPeriodPrevMonth' },
];

function netIsoDate(offsetDays = 0) {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export function createNetworkView({ toast, onBranchSelected, onOverviewLoaded }) {
  let root = null;
  let data = null;
  let periodo = 'hoje';
  let showCustomBar = false;
  let customStart = netIsoDate(-6);
  let customEnd = netIsoDate(0);
  let dateError = '';
  let searchQuery = '';
  let loading = false;
  let errorMsg = '';
  let switchingId = null;

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    try {
      data = await getNetworkOverview(periodo, customStart, customEnd);
      onOverviewLoaded?.(data);
      errorMsg = '';
    } catch (err) {
      errorMsg = err?.message || t('networkError');
      if (silent) toast(errorMsg, 'error');
    } finally {
      loading = false;
      render();
    }
  }

  async function handleSelectBranch(lojaId) {
    if (!lojaId || switchingId) return;
    switchingId = lojaId;
    render();
    try {
      const res = await selectNetworkBranch(lojaId);
      if (onBranchSelected) await onBranchSelected(res);
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
      switchingId = null;
      render();
    }
  }

  function filteredBranches() {
    const list = data?.lojas || [];
    const q = searchQuery.trim().toLowerCase();
    if (!q) return list;
    return list.filter(
      (b) =>
        String(b.nome || '').toLowerCase().includes(q) ||
        String(b.endereco || '').toLowerCase().includes(q) ||
        String(b.pais || '').toLowerCase().includes(q)
    );
  }

  function renderBranches() {
    const branches = filteredBranches();
    if (!branches.length) {
      return `
        <div class="empty-state mt-3">
          <div class="empty-icon">🏬</div>
          <h3>${escapeHtml(t('netNoBranches'))}</h3>
          <p>${escapeHtml(t('netNoBranchesBody'))}</p>
        </div>
      `;
    }

    return `
      <div class="branch-grid mt-3">
        ${branches
          .map((b) => {
            const flag = String(b.pais || '').toUpperCase() === 'UK' ? '🇬🇧' : '🇧🇷';
            const modeLabel =
              b.modoOperacao === 'totem_pre_pago' ? t('netModeTotem') : t('netModeTable');
            const isBusy = switchingId === b.id;
            return `
              <article class="branch-card ${b.ativa ? '' : 'suspended'}">
                <div class="row-between">
                  <div style="min-width:0">
                    <div style="font-size:16px;font-weight:800;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">
                      ${flag} ${escapeHtml(b.nome)}
                    </div>
                    ${
                      b.endereco
                        ? `<div class="text-xs muted" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${escapeHtml(b.endereco)}</div>`
                        : ''
                    }
                  </div>
                  <span class="badge ${b.ativa ? 'badge-emerald' : 'badge-danger'}">
                    ${escapeHtml(b.ativa ? t('netStatusActive') : t('netStatusSuspended'))}
                  </span>
                </div>

                <div class="row-wrap">
                  <span class="badge badge-sky">${escapeHtml(modeLabel)}</span>
                  <span class="badge">${escapeHtml(b.moeda || 'BRL')}</span>
                </div>

                <div class="branch-metrics">
                  <div>
                    <div class="metric-lbl">${escapeHtml(t('netRevenueCol'))}</div>
                    <div class="metric-val tabular">${escapeHtml(formatMoney(b.faturamento, b.moeda))}</div>
                  </div>
                  <div>
                    <div class="metric-lbl">${escapeHtml(t('netOrdersCol'))}</div>
                    <div class="metric-val tabular">${escapeHtml(b.totalPedidos)}</div>
                  </div>
                  <div>
                    <div class="metric-lbl">${escapeHtml(t('netTablesCol'))}</div>
                    <div class="metric-val tabular">${escapeHtml(b.mesasOcupadas)}/${escapeHtml(b.totalMesas)}</div>
                  </div>
                </div>

                <div class="row-between text-xs muted">
                  <span>${escapeHtml(t('netTicketCol'))}: <strong class="tabular" style="color:var(--text)">${escapeHtml(formatMoney(b.ticketMedio, b.moeda))}</strong></span>
                  <span>${escapeHtml(t('netOpenOrders', { count: b.pedidosAbertos }))}</span>
                </div>

                <button
                  type="button"
                  class="btn btn-primary btn-block"
                  data-branch-id="${escapeHtml(b.id)}"
                  ${!b.ativa || isBusy ? 'disabled' : ''}
                >
                  ${isBusy ? `<span class="spinner spinner-sm"></span>` : escapeHtml(t('netManageBranch'))}
                </button>
              </article>
            `;
          })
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
            <button type="button" class="chip ${periodo === p.key && !showCustomBar ? 'active' : ''}" data-period="${p.key}">
              ${escapeHtml(t(p.labelKey))}
            </button>
          `
        ).join('')}
        <button type="button" class="chip ${periodo === 'custom' || showCustomBar ? 'active' : ''}" data-toggle-custom="1">
          📅 ${escapeHtml(t('repPeriodCustom'))}
        </button>
      </div>
      ${
        showCustomBar
          ? `
            <div class="date-range-panel">
              <div class="form-field">
                <label class="text-xs muted">${escapeHtml(t('repDateFrom'))}</label>
                <input id="net-date-start" type="date" class="input" value="${escapeHtml(customStart)}" />
              </div>
              <div class="form-field">
                <label class="text-xs muted">${escapeHtml(t('repDateTo'))}</label>
                <input id="net-date-end" type="date" class="input" value="${escapeHtml(customEnd)}" />
              </div>
              <button type="button" class="btn btn-primary btn-sm" id="net-apply-dates">
                ${escapeHtml(t('repApplyDates'))}
              </button>
              ${dateError ? `<div class="text-xs" style="color:#FCA5A5;width:100%">${escapeHtml(dateError)}</div>` : ''}
            </div>
          `
          : ''
      }
      ${
        data?.dataInicioLabel && data?.dataFimLabel
          ? `<div class="text-xs muted mb-2">${escapeHtml(data.dataInicioLabel)} — ${escapeHtml(data.dataFimLabel)}</div>`
          : ''
      }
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

    const currencyTotals = Array.isArray(data?.faturamentoPorMoeda) ? data.faturamentoPorMoeda : [];

    root.innerHTML = `
      ${periodChips}

      <div class="grid-kpi">
        ${currencyTotals
          .map((ct) => {
            const flag = String(ct.pais || '').toUpperCase() === 'UK' ? '🇬🇧' : '🇧🇷';
            return `
              <div class="kpi-card accent">
                <div class="kpi-label">${flag} ${escapeHtml(t('netRevenueTitle', { currency: ct.moeda }))}</div>
                <div class="kpi-value tabular">${escapeHtml(formatMoney(ct.faturamento, ct.moeda))}</div>
                <div class="kpi-sub tabular">${escapeHtml(t('netAvgTicket'))}: ${escapeHtml(formatMoney(ct.ticketMedio, ct.moeda))} • ${escapeHtml(t('netPaidOrders', { count: ct.pedidosPagos }))}</div>
              </div>
            `;
          })
          .join('')}

        <div class="kpi-card emerald">
          <div class="kpi-label">${escapeHtml(t('netStoresActive'))}</div>
          <div class="kpi-value tabular">${escapeHtml(data?.lojasAtivas ?? 0)} / ${escapeHtml(data?.totalLojas ?? 0)}</div>
          <div class="kpi-sub">${escapeHtml(t('netSuspended', { count: data?.lojasSuspensas ?? 0 }))}</div>
        </div>

        <div class="kpi-card sky">
          <div class="kpi-label">${escapeHtml(t('netOrders'))}</div>
          <div class="kpi-value tabular">${escapeHtml(data?.totalPedidos ?? 0)}</div>
          <div class="kpi-sub">${escapeHtml(t('netOpenOrders', { count: data?.pedidosAbertos ?? 0 }))}</div>
        </div>

        <div class="kpi-card ${(data?.pedidosCancelados ?? 0) > 0 ? 'danger' : ''}">
          <div class="kpi-label">${escapeHtml(t('netTables'))}</div>
          <div class="kpi-value tabular">${escapeHtml(data?.mesasOcupadas ?? 0)} / ${escapeHtml(data?.totalMesas ?? 0)}</div>
          <div class="kpi-sub">${escapeHtml(t('netCancelled'))}: ${escapeHtml(data?.pedidosCancelados ?? 0)}</div>
        </div>
      </div>

      <div class="form-field mt-3" style="margin-bottom:0">
        <input
          id="network-search"
          type="search"
          class="input"
          placeholder="${escapeHtml(t('netSearchPlaceholder'))}"
          value="${escapeHtml(searchQuery)}"
          autocomplete="off"
        />
      </div>

      <div id="network-branches">${renderBranches()}</div>
    `;

    bindEvents();
  }

  function bindEvents() {
    if (!root) return;
    root.querySelectorAll('[data-period]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const next = btn.getAttribute('data-period');
        showCustomBar = false;
        dateError = '';
        if (next && next !== periodo) {
          periodo = next;
          load();
        } else {
          render();
        }
      });
    });

    root.querySelector('[data-toggle-custom]')?.addEventListener('click', () => {
      showCustomBar = !showCustomBar;
      dateError = '';
      render();
    });

    root.querySelector('#net-date-start')?.addEventListener('change', (e) => {
      customStart = e.target.value;
      dateError = '';
    });
    root.querySelector('#net-date-end')?.addEventListener('change', (e) => {
      customEnd = e.target.value;
      dateError = '';
    });

    root.querySelector('#net-apply-dates')?.addEventListener('click', () => {
      const sVal = root.querySelector('#net-date-start')?.value || customStart;
      const eVal = root.querySelector('#net-date-end')?.value || customEnd;
      if (!sVal || !eVal || sVal > eVal) {
        dateError = t('repInvalidDateRange');
        render();
        return;
      }
      customStart = sVal;
      customEnd = eVal;
      periodo = 'custom';
      dateError = '';
      load();
    });

    root.querySelector('[data-retry]')?.addEventListener('click', () => load());

    const search = root.querySelector('#network-search');
    if (search) {
      search.addEventListener('input', (e) => {
        searchQuery = e.target.value;
        const container = root.querySelector('#network-branches');
        if (container) {
          container.innerHTML = renderBranches();
          bindBranchButtons();
        }
      });
    }

    bindBranchButtons();
  }

  function bindBranchButtons() {
    root?.querySelectorAll('[data-branch-id]').forEach((btn) => {
      btn.addEventListener('click', () => {
        handleSelectBranch(btn.getAttribute('data-branch-id'));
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
    rerender() {
      render();
    },
    unmount() {
      root = null;
    },
    onRealtimeEvent() {
      // Network overview is refreshed manually or when switching periods
    },
    getTitle() {
      return data?.organizacaoNome || t('netTitle');
    },
  };
}


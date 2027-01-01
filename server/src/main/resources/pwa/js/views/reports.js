import { downloadReportCsvFile, getFullReport, loadSession } from '../api.js';
import {
  escapeHtml,
  formatChannel,
  formatMoney,
  formatPaymentMethod,
  formatRoleLabel,
  getLang,
  t,
} from '../i18n.js';

const PERIODS = [
  { key: 'hoje', labelKey: 'repPeriodToday' },
  { key: '7d', labelKey: 'repPeriod7d' },
  { key: '30d', labelKey: 'repPeriod30d' },
  { key: 'mes_atual', labelKey: 'repPeriodCurMonth' },
  { key: 'mes_anterior', labelKey: 'repPeriodPrevMonth' },
  { key: 'todos', labelKey: 'repPeriodAll' },
];

const RING_COLORS = ['#FF6B35', '#06B6D4', '#10B981', '#FFB300'];

function todayIso() {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

function shiftDaysIso(days) {
  const d = new Date();
  d.setDate(d.getDate() + days);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export function createReportsView({ getCurrency, toast }) {
  let root = null;
  let data = null;
  let periodo = 'hoje';
  let showCustomBar = false;
  let customStart = shiftDaysIso(-6);
  let customEnd = todayIso();
  let dateError = '';
  let subTab = 'summary';
  let trendMode = 'bars';
  let selectedBarIdx = -1;
  let loading = false;
  let exportingCsv = false;
  let errorMsg = '';

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    try {
      data = await getFullReport(periodo, customStart, customEnd);
      selectedBarIdx = Math.max(0, (data?.evolucaoDiaria?.length || 1) - 1);
      errorMsg = '';
    } catch (err) {
      errorMsg = err?.message || t('networkError');
      if (silent) toast(errorMsg, 'error');
    } finally {
      loading = false;
      render();
    }
  }

  async function handleExportCsv() {
    if (exportingCsv || !data) return;
    exportingCsv = true;
    render();
    try {
      const lang = getLang().startsWith('en') ? 'en' : 'pt';
      const csvText = await downloadReportCsvFile(periodo, customStart, customEnd, lang);
      const blob = new Blob([csvText], { type: 'text/csv;charset=utf-8;' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      const sTag = data.dataInicioIso || 'report';
      const eTag = data.dataFimIso || 'export';
      a.href = url;
      a.download = `relatorio-${sTag}-a-${eTag}.csv`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
    } finally {
      exportingCsv = false;
      render();
    }
  }

  function renderDeltaPill(deltaPct) {
    if (deltaPct == null || Number.isNaN(Number(deltaPct))) return '';
    const num = Number(deltaPct);
    const up = num >= 0;
    return `<span class="delta-pill ${up ? 'up' : 'down'}">${up ? '▲ +' : '▼ '}${num.toFixed(1)}%</span>`;
  }

  function renderDottedGaugeSvg(percent, label, accentColor) {
    const pct = Math.max(0, Math.min(100, Math.round(percent || 0)));
    const lit = pct > 0 ? Math.max(1, Math.round((pct / 100) * 12)) : 0;
    const dots = [];
    for (let i = 0; i < 12; i += 1) {
      const rad = ((-90 + i * 30) * Math.PI) / 180;
      const cx = 40 + 30 * Math.cos(rad);
      const cy = 40 + 30 * Math.sin(rad);
      const active = i < lit;
      dots.push(
        `<circle cx="${cx.toFixed(1)}" cy="${cy.toFixed(1)}" r="${active ? 4.2 : 3}" fill="${active ? accentColor : '#282D38'}" />`
      );
    }
    return `
      <div>
        <svg viewBox="0 0 80 80" width="76" height="76">
          ${dots.join('')}
          <text x="40" y="45" text-anchor="middle" fill="#FFFFFF" font-size="14" font-weight="800">${pct}%</text>
        </svg>
        <div class="text-xs muted">${escapeHtml(label)}</div>
      </div>
    `;
  }

  function renderConcentricRings(items, totalAmount) {
    if (!Array.isArray(items) || !items.length) {
      return `<p class="text-sm muted" style="margin:6px 0">${escapeHtml(t('repNoData'))}</p>`;
    }
    const cur = getCurrency();
    const top3 = items.slice(0, 3);
    const circles = top3
      .map((item, idx) => {
        const r = 52 - idx * 14;
        const circ = 2 * Math.PI * r;
        const pct = Math.max(0, Math.min(100, Number(item.percentual || 0)));
        const dash = ((pct / 100) * circ).toFixed(2);
        const col = RING_COLORS[idx % RING_COLORS.length];
        return `
          <circle cx="64" cy="64" r="${r}" fill="none" stroke="#282D38" stroke-width="9" />
          ${
            pct > 0
              ? `<circle cx="64" cy="64" r="${r}" fill="none" stroke="${col}" stroke-width="9" stroke-linecap="round"
                  stroke-dasharray="${dash} ${circ.toFixed(2)}" transform="rotate(-90 64 64)" />`
              : ''
          }
        `;
      })
      .join('');

    const legend = top3
      .map((item, idx) => {
        const col = RING_COLORS[idx % RING_COLORS.length];
        const pct = Number(item.percentual || 0).toFixed(0);
        return `
          <div class="ring-legend-row">
            <span><span class="ring-dot" style="background:${col}"></span>${escapeHtml(formatPaymentMethod(item.codigo))}</span>
            <strong class="tabular" style="color:${col}">${escapeHtml(formatMoney(item.valor, cur))} (${pct}%)</strong>
          </div>
        `;
      })
      .join('');

    return `
      <div class="ring-layout mb-3">
        <div style="position:relative;width:128px;height:128px;flex-shrink:0">
          <svg viewBox="0 0 128 128" width="128" height="128">${circles}</svg>
          <div style="position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;pointer-events:none">
            <strong class="tabular" style="font-size:12px;color:#fff">${escapeHtml(formatMoney(totalAmount, cur))}</strong>
            <span class="text-xs muted">${escapeHtml(t('repTotalReceived'))}</span>
          </div>
        </div>
        <div class="ring-legend">${legend}</div>
      </div>
    `;
  }

  function renderDailyTrend() {
    const series = Array.isArray(data?.evolucaoDiaria) ? data.evolucaoDiaria : [];
    const cur = getCurrency();
    if (!series.length) {
      return `<p class="text-sm muted" style="margin:6px 0">${escapeHtml(t('repNoData'))}</p>`;
    }

    const slice = series.length > 14 ? series.slice(-14) : series;
    const maxVal = Math.max(1, ...slice.map((d) => Number(d.faturamento || 0)));
    const safeIdx = selectedBarIdx >= 0 && selectedBarIdx < slice.length ? selectedBarIdx : slice.length - 1;
    const active = slice[safeIdx];

    let chartHtml = '';
    if (trendMode === 'bars') {
      chartHtml = `
        <div class="row-between text-xs mb-2">
          <span class="muted">${escapeHtml(active.data)} • ${escapeHtml(active.pedidos)} ${escapeHtml(t('netOrders').toLowerCase())}</span>
          <strong class="tabular" style="color:#FFB300">${escapeHtml(formatMoney(active.faturamento, cur))}</strong>
        </div>
        <div class="capsule-chart">
          ${slice
            .map((d, idx) => {
              const rev = Number(d.faturamento || 0);
              const hPct = rev > 0 ? Math.max(8, Math.round((rev / maxVal) * 100)) : 2;
              return `
                <div class="capsule-col ${idx === safeIdx ? 'active' : ''}" data-bar-idx="${idx}">
                  <div class="capsule-track">
                    <div class="capsule-fill ${rev > 0 ? `c${idx % 4}` : 'empty'}" style="height:${hPct}%"></div>
                  </div>
                  <span class="capsule-lbl">${escapeHtml(d.data)}</span>
                </div>
              `;
            })
            .join('')}
        </div>
      `;
    } else {
      const w = 320;
      const h = 130;
      const padX = 12;
      const padTop = 14;
      const padBot = 14;
      const drawW = w - padX * 2;
      const drawH = h - padTop - padBot;
      const pts = slice.map((d, idx) => {
        const x = slice.length === 1 ? padX + drawW / 2 : padX + (idx / (slice.length - 1)) * drawW;
        const norm = Math.max(0, Math.min(1, Number(d.faturamento || 0) / maxVal));
        const y = padTop + drawH * (1 - norm);
        return { x, y, d };
      });
      let pathD = `M ${pts[0].x.toFixed(1)} ${pts[0].y.toFixed(1)}`;
      for (let i = 0; i < pts.length - 1; i += 1) {
        const cx = ((pts[i].x + pts[i + 1].x) / 2).toFixed(1);
        pathD += ` C ${cx} ${pts[i].y.toFixed(1)}, ${cx} ${pts[i + 1].y.toFixed(1)}, ${pts[i + 1].x.toFixed(1)} ${pts[i + 1].y.toFixed(1)}`;
      }
      const areaD = `${pathD} L ${pts[pts.length - 1].x.toFixed(1)} ${(padTop + drawH).toFixed(1)} L ${pts[0].x.toFixed(1)} ${(padTop + drawH).toFixed(1)} Z`;

      chartHtml = `
        <svg viewBox="0 0 ${w} ${h}" style="width:100%;height:140px;display:block">
          <defs>
            <linearGradient id="repAreaGrad" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#06B6D4" stop-opacity="0.38" />
              <stop offset="100%" stop-color="#FF6B35" stop-opacity="0.02" />
            </linearGradient>
            <linearGradient id="repStrokeGrad" x1="0" y1="0" x2="1" y2="0">
              <stop offset="0%" stop-color="#FF6B35" />
              <stop offset="100%" stop-color="#06B6D4" />
            </linearGradient>
          </defs>
          ${pts.length >= 2 ? `<path d="${areaD}" fill="url(#repAreaGrad)" /><path d="${pathD}" fill="none" stroke="url(#repStrokeGrad)" stroke-width="3" stroke-linecap="round" />` : ''}
          ${pts.map((p) => `<circle cx="${p.x.toFixed(1)}" cy="${p.y.toFixed(1)}" r="3.5" fill="#06B6D4" stroke="#151820" stroke-width="1.5" />`).join('')}
        </svg>
        <div class="row-between text-xs muted">
          <span>${escapeHtml(slice[0].data)}</span>
          ${slice.length > 2 ? `<span>${escapeHtml(slice[Math.floor(slice.length / 2)].data)}</span>` : ''}
          <span>${escapeHtml(slice[slice.length - 1].data)}</span>
        </div>
      `;
    }

    return `
      <div class="chips mb-2">
        <button type="button" class="chip ${trendMode === 'bars' ? 'active' : ''}" data-trend="bars">${escapeHtml(t('repBarsMode'))}</button>
        <button type="button" class="chip ${trendMode === 'curve' ? 'active' : ''}" data-trend="curve">${escapeHtml(t('repCurveMode'))}</button>
      </div>
      ${chartHtml}
    `;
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
    const comp = data?.comparativo || {};
    const cur = getCurrency();
    const sessionUser = loadSession()?.usuario;
    const canSeePurchasingCost = sessionUser?.perfil === 'admin' || sessionUser?.modulosPermitidos?.compras === true;

    const totalOrd = Number(r.totalPedidos || 0);
    const paidPct = totalOrd > 0 ? Math.round((Number(r.pedidosPagos || 0) / totalOrd) * 100) : 0;
    const totalRec = Number(r.totalRecebido || 0);
    const digitalSum = (data?.porFormaPagamento || [])
      .filter((p) => ['credito', 'debito', 'pix', 'online', 'chip_pin'].includes(String(p.codigo || '').toLowerCase()))
      .reduce((acc, p) => acc + Number(p.valor || 0), 0);
    const digitalPct = totalRec > 0 ? Math.round((digitalSum / totalRec) * 100) : 0;
    const cancelPct = totalOrd + Number(r.pedidosCancelados || 0) > 0
      ? Math.round((Number(r.pedidosCancelados || 0) / (totalOrd + Number(r.pedidosCancelados || 0))) * 100)
      : 0;

    return `
      ${
        comp.disponivel
          ? `
            <div class="card mb-3">
              <div class="text-xs muted mb-2">${escapeHtml(t('repCompareVs', { period: comp.periodoAnteriorLabel || '' }))}</div>
              <div class="grid-3 text-sm" style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px">
                <div>
                  <div class="text-xs muted">${escapeHtml(t('repPrevRev'))}</div>
                  <strong class="tabular">${escapeHtml(formatMoney(comp.faturamentoAnterior, cur))}</strong>
                  <div class="mt-1">${renderDeltaPill(comp.faturamentoDeltaPct)}</div>
                </div>
                <div>
                  <div class="text-xs muted">${escapeHtml(t('repPrevOrd'))}</div>
                  <strong class="tabular">${escapeHtml(comp.pedidosAnterior ?? 0)}</strong>
                  <div class="mt-1">${renderDeltaPill(comp.pedidosDeltaPct)}</div>
                </div>
                <div>
                  <div class="text-xs muted">${escapeHtml(t('repPrevTicket'))}</div>
                  <strong class="tabular">${escapeHtml(formatMoney(comp.ticketAnterior, cur))}</strong>
                  <div class="mt-1">${renderDeltaPill(comp.ticketDeltaPct)}</div>
                </div>
              </div>
            </div>
          `
          : ''
      }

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
        <div class="gauges-trio">
          ${renderDottedGaugeSvg(paidPct, t('repPaidRate'), '#10B981')}
          ${renderDottedGaugeSvg(digitalPct, t('repCardShare'), '#06B6D4')}
          ${renderDottedGaugeSvg(cancelPct, t('repCancelRate'), cancelPct > 10 ? '#EF4444' : '#FFB300')}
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
        <h3 class="section-title mb-2">${escapeHtml(t('repDailyTrend'))}</h3>
        ${renderDailyTrend()}
      </div>

      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(t('repByPayment'))}</h3>
        ${renderConcentricRings(data?.porFormaPagamento, r.totalRecebido)}
        ${renderBars(data?.porFormaPagamento, (i) => formatPaymentMethod(i.codigo), 'emerald')}
      </div>

      <div class="card mt-3">
        <h3 class="section-title mb-2">${escapeHtml(t('repByChannel'))}</h3>
        ${renderBars(data?.porCanal, (i) => formatChannel(i.codigo), 'sky')}
      </div>

      ${
        (r.hospitalityEventosCount ?? 0) > 0 || (r.estoqueEntregasCount ?? 0) > 0
          ? `
            <div class="card mt-3">
              <h3 class="section-title mb-2">${escapeHtml(t('repNonPosCard'))}</h3>
              <div class="stack text-sm">
                ${
                  (r.hospitalityEventosCount ?? 0) > 0
                    ? `<div class="row-between"><span>${escapeHtml(t('repHospitalityRev', { count: r.hospitalityEventosCount }))}</span><strong class="tabular" style="color:#34D399">${escapeHtml(formatMoney(r.hospitalityFaturamento, cur))}</strong></div>`
                    : ''
                }
                ${
                  (r.estoqueEntregasCount ?? 0) > 0
                    ? `<div class="row-between"><span>${escapeHtml(t('repStockDeliveries', { count: r.estoqueEntregasCount }))}</span><strong class="tabular" style="color:#FCD34D">${canSeePurchasingCost ? escapeHtml(formatMoney(r.estoqueEntregasCusto, cur)) : `${escapeHtml(r.estoqueEntregasCount)}x`}</strong></div>`
                    : ''
                }
              </div>
            </div>
          `
          : ''
      }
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

    const customChipActive = periodo === 'custom' || showCustomBar;
    const periodChips = `
      <div class="chips mb-2">
        ${PERIODS.map(
          (p) => `
            <button type="button" class="chip ${periodo === p.key && !showCustomBar ? 'active' : ''}" data-period="${p.key}">
              ${escapeHtml(t(p.labelKey))}
            </button>
          `
        ).join('')}
        <button type="button" class="chip ${customChipActive ? 'active' : ''}" data-toggle-custom="1">
          📅 ${escapeHtml(t('repPeriodCustom'))}
        </button>
      </div>
      ${
        showCustomBar
          ? `
            <div class="date-range-panel">
              <div class="form-field">
                <label class="text-xs muted">${escapeHtml(t('repDateFrom'))}</label>
                <input id="rep-date-start" type="date" class="input" value="${escapeHtml(customStart)}" />
              </div>
              <div class="form-field">
                <label class="text-xs muted">${escapeHtml(t('repDateTo'))}</label>
                <input id="rep-date-end" type="date" class="input" value="${escapeHtml(customEnd)}" />
              </div>
              <button type="button" class="btn btn-primary btn-sm" id="rep-apply-dates">
                ${escapeHtml(t('repApplyDates'))}
              </button>
              ${dateError ? `<div class="text-xs" style="color:#FCA5A5;width:100%">${escapeHtml(dateError)}</div>` : ''}
            </div>
          `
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
      <div class="row-between mb-2">
        <span class="text-xs muted">${escapeHtml(rangeLabel)}</span>
        <button type="button" class="btn btn-outline btn-sm" id="rep-export-csv" ${exportingCsv || !data ? 'disabled' : ''}>
          ${exportingCsv ? '...' : `⬇ ${escapeHtml(t('repExportCsv'))}`}
        </button>
      </div>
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

    root.querySelector('#rep-date-start')?.addEventListener('change', (e) => {
      customStart = e.target.value;
      dateError = '';
    });
    root.querySelector('#rep-date-end')?.addEventListener('change', (e) => {
      customEnd = e.target.value;
      dateError = '';
    });

    root.querySelector('#rep-apply-dates')?.addEventListener('click', () => {
      const sVal = root.querySelector('#rep-date-start')?.value || customStart;
      const eVal = root.querySelector('#rep-date-end')?.value || customEnd;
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

    root.querySelector('#rep-export-csv')?.addEventListener('click', () => handleExportCsv());

    root.querySelectorAll('[data-subtab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        subTab = btn.getAttribute('data-subtab');
        render();
      });
    });

    root.querySelectorAll('[data-trend]').forEach((btn) => {
      btn.addEventListener('click', () => {
        trendMode = btn.getAttribute('data-trend') || 'bars';
        render();
      });
    });

    root.querySelectorAll('[data-bar-idx]').forEach((col) => {
      col.addEventListener('click', () => {
        selectedBarIdx = Number(col.getAttribute('data-bar-idx') || 0);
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

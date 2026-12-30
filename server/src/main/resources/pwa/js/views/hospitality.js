import {
  getHospitalityDashboard,
  postHospitalityMessage,
  updateHospitalityStatus,
} from '../api.js';
import { escapeHtml, t } from '../i18n.js';

export function createHospitalityView({ toast }) {
  let root = null;
  let data = null;
  let loading = false;
  let errorMsg = '';
  let filter = 'active';
  let busyId = null;

  async function load(silent = false) {
    if (!silent) {
      loading = true;
      errorMsg = '';
      render();
    }
    try {
      data = await getHospitalityDashboard();
      errorMsg = '';
    } catch (err) {
      errorMsg = err?.message || t('networkError');
      if (silent) toast(errorMsg, 'error');
    } finally {
      loading = false;
      render();
    }
  }

  async function patchStatus(eventId, payload) {
    if (busyId) return;
    busyId = eventId;
    render();
    try {
      await updateHospitalityStatus(eventId, payload);
      await load(true);
      toast('✓', 'success');
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
    } finally {
      busyId = null;
      render();
    }
  }

  async function sendChefNote(eventId) {
    const inp = root?.querySelector(`[data-hosp-note="${eventId}"]`);
    const text = inp?.value?.trim();
    if (!text) return;
    try {
      await postHospitalityMessage(eventId, text, 'internal_prep');
      if (inp) inp.value = '';
      await load(true);
      toast('✓', 'success');
    } catch (err) {
      toast(err?.message || t('networkError'), 'error');
    }
  }

  function filteredEvents() {
    const list = data?.events || [];
    if (filter === 'active') return list.filter((e) => ['confirmed', 'preparing', 'serving'].includes(e.status));
    if (filter === 'collection') return list.filter((e) => e.status === 'completed' && !e.equipamentosRecolhidos && e.equipamentosRetorno?.length);
    return list;
  }

  function nextAction(ev) {
    if (ev.status === 'confirmed') return { status: 'preparing', label: t('hospStartPrep') };
    if (ev.status === 'preparing') return { status: 'serving', label: t('hospMarkServing') };
    if (ev.status === 'serving') return { status: 'completed', label: t('hospMarkCompleted') };
    return null;
  }

  function render() {
    if (!root) return;
    if (loading && !data) {
      root.innerHTML = `<div class="center-state"><span class="spinner"></span><p>${escapeHtml(t('loading'))}</p></div>`;
      return;
    }
    if (errorMsg && !data) {
      root.innerHTML = `<div class="center-state"><p>${escapeHtml(errorMsg)}</p><button class="btn btn-primary" id="hosp-retry">${escapeHtml(t('retry'))}</button></div>`;
      root.querySelector('#hosp-retry')?.addEventListener('click', () => load());
      return;
    }

    const events = filteredEvents();
    const sum = data?.summary || {};

    root.innerHTML = `
      <div class="section">
        <div class="kpi-grid">
          <div class="kpi-card"><span class="kpi-label">${escapeHtml(t('hospToday'))}</span><strong class="kpi-val">${sum.todayEvents || 0}</strong></div>
          <div class="kpi-card"><span class="kpi-label">${escapeHtml(t('hospUpcoming'))}</span><strong class="kpi-val">${sum.upcomingEvents || 0}</strong></div>
          <div class="kpi-card"><span class="kpi-label">${escapeHtml(t('hospAwaitCollection'))}</span><strong class="kpi-val">${sum.awaitingCollection || 0}</strong></div>
        </div>

        <div class="filter-bar mt-2">
          <button type="button" class="filter-chip ${filter === 'active' ? 'active' : ''}" data-hosp-filter="active">${escapeHtml(t('hospFilterActive'))}</button>
          <button type="button" class="filter-chip ${filter === 'collection' ? 'active' : ''}" data-hosp-filter="collection">${escapeHtml(t('hospFilterCollection'))}</button>
          <button type="button" class="filter-chip ${filter === 'all' ? 'active' : ''}" data-hosp-filter="all">${escapeHtml(t('kdsFilterAll'))}</button>
        </div>

        ${events.length === 0 ? `<div class="empty-card">${escapeHtml(t('hospEmpty'))}</div>` : events.map((ev) => {
          const act = nextAction(ev);
          const internalMsgs = (ev.mensagens || []).filter((m) => m.canal === 'internal_prep');
          return `
            <article class="card mt-2">
              <div class="row-between">
                <div>
                  <strong>${escapeHtml(ev.codigo)} · ${escapeHtml(ev.tituloEvento)}</strong>
                  <div class="muted">${escapeHtml(ev.dataEvento)} • ${escapeHtml(ev.horaInicio)}${ev.horaRecolhimento ? ` (Rec. ${escapeHtml(ev.horaRecolhimento)})` : ''} • ${ev.quantidadePessoas} pax</div>
                  <div class="muted">📍 ${escapeHtml(ev.localSala)} · ${escapeHtml(ev.organizacaoNome)}</div>
                </div>
                <span class="pill">${escapeHtml(ev.status.toUpperCase())}</span>
              </div>

              ${ev.itens?.length ? `<ul style="margin:8px 0;padding-left:18px;font-size:0.86rem;">${ev.itens.map((i) => `<li>${i.quantidade}× ${escapeHtml(i.nome)}</li>`).join('')}</ul>` : ''}

              ${ev.alergenosEvento?.length ? `<div class="muted" style="color:#F87171;font-weight:600;margin-top:4px;">⚠️ ${escapeHtml(ev.alergenosEvento.join(', '))}</div>` : ''}

              ${ev.equipamentosRetorno?.length ? `
                <div class="row-between mt-2" style="font-size:0.84rem;">
                  <span>🧺 ${escapeHtml(ev.equipamentosRetorno.join(', '))}</span>
                  <button type="button" class="btn btn-sm ${ev.equipamentosRecolhidos ? 'btn-success' : ''}" data-hosp-equip="${ev.id}" data-val="${ev.equipamentosRecolhidos ? '0' : '1'}" ${busyId === ev.id ? 'disabled' : ''}>
                    ${ev.equipamentosRecolhidos ? escapeHtml(t('hospEquipDone')) : escapeHtml(t('hospMarkEquipReturned'))}
                  </button>
                </div>
              ` : ''}

              ${internalMsgs.length ? `
                <div style="margin-top:8px;padding:8px;border-radius:8px;background:rgba(255,255,255,0.04);font-size:0.82rem;">
                  ${internalMsgs.map((m) => `<div><strong>${escapeHtml(m.autorNome)}:</strong> ${escapeHtml(m.mensagem)}</div>`).join('')}
                </div>
              ` : ''}

              <div class="row-gap mt-2" style="display:flex;gap:8px;">
                <input type="text" class="input" data-hosp-note="${ev.id}" placeholder="${escapeHtml(t('hospChefNotePh'))}" style="flex:1;" />
                <button type="button" class="btn" data-hosp-send-note="${ev.id}">💬</button>
              </div>

              ${act ? `
                <button type="button" class="btn btn-primary btn-block mt-2" data-hosp-next="${ev.id}" data-next="${act.status}" ${busyId === ev.id ? 'disabled' : ''}>
                  ${escapeHtml(act.label)}
                </button>
              ` : ''}
            </article>
          `;
        }).join('')}
      </div>
    `;

    root.querySelectorAll('[data-hosp-filter]').forEach((b) => {
      b.addEventListener('click', () => {
        filter = b.getAttribute('data-hosp-filter');
        render();
      });
    });
    root.querySelectorAll('[data-hosp-next]').forEach((b) => {
      b.addEventListener('click', () => patchStatus(b.getAttribute('data-hosp-next'), { status: b.getAttribute('data-next'), assumeOwnership: true }));
    });
    root.querySelectorAll('[data-hosp-equip]').forEach((b) => {
      b.addEventListener('click', () => patchStatus(b.getAttribute('data-hosp-equip'), { equipamentosRecolhidos: b.getAttribute('data-val') === '1' }));
    });
    root.querySelectorAll('[data-hosp-send-note]').forEach((b) => {
      b.addEventListener('click', () => sendChefNote(b.getAttribute('data-hosp-send-note')));
    });
  }

  return {
    mount(el) { root = el; load(); },
    unmount() { root = null; },
    refresh() { load(); },
    rerender() { render(); },
    onRealtimeEvent(evt) {
      if (evt?.type === 'HOSPITALITY_EVENT_UPDATED') load(true);
    },
  };
}


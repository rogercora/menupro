const root = document.getElementById('hosp-root');
const toastEl = document.getElementById('hosp-toast');

const DIET_OPTIONS = ['Vegan', 'Vegetarian', 'Gluten-Free', 'Dairy-Free', 'Halal', 'Nut-Free'];

const ALLERGEN_LABELS = {
  en: {
    celery: 'Celery', gluten: 'Gluten', crustaceans: 'Crustaceans', eggs: 'Eggs',
    fish: 'Fish', lupin: 'Lupin', milk: 'Milk', molluscs: 'Molluscs',
    mustard: 'Mustard', nuts: 'Tree Nuts', peanuts: 'Peanuts', sesame: 'Sesame',
    soya: 'Soya', sulphites: 'Sulphites',
  },
  pt: {
    celery: 'Aipo', gluten: 'Glúten', crustaceans: 'Crustáceos', eggs: 'Ovos',
    fish: 'Peixe', lupin: 'Tremoço', milk: 'Leite', molluscs: 'Moluscos',
    mustard: 'Mostarda', nuts: 'Oleaginosas', peanuts: 'Amendoim', sesame: 'Gergelim',
    soya: 'Soja', sulphites: 'Sulfitos',
  },
};

const I18N = {
  en: {
    loading: 'Loading Hospitality Portal…',
    minNotice: 'Min notice',
    hours: 'hours',
    step1: 'Choose Catering Package',
    bespoke: 'Custom / Bespoke Event',
    bespokeDesc: 'Tailor-made menu (Gala dinner, special dietary menu or custom buffet) — we will return a tailored quote.',
    perPerson: 'pp',
    minGuests: 'Min',
    guests: 'guests',
    kitchenTag: 'Chef Prep',
    allergens: 'Allergens',
    step2: 'Optional Extras, Wines & Equipment',
    step3: 'Schedule, Location & Dietary Notes',
    eventTitle: 'Event Title *',
    eventDate: 'Event Date *',
    startTime: 'Start Time *',
    endTime: 'End Time',
    collectTime: 'Equipment Collection Time',
    location: 'Building / Room / Location *',
    headcount: 'Number of Guests *',
    dietary: 'Dietary Requirements',
    allergenNotes: 'Known Allergies in Group (UK FSA 14)',
    notes: 'Notes & Special Requests for the Manager / Chef',
    step4: 'Organiser & Billing (Cost Centre / PO)',
    org: 'Department / Company *',
    contact: 'Contact Name *',
    email: 'Email *',
    phone: 'Phone / Extension',
    costCentre: 'Cost Centre / PO Number',
    summaryTitle: 'Booking Summary',
    estTotal: 'Estimated Total',
    estBespoke: 'Quote on Request',
    submitQuote: 'Request Quote / Booking',
    submitting: 'Submitting…',
    leadTimeWarn: 'Selected date & time is inside the minimum notice window',
    trackTitle: 'Booking & Quote Status',
    copyLink: 'Copy Tracking Link',
    copied: 'Tracking link copied!',
    approveBtn: 'Approve Quote & Confirm Event',
    approving: 'Confirming…',
    approvedMsg: 'Event confirmed! Hospitality and Kitchen teams have been notified.',
    messagesTitle: 'Conversation with Manager',
    sendMsg: 'Send Reply',
    msgPlaceholder: 'Ask a question or update guest/room details…',
    itemCol: 'Item',
    qtyCol: 'Qty',
    unitCol: 'Unit',
    subCol: 'Subtotal',
    adjustment: 'Manager Adjustment',
    setupFee: 'Delivery & Setup Fee',
    finalTotal: 'Final Total',
    billing: 'B2B Billing',
    notFound: 'Hospitality portal unavailable or invalid link.',
    returnEquip: 'Equipment scheduled for collection',
    newBooking: '+ Request Another Event',
  },
  pt: {
    loading: 'Carregando Portal de Hospitality…',
    minNotice: 'Antecedência mín.',
    hours: 'horas',
    step1: 'Escolha o Pacote de Catering',
    bespoke: 'Evento Personalizado / Sob Medida',
    bespokeDesc: 'Cardápio sob medida (Jantar de gala, menu especial ou buffet personalizado) — retornaremos um orçamento.',
    perPerson: '/pessoa',
    minGuests: 'Mín.',
    guests: 'pessoas',
    kitchenTag: 'Preparo Chef',
    allergens: 'Alérgenos',
    step2: 'Extras Opcionais, Vinhos e Equipamentos',
    step3: 'Agenda, Local e Restrições Alimentares',
    eventTitle: 'Nome do Evento *',
    eventDate: 'Data do Evento *',
    startTime: 'Horário de Início *',
    endTime: 'Horário de Término',
    collectTime: 'Horário de Recolhimento',
    location: 'Prédio / Sala / Local *',
    headcount: 'Quantidade de Pessoas *',
    dietary: 'Preferências / Dietas',
    allergenNotes: 'Alergias no Grupo',
    notes: 'Observações e Pedidos Especiais para a Gerente / Chef',
    step4: 'Organizador e Faturamento (Centro de Custo / PO)',
    org: 'Departamento / Empresa *',
    contact: 'Nome do Contato *',
    email: 'E-mail *',
    phone: 'Telefone / Ramal',
    costCentre: 'Centro de Custo / Nº Pedido (PO)',
    summaryTitle: 'Resumo do Pedido',
    estTotal: 'Total Estimado',
    estBespoke: 'Orçamento sob consulta',
    submitQuote: 'Solicitar Orçamento / Reserva',
    submitting: 'Enviando…',
    leadTimeWarn: 'A data e hora selecionadas estão abaixo da antecedência mínima',
    trackTitle: 'Status do Orçamento e Evento',
    copyLink: 'Copiar Link de Acompanhamento',
    copied: 'Link copiado!',
    approveBtn: 'Aprovar Orçamento e Confirmar Evento',
    approving: 'Confirmando…',
    approvedMsg: 'Evento confirmado! A equipe de Hospitality e Cozinha já foram notificadas.',
    messagesTitle: 'Mensagens com a Gerente',
    sendMsg: 'Enviar Mensagem',
    msgPlaceholder: 'Tire dúvidas ou informe alterações de sala/pessoas…',
    itemCol: 'Item',
    qtyCol: 'Qtd',
    unitCol: 'Unit.',
    subCol: 'Subtotal',
    adjustment: 'Ajuste da Gerente',
    setupFee: 'Taxa de Entrega & Montagem',
    finalTotal: 'Total Final',
    billing: 'Faturamento B2B',
    notFound: 'Portal de Hospitality indisponível ou link inválido.',
    returnEquip: 'Materiais previstos para recolhimento',
    newBooking: '+ Solicitar Novo Evento',
  },
};

const state = {
  mode: 'store', // store | track
  slug: null,
  token: null,
  store: null,
  track: null,
  selectedPkgId: null,
  sobMedida: false,
  extrasQty: {},
  selectedAllergens: [],
  selectedDiets: [],
  form: {
    tituloEvento: '',
    dataEvento: '',
    horaInicio: '10:00',
    horaFim: '12:00',
    horaRecolhimento: '12:30',
    localSala: '',
    quantidadePessoas: 15,
    organizacaoNome: '',
    contatoNome: '',
    contatoEmail: '',
    contatoTelefone: '',
    costCentrePo: '',
    observacoesCliente: '',
  },
  submitting: false,
  error: '',
};

function langKey(raw) {
  return String(raw || '').toLowerCase().startsWith('pt') ? 'pt' : 'en';
}

function tr(key) {
  const lk = langKey(state.store?.language || state.track?.language);
  return I18N[lk][key] || key;
}

function allergenName(code) {
  const lk = langKey(state.store?.language || state.track?.language);
  return ALLERGEN_LABELS[lk][code] || code;
}

function money(val) {
  const sym = state.store?.currencySymbol || state.track?.currencySymbol || '£';
  return `${sym}${Number(val || 0).toFixed(2)}`;
}

function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function showToast(msg) {
  toastEl.textContent = msg;
  toastEl.hidden = false;
  setTimeout(() => { toastEl.hidden = true; }, 3200);
}

function setAccentColor(hex) {
  if (/^#[0-9A-Fa-f]{6}$/.test(hex || '')) {
    document.documentElement.style.setProperty('--accent', hex);
  }
}

function defaultMinDate(minHours, startTime = '10:00') {
  const minMs = Number(minHours || 24) * 3600 * 1000;
  const d = new Date(Date.now() + Math.max(24, Number(minHours || 24) + 2) * 3600 * 1000);
  let dateStr = d.toISOString().slice(0, 10);
  const candidate = new Date(`${dateStr}T${startTime}:00`);
  if (!Number.isNaN(candidate.getTime()) && candidate.getTime() < Date.now() + minMs) {
    d.setUTCDate(d.getUTCDate() + 1);
    dateStr = d.toISOString().slice(0, 10);
  }
  return dateStr;
}

function isInsideLeadTime() {
  if (!state.store || !state.form.dataEvento || !state.form.horaInicio) return false;
  const target = new Date(`${state.form.dataEvento}T${state.form.horaInicio}:00`);
  if (Number.isNaN(target.getTime())) return false;
  const minMs = Number(state.store.antecedenciaMinimaHoras || 0) * 3600 * 1000;
  return target.getTime() < Date.now() + minMs;
}

async function init() {
  const path = window.location.pathname.replace(/\/+$/, '');
  const parts = path.split('/').filter(Boolean); // ['hospitality', ...]
  if (parts[0] === 'hospitality' && parts[1] === 'track' && parts[2]) {
    state.mode = 'track';
    state.token = decodeURIComponent(parts[2]);
    await loadTracking();
    return;
  }
  if (parts[0] === 'hospitality' && parts[1]) {
    state.slug = decodeURIComponent(parts[1]);
  } else {
    const res = await fetch('/api/public/hospitality/default-store').then((r) => r.json()).catch(() => null);
    state.slug = res?.data?.slug || '';
  }
  await loadStore();
}

async function loadStore() {
  if (!state.slug) {
    renderSlugPrompt();
    return;
  }
  const res = await fetch(`/api/public/hospitality/store/${encodeURIComponent(state.slug)}`).then((r) => r.json()).catch(() => null);
  if (!res?.success || !res.data) {
    renderError(res?.error || tr('notFound'));
    return;
  }
  state.store = res.data;
  setAccentColor(res.data.accentColor);
  if (!state.form.dataEvento) {
    state.form.dataEvento = defaultMinDate(res.data.antecedenciaMinimaHoras, state.form.horaInicio);
  }
  if (res.data.packages?.length && !state.selectedPkgId && !state.sobMedida) {
    state.selectedPkgId = res.data.packages[0].id;
    state.form.quantidadePessoas = Math.max(state.form.quantidadePessoas, res.data.packages[0].minimoPessoas || 10);
  }
  renderStore();
}

function renderSlugPrompt() {
  root.innerHTML = `
    <header class="hosp-header">
      <div class="hosp-header-inner">
        <div class="hosp-brand">
          <div class="hosp-logo" style="display:flex;align-items:center;justify-content:center;font-weight:800;">H</div>
          <div>
            <h1>Corporate Hospitality Portal</h1>
            <p>Access your company or venue catering page</p>
          </div>
        </div>
      </div>
    </header>
    <div class="hosp-main single">
      <div class="hosp-card">
        <h2 style="margin-top:0">Enter Venue Code / Link</h2>
        <p style="color:var(--muted);font-size:0.9rem;">
          Ask your hospitality manager for the direct store link (for example <code>/hospitality/london-met</code>), or enter the venue code below:
        </p>
        <div style="display:flex;gap:10px;margin-top:12px;flex-wrap:wrap;">
          <input id="slug-lookup-input" style="flex:1;min-width:220px;padding:11px 14px;border:1px solid #CBD5E1;border-radius:9px;font-size:0.96rem;" placeholder="e.g. london-met" />
          <button id="slug-lookup-btn" class="hosp-btn primary" style="width:auto;">Open Portal</button>
        </div>
      </div>
    </div>
  `;
  const go = () => {
    const raw = (document.getElementById('slug-lookup-input')?.value || '').trim().toLowerCase();
    if (!raw) return;
    window.location.href = `/hospitality/${encodeURIComponent(raw)}`;
  };
  document.getElementById('slug-lookup-btn')?.addEventListener('click', go);
  document.getElementById('slug-lookup-input')?.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') go();
  });
}

async function loadTracking() {
  const res = await fetch(`/api/public/hospitality/track/${encodeURIComponent(state.token)}`).then((r) => r.json()).catch(() => null);
  if (!res?.success || !res.data) {
    renderError(res?.error || tr('notFound'));
    return;
  }
  state.track = res.data;
  setAccentColor(res.data.accentColor);
  renderTrack();
}

function renderError(msg) {
  root.innerHTML = `
    <div class="hosp-main single">
      <div class="hosp-card">
        <h2>Hospitality Portal</h2>
        <div class="hosp-alert danger">${esc(msg)}</div>
      </div>
    </div>
  `;
}

function renderHeader(info, subtitle) {
  const logo = info.logoUrl
    ? `<img src="${esc(info.logoUrl)}" class="hosp-logo" alt="Logo" />`
    : `<div class="hosp-logo" style="display:flex;align-items:center;justify-content:center;font-weight:800;">H</div>`;
  const minBadge = info.antecedenciaMinimaHoras != null
    ? `<span class="hosp-badge">${esc(tr('minNotice'))}: ${Number(info.antecedenciaMinimaHoras)} ${esc(tr('hours'))}</span>`
    : '';
  return `
    <header class="hosp-header">
      <div class="hosp-header-inner">
        <div class="hosp-brand">
          ${logo}
          <div>
            <h1>${esc(info.tituloPortal || `${info.storeName} Hospitality`)}</h1>
            <p>${esc(subtitle || info.descricaoPortal || '')}</p>
          </div>
        </div>
        <div class="hosp-meta-badges">
          ${minBadge}
        </div>
      </div>
    </header>
  `;
}

function selectedPackage() {
  if (state.sobMedida || !state.selectedPkgId) return null;
  return (state.store?.packages || []).find((p) => p.id === state.selectedPkgId) || null;
}

function calcEstimate() {
  const pkg = selectedPackage();
  const guests = Math.max(1, Number(state.form.quantidadePessoas || 1));
  let total = pkg ? guests * Number(pkg.preco || 0) : 0;
  for (const ex of (state.store?.extras || [])) {
    const q = Number(state.extrasQty[ex.id] || 0);
    if (q > 0) total += q * Number(ex.preco || 0);
  }
  return { pkg, guests, total };
}

function renderStore() {
  const s = state.store;
  const est = calcEstimate();
  const leadWarn = isInsideLeadTime();
  const minGuestsInvalid = est.pkg && est.guests < Number(est.pkg.minimoPessoas || 1);

  const pkgCards = (s.packages || []).map((p) => {
    const selected = !state.sobMedida && state.selectedPkgId === p.id;
    const itemsHtml = (p.itensInclusos || []).slice(0, 5).map((i) => `<li>${esc(i)}</li>`).join('');
    const allergensHtml = (p.alergenos || []).map((a) => `<span class="hosp-chip allergen">${esc(allergenName(a))}</span>`).join('');
    const kitchenBadge = p.envolveCozinha ? `<span class="hosp-chip kitchen">${esc(tr('kitchenTag'))}</span>` : '';
    return `
      <div class="hosp-pkg ${selected ? 'selected' : ''}" data-pkg-id="${esc(p.id)}">
        <div>
          <div class="hosp-pkg-head">
            <h3 class="hosp-pkg-title">${esc(p.nome)}</h3>
            <span class="hosp-pkg-price">${money(p.preco)} ${esc(tr('perPerson'))}</span>
          </div>
          ${p.descricao ? `<p class="hosp-pkg-desc">${esc(p.descricao)}</p>` : ''}
          ${itemsHtml ? `<ul class="hosp-pkg-list">${itemsHtml}</ul>` : ''}
        </div>
        <div class="hosp-chip-row">
          <span class="hosp-chip">${esc(tr('minGuests'))} ${p.minimoPessoas} ${esc(tr('guests'))}</span>
          ${kitchenBadge}
          ${allergensHtml}
        </div>
      </div>
    `;
  }).join('');

  const bespokeCard = `
    <div class="hosp-pkg ${state.sobMedida ? 'selected' : ''}" data-pkg-id="BESPOKE">
      <div>
        <div class="hosp-pkg-head">
          <h3 class="hosp-pkg-title">${esc(tr('bespoke'))}</h3>
          <span class="hosp-pkg-price">Quote</span>
        </div>
        <p class="hosp-pkg-desc">${esc(tr('bespokeDesc'))}</p>
      </div>
    </div>
  `;

  const extrasHtml = (s.extras || []).map((ex) => {
    const q = Number(state.extrasQty[ex.id] || 0);
    return `
      <div class="hosp-extra-row">
        <div>
          <strong>${esc(ex.nome)}</strong>
          <div style="font-size:0.82rem;color:var(--muted)">${esc(ex.descricao || '')} · <strong>${money(ex.preco)}</strong></div>
        </div>
        <div class="hosp-stepper">
          <button type="button" data-extra-dec="${esc(ex.id)}">−</button>
          <span>${q}</span>
          <button type="button" data-extra-inc="${esc(ex.id)}">+</button>
        </div>
      </div>
    `;
  }).join('');

  const summaryExtras = (s.extras || [])
    .filter((ex) => Number(state.extrasQty[ex.id] || 0) > 0)
    .map((ex) => {
      const q = Number(state.extrasQty[ex.id]);
      return `<div class="hosp-summary-line"><span>${q}× ${esc(ex.nome)}</span><strong>${money(q * ex.preco)}</strong></div>`;
    }).join('');

  root.innerHTML = `
    ${renderHeader(s)}
    <main class="hosp-main">
      <div>
        <section class="hosp-card">
          <h2 class="hosp-section-title"><span class="hosp-step-num">1</span>${esc(tr('step1'))}</h2>
          <div class="hosp-pkg-grid">${pkgCards}${bespokeCard}</div>
        </section>

        ${(s.extras && s.extras.length) ? `
          <section class="hosp-card">
            <h2 class="hosp-section-title"><span class="hosp-step-num">2</span>${esc(tr('step2'))}</h2>
            <div class="hosp-extras-list">${extrasHtml}</div>
          </section>
        ` : ''}

        <section class="hosp-card">
          <h2 class="hosp-section-title"><span class="hosp-step-num">${(s.extras && s.extras.length) ? 3 : 2}</span>${esc(tr('step3'))}</h2>
          ${leadWarn ? `<div class="hosp-alert warn">${esc(tr('leadTimeWarn'))} (${s.antecedenciaMinimaHoras}h).</div>` : ''}
          ${minGuestsInvalid ? `<div class="hosp-alert warn">${esc(tr('minGuests'))} ${est.pkg.minimoPessoas} ${esc(tr('guests'))} — ${esc(est.pkg.nome)}.</div>` : ''}
          <div class="hosp-form-grid">
            <div class="hosp-field full">
              <label>${esc(tr('eventTitle'))}</label>
              <input data-bind="tituloEvento" value="${esc(state.form.tituloEvento)}" placeholder="e.g. Faculty Board Lunch / Coffee Morning" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('eventDate'))}</label>
              <input type="date" data-bind="dataEvento" value="${esc(state.form.dataEvento)}" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('headcount'))}</label>
              <input type="number" min="1" data-bind="quantidadePessoas" value="${esc(state.form.quantidadePessoas)}" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('startTime'))}</label>
              <input type="time" data-bind="horaInicio" value="${esc(state.form.horaInicio)}" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('collectTime'))}</label>
              <input type="time" data-bind="horaRecolhimento" value="${esc(state.form.horaRecolhimento)}" />
            </div>
            <div class="hosp-field full">
              <label>${esc(tr('location'))}</label>
              <input data-bind="localSala" value="${esc(state.form.localSala)}" placeholder="e.g. Tower Building, Room TM1-04" />
            </div>
            <div class="hosp-field full">
              <label>${esc(tr('dietary'))}</label>
              <div class="hosp-check-grid">
                ${DIET_OPTIONS.map((d) => `
                  <span class="hosp-check-pill ${state.selectedDiets.includes(d) ? 'checked' : ''}" data-diet="${esc(d)}">${esc(d)}</span>
                `).join('')}
              </div>
            </div>
            <div class="hosp-field full">
              <label>${esc(tr('allergenNotes'))}</label>
              <div class="hosp-check-grid">
                ${(s.validAllergens || []).map((a) => `
                  <span class="hosp-check-pill ${state.selectedAllergens.includes(a) ? 'checked' : ''}" data-allergen="${esc(a)}">${esc(allergenName(a))}</span>
                `).join('')}
              </div>
            </div>
            <div class="hosp-field full">
              <label>${esc(tr('notes'))}</label>
              <textarea rows="3" data-bind="observacoesCliente" placeholder="Wines, specific menu requests, building access code...">${esc(state.form.observacoesCliente)}</textarea>
            </div>
          </div>
        </section>

        <section class="hosp-card">
          <h2 class="hosp-section-title"><span class="hosp-step-num">${(s.extras && s.extras.length) ? 4 : 3}</span>${esc(tr('step4'))}</h2>
          <div class="hosp-form-grid">
            <div class="hosp-field">
              <label>${esc(tr('org'))}</label>
              <input data-bind="organizacaoNome" value="${esc(state.form.organizacaoNome)}" placeholder="e.g. School of Computing" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('costCentre'))}</label>
              <input data-bind="costCentrePo" value="${esc(state.form.costCentrePo)}" placeholder="e.g. CC-4021 / PO-8821" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('contact'))}</label>
              <input data-bind="contatoNome" value="${esc(state.form.contatoNome)}" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('email'))}</label>
              <input type="email" data-bind="contatoEmail" value="${esc(state.form.contatoEmail)}" />
            </div>
            <div class="hosp-field">
              <label>${esc(tr('phone'))}</label>
              <input data-bind="contatoTelefone" value="${esc(state.form.contatoTelefone)}" />
            </div>
          </div>
        </section>
      </div>

      <aside class="hosp-card hosp-summary">
        <h3 style="margin-top:0">${esc(tr('summaryTitle'))}</h3>
        ${state.error ? `<div class="hosp-alert danger">${esc(state.error)}</div>` : ''}
        <div class="hosp-summary-line">
          <span>${est.pkg ? `${esc(est.pkg.nome)} (${est.guests}×)` : esc(tr('bespoke'))}</span>
          <strong>${est.pkg ? money(est.guests * est.pkg.preco) : '—'}</strong>
        </div>
        ${summaryExtras}
        <div class="hosp-summary-total">
          <span>${esc(est.pkg ? tr('estTotal') : tr('estBespoke'))}</span>
          <span style="color:var(--accent)">${est.total > 0 ? money(est.total) : tr('estBespoke')}</span>
        </div>
        <div style="margin-top:16px">
          <button id="submit-hosp-btn" class="hosp-btn primary" ${state.submitting || leadWarn || minGuestsInvalid ? 'disabled' : ''}>
            ${esc(state.submitting ? tr('submitting') : tr('submitQuote'))}
          </button>
        </div>
      </aside>
    </main>
  `;

  bindStoreEvents();
}

function bindStoreEvents() {
  root.querySelectorAll('[data-pkg-id]').forEach((el) => {
    el.addEventListener('click', () => {
      const id = el.getAttribute('data-pkg-id');
      if (id === 'BESPOKE') {
        state.sobMedida = true;
        state.selectedPkgId = null;
      } else {
        state.sobMedida = false;
        state.selectedPkgId = id;
        const pkg = (state.store?.packages || []).find((p) => p.id === id);
        if (pkg && state.form.quantidadePessoas < pkg.minimoPessoas) {
          state.form.quantidadePessoas = pkg.minimoPessoas;
        }
      }
      renderStore();
    });
  });

  root.querySelectorAll('[data-extra-inc]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const id = btn.getAttribute('data-extra-inc');
      state.extrasQty[id] = Number(state.extrasQty[id] || 0) + 1;
      renderStore();
    });
  });
  root.querySelectorAll('[data-extra-dec]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const id = btn.getAttribute('data-extra-dec');
      state.extrasQty[id] = Math.max(0, Number(state.extrasQty[id] || 0) - 1);
      renderStore();
    });
  });

  root.querySelectorAll('[data-diet]').forEach((el) => {
    el.addEventListener('click', () => {
      const d = el.getAttribute('data-diet');
      state.selectedDiets = state.selectedDiets.includes(d)
        ? state.selectedDiets.filter((x) => x !== d)
        : [...state.selectedDiets, d];
      renderStore();
    });
  });
  root.querySelectorAll('[data-allergen]').forEach((el) => {
    el.addEventListener('click', () => {
      const a = el.getAttribute('data-allergen');
      state.selectedAllergens = state.selectedAllergens.includes(a)
        ? state.selectedAllergens.filter((x) => x !== a)
        : [...state.selectedAllergens, a];
      renderStore();
    });
  });

  root.querySelectorAll('[data-bind]').forEach((inp) => {
    inp.addEventListener('input', () => {
      const key = inp.getAttribute('data-bind');
      state.form[key] = inp.type === 'number' ? Number(inp.value || 1) : inp.value;
    });
    if (inp.type === 'date' || inp.type === 'time' || inp.type === 'number') {
      inp.addEventListener('change', () => renderStore());
    }
  });

  const btn = document.getElementById('submit-hosp-btn');
  if (btn) btn.addEventListener('click', submitRequest);
}

async function submitRequest() {
  state.error = '';
  state.submitting = true;
  renderStore();

  const extras = Object.entries(state.extrasQty)
    .filter(([, q]) => Number(q) > 0)
    .map(([pacoteId, quantidade]) => ({ pacoteId, quantidade: Number(quantidade) }));

  const payload = {
    ...state.form,
    quantidadePessoas: Number(state.form.quantidadePessoas || 1),
    pacoteId: state.sobMedida ? null : state.selectedPkgId,
    sobMedida: state.sobMedida,
    extras,
    alergenosEvento: state.selectedAllergens,
    restricoesDieteticas: state.selectedDiets,
  };

  try {
    const res = await fetch(`/api/public/hospitality/store/${encodeURIComponent(state.slug)}/request`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    }).then((r) => r.json());
    if (!res?.success || !res.data) {
      state.error = res?.error || 'Could not submit request';
      state.submitting = false;
      renderStore();
      return;
    }
    state.submitting = false;
    state.mode = 'track';
    state.token = res.data.tokenAcompanhamento;
    window.history.replaceState({}, '', `/hospitality/track/${encodeURIComponent(state.token)}`);
    await loadTracking();
  } catch (err) {
    state.submitting = false;
    state.error = String(err.message || 'Network error');
    renderStore();
  }
}

function renderTrack() {
  const tData = state.track;
  const ev = tData.event;
  const stages = ['quote_requested', 'quote_sent', 'confirmed', 'preparing', 'serving', 'completed'];
  const idx = stages.indexOf(ev.status);

  const stageChips = stages.map((st, i) => {
    const cls = i < idx ? 'done' : i === idx ? 'current' : '';
    return `<span class="hosp-stage ${cls}">${esc(st.replace('_', ' ').toUpperCase())}</span>`;
  }).join('');

  const itemsRows = (ev.itens || []).map((it) => `
    <tr>
      <td>${esc(it.nome)}</td>
      <td class="num">${it.quantidade}</td>
      <td class="num">${money(it.precoUnitario)}</td>
      <td class="num"><strong>${money(it.subtotal)}</strong></td>
    </tr>
  `).join('');

  const msgsHtml = (ev.mensagens || []).map((m) => `
    <div class="hosp-msg ${m.autorTipo === 'client' ? 'client' : 'manager'}">
      <small>${esc(m.autorNome)} · ${esc(m.createdAt.slice(0, 16).replace('T', ' '))}</small>
      <div>${esc(m.mensagem)}</div>
    </div>
  `).join('');

  root.innerHTML = `
    ${renderHeader({ ...tData, tituloPortal: `${tData.storeName} · ${ev.codigo}` }, `${ev.tituloEvento} — ${ev.organizacaoNome}`)}
    <main class="hosp-main single">
      <section class="hosp-card">
        <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;">
          <div>
            <span class="hosp-badge accent">${esc(ev.codigo)}</span>
            <span class="hosp-badge light">${esc(ev.dataEvento)} · ${esc(ev.horaInicio)}${ev.horaRecolhimento ? ` (Collect ${esc(ev.horaRecolhimento)})` : ''}</span>
            <h2 style="margin:8px 0 4px">${esc(ev.tituloEvento)}</h2>
            <p style="margin:0;color:var(--muted)">${esc(ev.localSala)} · ${ev.quantidadePessoas} ${esc(tr('guests'))}${ev.costCentrePo ? ` · Cost Centre/PO: <strong>${esc(ev.costCentrePo)}</strong>` : ''}</p>
          </div>
          <button id="copy-track-btn" class="hosp-btn secondary">${esc(tr('copyLink'))}</button>
        </div>

        <div class="hosp-timeline">${stageChips}</div>

        ${ev.status === 'quote_sent' ? `
          <div class="hosp-alert ok" style="display:flex;flex-direction:column;gap:10px;">
            <div><strong>Manager Quote Ready!</strong> ${ev.respostaGerente ? esc(ev.respostaGerente) : ''}</div>
            <button id="approve-quote-btn" class="hosp-btn confirm">${esc(tr('approveBtn'))} (${money(ev.totalFinal)})</button>
          </div>
        ` : ''}
        ${ev.status === 'confirmed' ? `<div class="hosp-alert ok">${esc(tr('approvedMsg'))}</div>` : ''}
        ${ev.status === 'cancelled' ? `<div class="hosp-alert danger">Cancelled</div>` : ''}

        <table class="hosp-table">
          <thead>
            <tr><th>${esc(tr('itemCol'))}</th><th class="num">${esc(tr('qtyCol'))}</th><th class="num">${esc(tr('unitCol'))}</th><th class="num">${esc(tr('subCol'))}</th></tr>
          </thead>
          <tbody>
            ${itemsRows}
            ${ev.ajusteValor !== 0 ? `<tr><td colspan="3">${esc(tr('adjustment'))}</td><td class="num">${money(ev.ajusteValor)}</td></tr>` : ''}
            ${ev.taxaEntregaMontagem > 0 ? `<tr><td colspan="3">${esc(tr('setupFee'))}</td><td class="num">${money(ev.taxaEntregaMontagem)}</td></tr>` : ''}
            <tr><td colspan="3"><strong>${esc(tr('finalTotal'))}</strong> (${esc(ev.pagamentoStatus.toUpperCase())}${ev.faturaReferencia ? ` · ${esc(ev.faturaReferencia)}` : ''})</td><td class="num"><strong>${money(ev.totalFinal)}</strong></td></tr>
          </tbody>
        </table>

        ${(ev.alergenosEvento?.length || ev.restricoesDieteticas?.length) ? `
          <div class="hosp-chip-row" style="margin-top:14px;">
            ${(ev.restricoesDieteticas || []).map((d) => `<span class="hosp-chip">${esc(d)}</span>`).join('')}
            ${(ev.alergenosEvento || []).map((a) => `<span class="hosp-chip allergen">${esc(allergenName(a))}</span>`).join('')}
          </div>
        ` : ''}

        ${(ev.equipamentosRetorno?.length) ? `
          <p style="margin-top:12px;font-size:0.84rem;color:var(--muted);">
            <strong>${esc(tr('returnEquip'))}:</strong> ${esc(ev.equipamentosRetorno.join(', '))}
          </p>
        ` : ''}
      </section>

      <section class="hosp-card">
        <h3 style="margin-top:0">${esc(tr('messagesTitle'))}</h3>
        <div class="hosp-msgs">${msgsHtml || '<p style="color:var(--muted);font-size:0.86rem">—</p>'}</div>
        <div style="display:flex;gap:8px;">
          <input id="track-msg-input" style="flex:1;padding:10px 12px;border:1px solid #CBD5E1;border-radius:9px;" placeholder="${esc(tr('msgPlaceholder'))}" />
          <button id="track-msg-btn" class="hosp-btn secondary">${esc(tr('sendMsg'))}</button>
        </div>
      </section>
    </main>
  `;

  document.getElementById('copy-track-btn')?.addEventListener('click', () => {
    navigator.clipboard?.writeText(window.location.href);
    showToast(tr('copied'));
  });
  document.getElementById('approve-quote-btn')?.addEventListener('click', async (e) => {
    e.currentTarget.disabled = true;
    e.currentTarget.textContent = tr('approving');
    const res = await fetch(`/api/public/hospitality/track/${encodeURIComponent(state.token)}/approve`, { method: 'POST' }).then((r) => r.json());
    if (res?.success) {
      showToast(tr('approvedMsg'));
      await loadTracking();
    } else {
      showToast(res?.error || 'Error');
      renderTrack();
    }
  });
  document.getElementById('track-msg-btn')?.addEventListener('click', async () => {
    const inp = document.getElementById('track-msg-input');
    const text = inp?.value?.trim();
    if (!text) return;
    const res = await fetch(`/api/public/hospitality/track/${encodeURIComponent(state.token)}/message`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mensagem: text, canal: 'client_quote' }),
    }).then((r) => r.json());
    if (res?.success) {
      await loadTracking();
    } else {
      showToast(res?.error || 'Error');
    }
  });
}

init();


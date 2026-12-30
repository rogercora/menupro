import {
  clearSession,
  getApiBase,
  getSettings,
  loadSession,
  loadSettings,
  login,
  logout,
  RealtimeClient,
  returnToNetwork,
  setApiBase,
  setAuthExpiredHandler,
} from './api.js';
import {
  clearSessionLang,
  escapeHtml,
  formatRoleLabel,
  getLang,
  normalizeLang,
  setSessionLang,
  t,
} from './i18n.js';
import { createCourierView } from './views/courier.js';
import { createHospitalityView } from './views/hospitality.js';
import { createKitchenView } from './views/kitchen.js';
import { createNetworkView } from './views/network.js';
import { createReportsView } from './views/reports.js';
import { createStockView } from './views/stock.js';

const IOS_DISMISS_KEY = 'md_ios_install_dismissed';

const state = {
  session: loadSession(),
  settings: loadSettings(),
  activeTab: null,
  wsStatus: 'offline',
  loginError: '',
  loginBusy: false,
  returningNet: false,
  showPassword: false,
};

let currentView = null;
let realtime = null;

const appRoot = document.getElementById('app');
const toastRoot = document.getElementById('toast-root');
const offlineBanner = document.getElementById('offline-banner');
const iosInstallBanner = document.getElementById('ios-install-banner');

function toast(message, kind = 'info') {
  if (!toastRoot || !message) return;
  const el = document.createElement('div');
  el.className = `toast ${kind}`;
  el.textContent = String(message);
  toastRoot.appendChild(el);
  setTimeout(() => {
    el.style.opacity = '0';
    el.style.transition = 'opacity 0.25s ease';
    setTimeout(() => el.remove(), 260);
  }, 3400);
}

function getCurrency() {
  return state.settings?.moeda || 'GBP';
}

function getUser() {
  return state.session?.usuario || null;
}

function isModuleOn(key) {
  const mods = state.settings?.modulosAtivos;
  if (!mods || typeof mods !== 'object') return true;
  if (!(key in mods)) return true;
  return Boolean(mods[key]);
}

function hasUserModule(usuario, key) {
  if (!usuario) return false;
  if (!isModuleOn(key)) return false;
  if (usuario.perfil === 'admin') return true;
  const userMods = usuario.modulosPermitidos;
  if (userMods && typeof userMods === 'object' && Object.prototype.hasOwnProperty.call(userMods, key)) {
    return Boolean(userMods[key]);
  }
  return true;
}

function hasStockAccess(usuario) {
  if (!usuario) return false;
  if (!isModuleOn('estoque')) return false;
  if (usuario.perfil === 'admin' || usuario.perfil === 'gerente') return true;
  if (usuario.perfil === 'cliente_mesa' || usuario.perfil === 'super_admin' || usuario.perfil === 'admin_rede') return false;
  return hasUserModule(usuario, 'estoque') || hasUserModule(usuario, 'compras') || Boolean(usuario.acessoEstoque);
}

function getAvailableTabs(usuario) {
  if (!usuario) return [];
  const role = usuario.perfil;
  if (role === 'admin_rede') return [{ key: 'network', icon: '🏢', labelKey: 'netTitle' }];
  if (role === 'cliente_mesa' || role === 'super_admin') return [];

  const tabs = [];
  if (
    (role === 'admin' || role === 'gerente' || usuario?.modulosPermitidos?.relatorios === true) &&
    hasUserModule(usuario, 'relatorios')
  ) {
    tabs.push({ key: 'reports', icon: '📊', labelKey: 'tabReports' });
  }
  if (hasUserModule(usuario, 'cozinha')) {
    tabs.push({ key: 'kitchen', icon: '👨‍🍳', labelKey: 'tabKitchen' });
  }
  if (hasUserModule(usuario, 'delivery')) {
    tabs.push({ key: 'courier', icon: '🛵', labelKey: 'tabCourier' });
  }
  if (hasStockAccess(usuario)) {
    tabs.push({ key: 'stock', icon: '📦', labelKey: 'tabStock' });
  }
  if (hasUserModule(usuario, 'hospitality')) {
    tabs.push({ key: 'hospitality', icon: '🥂', labelKey: 'tabHospitality' });
  }
  return tabs;
}

function updateOfflineBanner() {
  if (!offlineBanner) return;
  const offline = !navigator.onLine;
  offlineBanner.hidden = !offline;
  offlineBanner.textContent = offline ? t('offlineBanner') : '';
}

function renderIosInstallBanner() {
  if (!iosInstallBanner) return;
  const ua = navigator.userAgent || '';
  const isIos = /iPad|iPhone|iPod/.test(ua) && !window.MSStream;
  const isStandalone =
    window.matchMedia?.('(display-mode: standalone)')?.matches ||
    window.navigator.standalone === true;
  let dismissed = false;
  try {
    dismissed = localStorage.getItem(IOS_DISMISS_KEY) === '1';
  } catch {
    dismissed = false;
  }

  if (!isIos || isStandalone || dismissed) {
    iosInstallBanner.hidden = true;
    return;
  }

  iosInstallBanner.hidden = false;
  iosInstallBanner.innerHTML = `
    <span style="font-size:18px">📲</span>
    <span class="grow">${t('iosInstallHtml')}</span>
    <button type="button" class="install-dismiss" aria-label="${escapeHtml(t('dismiss'))}">×</button>
  `;
  iosInstallBanner.querySelector('.install-dismiss')?.addEventListener('click', () => {
    try {
      localStorage.setItem(IOS_DISMISS_KEY, '1');
    } catch {
      // Ignore
    }
    iosInstallBanner.hidden = true;
  });
}

function langSwitchHtml() {
  const lang = getLang();
  return `
    <div class="lang-switch" role="group" aria-label="Language">
      <button type="button" class="lang-btn ${lang === 'pt' ? 'active' : ''}" data-lang="pt">PT</button>
      <button type="button" class="lang-btn ${lang === 'en' ? 'active' : ''}" data-lang="en">EN</button>
    </div>
  `;
}

function bindLangButtons(container) {
  const user = getUser();
  if (user?.perfil !== 'super_admin') return;
  container.querySelectorAll('[data-lang]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.getAttribute('data-lang');
      if (next && next !== getLang()) {
        setSessionLang(next);
        updateOfflineBanner();
        renderIosInstallBanner();
        if (state.session) {
          renderShell(false);
          currentView?.rerender?.();
        } else {
          renderLogin();
        }
      }
    });
  });
}

function wsStatusLabel(status) {
  if (status === 'connected') return t('wsConnected');
  if (status === 'reconnecting') return t('wsReconnecting');
  return t('wsOffline');
}

function updateWsIndicator() {
  const dot = appRoot?.querySelector('#ws-dot');
  const lbl = appRoot?.querySelector('#ws-label');
  if (dot) {
    dot.className = `ws-dot ${state.wsStatus}`;
  }
  if (lbl) {
    lbl.textContent = wsStatusLabel(state.wsStatus);
  }
}

function stopRealtime() {
  realtime?.stop();
  realtime = null;
  state.wsStatus = 'offline';
}

function startRealtime() {
  const user = getUser();
  if (!user || user.perfil === 'admin_rede' || user.perfil === 'super_admin') {
    stopRealtime();
    return;
  }
  if (!realtime) {
    realtime = new RealtimeClient({
      onStatus: (status) => {
        state.wsStatus = status;
        updateWsIndicator();
      },
      onEvent: (event) => {
        if (event?.type === 'settings_updated') {
          syncSettingsAndRefresh();
          return;
        }
        currentView?.onRealtimeEvent?.(event);
      },
    });
  }
  realtime.start();
}

async function syncSettingsAndRefresh() {
  const user = getUser();
  if (!user || user.perfil === 'admin_rede' || user.perfil === 'super_admin') return;
  try {
    const cfg = await getSettings();
    if (cfg) {
      state.settings = cfg;
      // Always lock language strictly to the store's region
      const storeLang = normalizeLang(cfg.idioma || (cfg.pais === 'UK' ? 'en-GB' : 'pt-BR'));
      setSessionLang(storeLang);
      renderShell(false);
      currentView?.rerender?.();
    }
  } catch {
    // Non-fatal: keep cached settings
  }
}

function unmountCurrentView() {
  currentView?.unmount?.();
  currentView = null;
}

function createViewInstance(tabKey) {
  switch (tabKey) {
    case 'network':
      return createNetworkView({
        toast,
        onOverviewLoaded: (overview) => {
          const netLang = normalizeLang(
            overview?.idioma || (overview?.pais === 'UK' ? 'en-GB' : 'pt-BR')
          );
          if (getLang() !== netLang) {
            setSessionLang(netLang);
            updateOfflineBanner();
            renderIosInstallBanner();
            renderShell(false);
          } else {
            setSessionLang(netLang);
          }
        },
        onBranchSelected: async (res) => {
          state.session = loadSession();
          state.settings = null;
          try {
            const cfg = await getSettings();
            state.settings = cfg;
            if (cfg) {
              setSessionLang(normalizeLang(cfg.idioma || (cfg.pais === 'UK' ? 'en-GB' : 'pt-BR')));
            }
          } catch {
            // Keep going
          }
          const tabs = getAvailableTabs(state.session?.usuario);
          state.activeTab = tabs[0]?.key || 'reports';
          if (res?.message) toast(res.message, 'success');
          startRealtime();
          renderShell(true);
        },
      });
    case 'courier':
      return createCourierView({
        getUser,
        getSettings: () => state.settings,
        getCurrency,
        toast,
      });
    case 'kitchen':
      return createKitchenView({ toast });
    case 'reports':
      return createReportsView({
        getCurrency,
        toast,
      });
    case 'hospitality':
      return createHospitalityView({ toast });
    case 'stock':
      return createStockView({
        getUser,
        getSettings: () => state.settings,
        getCurrency,
        toast,
      });
    default:
      return null;
  }
}

function mountActiveTab() {
  const mountEl = appRoot?.querySelector('#view-mount');
  if (!mountEl) return;

  const user = getUser();
  const tabs = getAvailableTabs(user);
  if (!tabs.length) {
    unmountCurrentView();
    mountEl.innerHTML = `
      <div class="empty-state mt-3">
        <div class="empty-icon">📱</div>
        <h3>${escapeHtml(t('roleUnsupportedTitle'))}</h3>
        <p>${escapeHtml(t('roleUnsupportedBody', { role: user?.cargoNome || formatRoleLabel(user?.perfil) }))}</p>
        <button type="button" class="btn btn-primary mt-3" id="unsupported-logout">${escapeHtml(t('logout'))}</button>
      </div>
    `;
    mountEl.querySelector('#unsupported-logout')?.addEventListener('click', handleLogout);
    return;
  }

  if (!tabs.some((tab) => tab.key === state.activeTab)) {
    state.activeTab = tabs[0].key;
  }

  unmountCurrentView();
  currentView = createViewInstance(state.activeTab);
  currentView?.mount(mountEl);
}

function renderShell(remountView = true) {
  const user = getUser();
  if (!user) {
    renderLogin();
    return;
  }

  const tabs = getAvailableTabs(user);
  const showBottomBar = tabs.length > 1;
  const isManagingBranch = Boolean(user.isNetworkOwner) && user.perfil !== 'admin_rede';
  const showWs = user.perfil !== 'admin_rede' && user.perfil !== 'super_admin';

  const headerTitle =
    user.perfil === 'admin_rede'
      ? t('netTitle')
      : state.settings?.nomeEstabelecimento || t('appName');

  const existingMount = !remountView ? appRoot.querySelector('#view-mount') : null;

  const topbarHtml = `
    <header class="topbar">
      <div class="topbar-inner">
        ${
          isManagingBranch
            ? `<button type="button" class="back-net-btn" id="btn-back-network" ${state.returningNet ? 'disabled' : ''}>← ${escapeHtml(t('backToNetwork'))}</button>`
            : ''
        }
        <div class="topbar-title-wrap">
          <h1 class="topbar-title">${escapeHtml(headerTitle)}</h1>
          <div class="topbar-sub">
            ${
              showWs
                ? `<span id="ws-dot" class="ws-dot ${state.wsStatus}"></span><span id="ws-label">${escapeHtml(wsStatusLabel(state.wsStatus))}</span><span>•</span>`
                : ''
            }
            <span>${escapeHtml(user.nome || formatRoleLabel(user.perfil))}</span>
          </div>
        </div>
        <div class="topbar-actions">
          ${user.perfil === 'super_admin' ? langSwitchHtml() : ''}
          <button type="button" class="icon-btn" id="btn-refresh" aria-label="${escapeHtml(t('refresh'))}" title="${escapeHtml(t('refresh'))}">↻</button>
          <button type="button" class="icon-btn" id="btn-logout" aria-label="${escapeHtml(t('logout'))}" title="${escapeHtml(t('logout'))}">⎋</button>
        </div>
      </div>
    </header>
  `;

  const bottombarHtml = showBottomBar
    ? `
      <nav class="bottombar" aria-label="Main navigation">
        ${tabs
          .map(
            (tab) => `
              <button type="button" class="nav-tab ${state.activeTab === tab.key ? 'active' : ''}" data-tab="${tab.key}">
                <span class="tab-icon" aria-hidden="true">${tab.icon}</span>
                <span>${escapeHtml(t(tab.labelKey))}</span>
              </button>
            `
          )
          .join('')}
      </nav>
    `
    : '';

  if (existingMount) {
    // Preserve active view DOM node while refreshing chrome (e.g., language change)
    const shell = appRoot.querySelector('.app-shell');
    if (shell) {
      shell.classList.toggle('has-bottombar', showBottomBar);
      const oldHeader = shell.querySelector('.topbar');
      const tmp = document.createElement('div');
      tmp.innerHTML = topbarHtml;
      oldHeader?.replaceWith(tmp.firstElementChild);

      const oldBottom = shell.querySelector('.bottombar');
      if (showBottomBar) {
        const tmpB = document.createElement('div');
        tmpB.innerHTML = bottombarHtml;
        if (oldBottom) oldBottom.replaceWith(tmpB.firstElementChild);
        else shell.appendChild(tmpB.firstElementChild);
      } else {
        oldBottom?.remove();
      }
      bindShellEvents();
      return;
    }
  }

  appRoot.innerHTML = `
    <div class="app-shell ${showBottomBar ? 'has-bottombar' : ''}">
      ${topbarHtml}
      <main class="main-content" id="view-mount"></main>
      ${bottombarHtml}
    </div>
  `;

  bindShellEvents();
  mountActiveTab();
}

function bindShellEvents() {
  bindLangButtons(appRoot);

  appRoot.querySelector('#btn-refresh')?.addEventListener('click', () => {
    currentView?.refresh?.();
    if (getUser()?.perfil !== 'admin_rede' && getUser()?.perfil !== 'super_admin') {
      realtime?.reconnect();
    }
  });

  appRoot.querySelector('#btn-logout')?.addEventListener('click', handleLogout);

  appRoot.querySelector('#btn-back-network')?.addEventListener('click', handleReturnToNetwork);

  appRoot.querySelectorAll('[data-tab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const next = btn.getAttribute('data-tab');
      if (next && next !== state.activeTab) {
        state.activeTab = next;
        renderShell(true);
      }
    });
  });
}

async function handleReturnToNetwork() {
  if (state.returningNet) return;
  state.returningNet = true;
  renderShell(false);
  try {
    await returnToNetwork();
    state.session = loadSession();
    state.settings = null;
    state.activeTab = 'network';
    stopRealtime();
    renderShell(true);
  } catch (err) {
    toast(err?.message || t('networkError'), 'error');
  } finally {
    state.returningNet = false;
  }
}

async function handleLogout() {
  stopRealtime();
  unmountCurrentView();
  await logout();
  clearSessionLang();
  state.session = null;
  state.settings = null;
  state.activeTab = null;
  state.loginError = '';
  renderLogin();
}

function renderLogin() {
  unmountCurrentView();
  stopRealtime();
  const savedBase = getApiBase();

  appRoot.innerHTML = `
    <div class="login-page">
      <div class="login-card">
        <div class="login-brand">
          <img src="./icons/icon-192.png" alt="MesaDigital Pro" width="68" height="68" />
          <h1>${escapeHtml(t('appName'))}</h1>
          <p>${escapeHtml(t('loginSubtitle'))}</p>
        </div>

        ${state.loginError ? `<div class="error-box">${escapeHtml(state.loginError)}</div>` : ''}

        <form id="login-form" novalidate>
          <div class="form-field">
            <label for="login-email">${escapeHtml(t('emailLabel'))}</label>
            <input
              id="login-email"
              class="input"
              type="email"
              inputmode="email"
              autocomplete="username"
              autocapitalize="none"
              placeholder="${escapeHtml(t('emailPlaceholder'))}"
              required
            />
          </div>

          <div class="form-field">
            <label for="login-password">${escapeHtml(t('passwordLabel'))}</label>
            <div class="input-wrap">
              <input
                id="login-password"
                class="input"
                type="${state.showPassword ? 'text' : 'password'}"
                autocomplete="current-password"
                placeholder="${escapeHtml(t('passwordPlaceholder'))}"
                required
              />
              <button type="button" class="input-toggle" id="toggle-pwd">
                ${escapeHtml(state.showPassword ? t('hide') : t('show'))}
              </button>
            </div>
          </div>

          <button type="submit" class="btn btn-primary btn-block mt-2" ${state.loginBusy ? 'disabled' : ''}>
            ${state.loginBusy ? `<span class="spinner spinner-sm"></span> ${escapeHtml(t('signingIn'))}` : escapeHtml(t('signIn'))}
          </button>

          <details class="server-details" ${savedBase ? 'open' : ''}>
            <summary>${escapeHtml(t('serverSettings'))}</summary>
            <div class="server-details-body">
              <input
                id="login-server-url"
                class="input"
                type="url"
                inputmode="url"
                autocapitalize="none"
                placeholder="${escapeHtml(t('serverPlaceholder'))}"
                value="${escapeHtml(savedBase)}"
              />
              <p class="server-hint">${escapeHtml(t('serverHint'))}</p>
            </div>
          </details>
        </form>
      </div>
    </div>
  `;

  appRoot.querySelector('#toggle-pwd')?.addEventListener('click', () => {
    const pwdInput = appRoot.querySelector('#login-password');
    const toggleBtn = appRoot.querySelector('#toggle-pwd');
    state.showPassword = !state.showPassword;
    if (pwdInput) pwdInput.type = state.showPassword ? 'text' : 'password';
    if (toggleBtn) toggleBtn.textContent = state.showPassword ? t('hide') : t('show');
  });

  appRoot.querySelector('#login-form')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    const email = appRoot.querySelector('#login-email')?.value?.trim() || '';
    const senha = appRoot.querySelector('#login-password')?.value || '';
    const serverUrl = appRoot.querySelector('#login-server-url')?.value?.trim() || '';

    setApiBase(serverUrl);
    state.loginError = '';
    state.loginBusy = true;

    const btn = e.currentTarget.querySelector('button[type="submit"]');
    if (btn) {
      btn.disabled = true;
      btn.innerHTML = `<span class="spinner spinner-sm"></span> ${escapeHtml(t('signingIn'))}`;
    }

    try {
      const data = await login(email, senha);
      state.session = {
        token: data.token,
        refreshToken: data.refreshToken || null,
        usuario: data.usuario,
      };
      state.settings = null;

      // Never call /api/configuracoes for admin_rede or super_admin
      if (data.usuario.perfil !== 'admin_rede' && data.usuario.perfil !== 'super_admin') {
        try {
          const cfg = await getSettings();
          state.settings = cfg;
          if (cfg) {
            setSessionLang(normalizeLang(cfg.idioma || (cfg.pais === 'UK' ? 'en-GB' : 'pt-BR')));
          }
        } catch {
          // Proceed with defaults
        }
      }

      const tabs = getAvailableTabs(data.usuario);
      state.activeTab = tabs[0]?.key || null;
      state.loginBusy = false;
      startRealtime();
      renderShell(true);
    } catch (err) {
      state.loginBusy = false;
      state.loginError =
        err?.status === 401 ? t('invalidCredentials') : err?.message || t('networkError');
      renderLogin();
      const emailEl = appRoot.querySelector('#login-email');
      if (emailEl) emailEl.value = email;
    }
  });
}

async function boot() {
  clearSessionLang();
  updateOfflineBanner();
  renderIosInstallBanner();

  window.addEventListener('online', () => {
    updateOfflineBanner();
    if (state.session) {
      realtime?.reconnect();
      if (currentView?.syncOffline) {
        currentView.syncOffline();
      } else {
        currentView?.refresh?.();
      }
    }
  });
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && navigator.onLine && state.session) {
      currentView?.syncOffline?.();
    }
  });
  window.addEventListener('offline', () => {
    updateOfflineBanner();
    state.wsStatus = 'offline';
    updateWsIndicator();
  });

  setAuthExpiredHandler(() => {
    stopRealtime();
    unmountCurrentView();
    clearSessionLang();
    state.session = null;
    state.settings = null;
    state.activeTab = null;
    clearSession();
    renderLogin();
  });

  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('./sw.js', { scope: './' }).catch(() => {
      // Non-fatal in non-HTTPS dev origins other than localhost
    });
  }

  if (state.session?.usuario) {
    const u = state.session.usuario;
    if (u.perfil !== 'admin_rede' && u.perfil !== 'super_admin') {
      await syncSettingsAndRefresh();
    }
    const tabs = getAvailableTabs(u);
    const requestedTab = new URLSearchParams(window.location.search).get('tab');
    state.activeTab = tabs.some((tb) => tb.key === requestedTab)
      ? requestedTab
      : tabs[0]?.key || null;
    startRealtime();
    renderShell(true);
  } else {
    renderLogin();
  }
}

boot();


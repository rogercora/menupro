const SESSION_KEY = 'md_session';
const SETTINGS_KEY = 'md_settings';
const API_BASE_KEY = 'md_api_base';

let inFlightRefresh = null;
let onAuthExpired = null;

export function setAuthExpiredHandler(fn) {
  onAuthExpired = fn;
}

export function getApiBase() {
  if (typeof window !== 'undefined' && window.MESADIGITAL_API_BASE) {
    return String(window.MESADIGITAL_API_BASE).replace(/\/+$/, '');
  }
  try {
    const stored = localStorage.getItem(API_BASE_KEY) || '';
    return stored.trim().replace(/\/+$/, '');
  } catch {
    return '';
  }
}

export function setApiBase(url) {
  const clean = String(url || '').trim().replace(/\/+$/, '');
  try {
    if (clean) localStorage.setItem(API_BASE_KEY, clean);
    else localStorage.removeItem(API_BASE_KEY);
  } catch {
    // Ignore storage errors
  }
  return clean;
}

export function loadSession() {
  try {
    const raw = localStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed?.token || !parsed?.usuario) return null;
    return parsed;
  } catch {
    return null;
  }
}

export function saveSession(session) {
  try {
    if (session) localStorage.setItem(SESSION_KEY, JSON.stringify(session));
    else localStorage.removeItem(SESSION_KEY);
  } catch {
    // Ignore storage errors
  }
}

export function loadSettings() {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

export function saveSettings(settings) {
  try {
    if (settings) localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
    else localStorage.removeItem(SETTINGS_KEY);
  } catch {
    // Ignore storage errors
  }
}

export function clearSession() {
  saveSession(null);
  saveSettings(null);
}

function buildUrl(path) {
  return `${getApiBase()}${path}`;
}

async function parseJsonSafe(res) {
  const text = await res.text();
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch {
    return { success: false, error: text.slice(0, 180) };
  }
}

export class ApiError extends Error {
  constructor(message, status = 0, payload = null) {
    super(message);
    this.status = status;
    this.payload = payload;
  }
}

/**
 * Single-flight refresh token rotation so concurrent 401 responses never race
 * against single-use refresh tokens on the server.
 */
async function refreshSession() {
  if (inFlightRefresh) return inFlightRefresh;

  const session = loadSession();
  if (!session?.refreshToken) return false;

  inFlightRefresh = (async () => {
    try {
      const res = await fetch(buildUrl('/api/auth/refresh'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken: session.refreshToken }),
      });
      const data = await parseJsonSafe(res);
      if (res.ok && data?.success && data.token && data.usuario) {
        saveSession({
          token: data.token,
          refreshToken: data.refreshToken || session.refreshToken,
          usuario: data.usuario,
        });
        return true;
      }
      return false;
    } catch {
      return false;
    } finally {
      inFlightRefresh = null;
    }
  })();

  return inFlightRefresh;
}

export async function apiRequest(path, options = {}, retried = false) {
  const session = loadSession();
  const headers = {
    Accept: 'application/json',
    ...(options.headers || {}),
  };

  if (options.body !== undefined && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json';
  }
  if (session?.token && options.auth !== false) {
    headers.Authorization = `Bearer ${session.token}`;
  }

  let res;
  try {
    res = await fetch(buildUrl(path), {
      method: options.method || 'GET',
      headers,
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
    });
  } catch (err) {
    throw new ApiError(err?.message || 'Network error', 0);
  }

  if (res.status === 401 && options.auth !== false && !retried && session?.refreshToken) {
    const refreshed = await refreshSession();
    if (refreshed) {
      return apiRequest(path, options, true);
    }
    clearSession();
    if (onAuthExpired) onAuthExpired();
    throw new ApiError('Session expired', 401);
  }

  const payload = await parseJsonSafe(res);
  if (!res.ok) {
    const msg = payload?.error || payload?.message || `HTTP ${res.status}`;
    throw new ApiError(msg, res.status, payload);
  }
  return payload;
}

// Auth
export async function login(email, senha) {
  const data = await apiRequest('/api/auth/login', {
    method: 'POST',
    auth: false,
    body: { email, senha },
  });
  if (!data?.success || !data.token || !data.usuario) {
    throw new ApiError(data?.message || 'Invalid credentials', 401, data);
  }
  saveSession({
    token: data.token,
    refreshToken: data.refreshToken || null,
    usuario: data.usuario,
  });
  return data;
}

export async function logout() {
  const session = loadSession();
  try {
    if (session?.token) {
      await fetch(buildUrl('/api/auth/logout'), {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${session.token}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({ refreshToken: session.refreshToken || null }),
      });
    }
  } catch {
    // Best effort logout
  } finally {
    clearSession();
  }
}

export async function getMe() {
  const res = await apiRequest('/api/auth/me');
  return res?.data || null;
}

export async function getSettings() {
  const res = await apiRequest('/api/configuracoes');
  if (res?.data) saveSettings(res.data);
  return res?.data || null;
}

// Courier
function courierQuery(entregadorId) {
  return entregadorId ? `?entregadorId=${encodeURIComponent(entregadorId)}` : '';
}

export async function getCourierDashboard(entregadorId) {
  const res = await apiRequest(`/api/delivery/entregador/painel${courierQuery(entregadorId)}`);
  return res?.data || null;
}

export async function toggleCourierAvailability(disponivel, entregadorId) {
  return apiRequest(`/api/delivery/entregador/disponibilidade${courierQuery(entregadorId)}`, {
    method: 'PATCH',
    body: { disponivel: Boolean(disponivel) },
  });
}

export async function courierPickup(rotaId, entregadorId) {
  return apiRequest(
    `/api/delivery/entregador/rotas/${encodeURIComponent(rotaId)}/retirar${courierQuery(entregadorId)}`,
    { method: 'POST' }
  );
}

export function isTransientNetworkError(err) {
  if (typeof navigator !== 'undefined' && !navigator.onLine) return true;
  if (!err) return true;
  const status = Number(err.status ?? 0);
  return status === 0 || status >= 502;
}

export async function courierArrived(rotaId, entregadorId, opts = {}) {
  const headers = {};
  if (opts.idempotencyKey) {
    headers['X-Idempotency-Key'] = opts.idempotencyKey;
  }
  const hasBody = Boolean(opts.idempotencyKey || opts.occurredAt);
  return apiRequest(
    `/api/delivery/entregador/rotas/${encodeURIComponent(rotaId)}/cheguei${courierQuery(entregadorId)}`,
    {
      method: 'POST',
      headers,
      ...(hasBody
        ? {
            body: {
              idempotencyKey: opts.idempotencyKey || null,
              occurredAt: opts.occurredAt || null,
            },
          }
        : {}),
    }
  );
}

export async function courierDeliver(rotaId, entregadorId, opts = {}) {
  const headers = {};
  if (opts.idempotencyKey) {
    headers['X-Idempotency-Key'] = opts.idempotencyKey;
  }
  const hasBody = Boolean(opts.idempotencyKey || opts.occurredAt);
  return apiRequest(
    `/api/delivery/entregador/rotas/${encodeURIComponent(rotaId)}/entregar${courierQuery(entregadorId)}`,
    {
      method: 'POST',
      headers,
      ...(hasBody
        ? {
            body: {
              idempotencyKey: opts.idempotencyKey || null,
              occurredAt: opts.occurredAt || null,
            },
          }
        : {}),
    }
  );
}

// Kitchen KDS
export async function getKitchenQueue() {
  const res = await apiRequest('/api/cozinha/fila');
  return Array.isArray(res?.data) ? res.data : [];
}

export async function updateKitchenStatus(orderId, status) {
  return apiRequest(`/api/cozinha/${encodeURIComponent(orderId)}/status`, {
    method: 'PATCH',
    body: { status },
  });
}

// Network Owner
export async function getNetworkOverview(periodo = 'hoje') {
  const res = await apiRequest(`/api/rede/overview?periodo=${encodeURIComponent(periodo)}`);
  return res?.data || null;
}

export async function selectNetworkBranch(lojaId) {
  const data = await apiRequest(`/api/rede/selecionar-loja/${encodeURIComponent(lojaId)}`, {
    method: 'POST',
  });
  if (!data?.success || !data.token || !data.usuario) {
    throw new ApiError(data?.message || 'Unable to switch branch', 400, data);
  }
  saveSession({
    token: data.token,
    refreshToken: data.refreshToken || null,
    usuario: data.usuario,
  });
  return data;
}

export async function returnToNetwork() {
  const data = await apiRequest('/api/rede/voltar-rede', {
    method: 'POST',
  });
  if (!data?.success || !data.token || !data.usuario) {
    throw new ApiError(data?.message || 'Unable to return to network', 400, data);
  }
  saveSession({
    token: data.token,
    refreshToken: data.refreshToken || null,
    usuario: data.usuario,
  });
  saveSettings(null);
  return data;
}

// Store Reports
export async function getFullReport(periodo = 'hoje') {
  const res = await apiRequest(`/api/relatorios/completo?periodo=${encodeURIComponent(periodo)}`);
  return res?.data || null;
}

// Realtime WebSocket Client (ticket-based, never puts JWT in URL)
export class RealtimeClient {
  constructor({ onEvent, onStatus } = {}) {
    this.onEvent = onEvent || (() => {});
    this.onStatus = onStatus || (() => {});
    this.ws = null;
    this.stopped = true;
    this.retryMs = 2000;
    this.reconnectTimer = null;
    this.pingTimer = null;
  }

  start() {
    this.stopped = false;
    this.retryMs = 2000;
    this._connect();
  }

  stop() {
    this.stopped = true;
    clearTimeout(this.reconnectTimer);
    clearInterval(this.pingTimer);
    this.reconnectTimer = null;
    this.pingTimer = null;
    if (this.ws) {
      try {
        this.ws.onclose = null;
        this.ws.close();
      } catch {
        // Ignore close errors
      }
      this.ws = null;
    }
    this.onStatus('offline');
  }

  reconnect() {
    if (this.stopped) {
      this.start();
      return;
    }
    clearTimeout(this.reconnectTimer);
    clearInterval(this.pingTimer);
    if (this.ws) {
      try {
        this.ws.onclose = null;
        this.ws.close();
      } catch {
        // Ignore
      }
      this.ws = null;
    }
    this.retryMs = 2000;
    this._connect();
  }

  _buildWsUrl(ticket) {
    const base = getApiBase();
    const httpOrigin = base || window.location.origin;
    const wsOrigin = httpOrigin.replace(/^http/i, 'ws').replace(/\/+$/, '');
    return `${wsOrigin}/ws?ticket=${encodeURIComponent(ticket)}`;
  }

  async _connect() {
    if (this.stopped || !loadSession()) return;
    this.onStatus('reconnecting');

    let ticket;
    try {
      const res = await apiRequest('/api/auth/ws-ticket', { method: 'POST' });
      ticket = res?.data?.ticket;
    } catch {
      this._scheduleReconnect();
      return;
    }

    if (!ticket || this.stopped) {
      this._scheduleReconnect();
      return;
    }

    try {
      const ws = new WebSocket(this._buildWsUrl(ticket));
      this.ws = ws;

      ws.onopen = () => {
        if (this.stopped) {
          ws.close();
          return;
        }
        this.retryMs = 2000;
        this.onStatus('connected');
        clearInterval(this.pingTimer);
        this.pingTimer = setInterval(() => {
          if (ws.readyState === WebSocket.OPEN) {
            ws.send('ping');
          }
        }, 25000);
      };

      ws.onmessage = (evt) => {
        try {
          const msg = JSON.parse(evt.data);
          if (msg?.type && msg.type !== 'pong') {
            this.onEvent(msg);
          }
        } catch {
          // Ignore malformed frame
        }
      };

      ws.onerror = () => {
        // onclose handles reconnect
      };

      ws.onclose = () => {
        clearInterval(this.pingTimer);
        this.pingTimer = null;
        this.ws = null;
        if (!this.stopped) {
          this.onStatus('reconnecting');
          this._scheduleReconnect();
        }
      };
    } catch {
      this._scheduleReconnect();
    }
  }

  _scheduleReconnect() {
    if (this.stopped) return;
    clearTimeout(this.reconnectTimer);
    const delay = this.retryMs;
    this.retryMs = Math.min(this.retryMs * 1.6, 15000);
    this.reconnectTimer = setTimeout(() => this._connect(), delay);
  }
}


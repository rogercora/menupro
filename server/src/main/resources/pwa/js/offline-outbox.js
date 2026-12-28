const CACHE_PREFIX = 'md_courier_cache_';
const OUTBOX_PREFIX = 'md_courier_outbox_';
const inFlightFlush = new Map();

function generateIdempotencyKey() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `off-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

function readJson(key, fallback) {
  try {
    const raw = localStorage.getItem(key);
    return raw ? JSON.parse(raw) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(key, value) {
  try {
    if (value == null) localStorage.removeItem(key);
    else localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Ignore storage quota errors
  }
}

export function makeCourierScopeKey(userId, courierId) {
  return `${userId || 'anon'}:${courierId || 'self'}`;
}

export function saveCourierCache(scopeKey, dashboard) {
  if (!dashboard) return;
  writeJson(`${CACHE_PREFIX}${scopeKey}`, {
    data: dashboard,
    savedAt: new Date().toISOString(),
  });
}

export function loadCourierCache(scopeKey) {
  const entry = readJson(`${CACHE_PREFIX}${scopeKey}`, null);
  if (!entry || !entry.data) return null;
  return entry;
}

export function listOutbox(scopeKey) {
  const items = readJson(`${OUTBOX_PREFIX}${scopeKey}`, []);
  return Array.isArray(items) ? items : [];
}

function saveOutbox(scopeKey, items) {
  writeJson(`${OUTBOX_PREFIX}${scopeKey}`, items);
}

export function enqueueCourierAction(scopeKey, {
  rotaId,
  action,
  entregadorId = '',
  numeroPedido = '',
  idempotencyKey = null,
  occurredAt = null,
}) {
  const items = listOutbox(scopeKey);
  const existing = items.find((i) => i.rotaId === rotaId && i.action === action);
  if (existing) {
    return { item: existing, deduplicated: true };
  }

  const nowIso = occurredAt || new Date().toISOString();
  const item = {
    id: idempotencyKey || generateIdempotencyKey(),
    rotaId,
    action,
    entregadorId: entregadorId || '',
    numeroPedido,
    occurredAt: nowIso,
    createdAt: Date.now(),
    attempts: 0,
    lastError: null,
  };
  items.push(item);
  saveOutbox(scopeKey, items);
  return { item, deduplicated: false };
}

export function removeOutboxItem(scopeKey, id) {
  const next = listOutbox(scopeKey).filter((i) => i.id !== id);
  saveOutbox(scopeKey, next);
  return next;
}

export function updateOutboxItemError(scopeKey, id, message) {
  const next = listOutbox(scopeKey).map((i) =>
    i.id === id
      ? { ...i, attempts: (i.attempts || 0) + 1, lastError: String(message || '') }
      : i
  );
  saveOutbox(scopeKey, next);
  return next;
}

function sortQueue(items) {
  const actionRank = (a) => (a === 'cheguei' ? 0 : 1);
  return [...items].sort((a, b) => {
    if (a.rotaId === b.rotaId) {
      const diff = actionRank(a.action) - actionRank(b.action);
      if (diff !== 0) return diff;
    }
    return (a.createdAt || 0) - (b.createdAt || 0);
  });
}

export async function flushCourierOutbox(scopeKey, executor) {
  if (inFlightFlush.has(scopeKey)) {
    return inFlightFlush.get(scopeKey);
  }

  const task = (async () => {
    const queue = sortQueue(listOutbox(scopeKey));
    let syncedCount = 0;
    let droppedConflicts = 0;

    for (const item of queue) {
      try {
        await executor(item);
        removeOutboxItem(scopeKey, item.id);
        syncedCount += 1;
      } catch (err) {
        const status = Number(err?.status ?? 0);
        const permanentConflict =
          status === 400 || status === 403 || status === 404 || status === 409;
        if (permanentConflict) {
          removeOutboxItem(scopeKey, item.id);
          droppedConflicts += 1;
          continue;
        }
        updateOutboxItemError(scopeKey, item.id, err?.message || 'Network error');
        break;
      }
    }

    return {
      syncedCount,
      droppedConflicts,
      remainingCount: listOutbox(scopeKey).length,
    };
  })().finally(() => {
    inFlightFlush.delete(scopeKey);
  });

  inFlightFlush.set(scopeKey, task);
  return task;
}

export function applyOptimisticOutbox(dashboard, queue) {
  if (!dashboard || !Array.isArray(queue) || queue.length === 0) return dashboard;

  let minhasEntregas = Array.isArray(dashboard.minhasEntregas)
    ? dashboard.minhasEntregas.map((r) => ({ ...r }))
    : [];
  let aguardandoAcerto = Array.isArray(dashboard.aguardandoAcerto)
    ? dashboard.aguardandoAcerto.map((r) => ({ ...r }))
    : [];
  let concluidasHoje = Number(dashboard.concluidasHoje || 0);

  for (const item of sortQueue(queue)) {
    const idx = minhasEntregas.findIndex((r) => r.id === item.rotaId);
    if (idx === -1) continue;

    const route = minhasEntregas[idx];
    if (item.action === 'cheguei') {
      minhasEntregas[idx] = {
        ...route,
        statusRota: 'chegou_no_destino',
        _pendingSync: true,
      };
    } else if (item.action === 'entregar') {
      minhasEntregas.splice(idx, 1);
      const needsSettlement =
        route.pagamentoNaEntrega && route.statusPagamento !== 'pago';
      if (needsSettlement) {
        if (!aguardandoAcerto.some((a) => a.id === route.id)) {
          aguardandoAcerto = [
            { ...route, statusRota: 'retornando', _pendingSync: true },
            ...aguardandoAcerto,
          ];
        }
      } else {
        concluidasHoje += 1;
      }
    }
  }

  return {
    ...dashboard,
    minhasEntregas,
    aguardandoAcerto,
    concluidasHoje,
  };
}


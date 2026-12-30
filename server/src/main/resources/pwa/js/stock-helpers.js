const DB_NAME = 'md_stock_offline_photos';
const STORE_NAME = 'photo_batches';

function openDb() {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('IndexedDB unavailable'));
      return;
    }
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'id' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error('Failed to open IndexedDB'));
  });
}

export async function compressShelfPhoto(fileOrBlob, maxDim = 1280, quality = 0.8) {
  const objectUrl = URL.createObjectURL(fileOrBlob);
  try {
    const img = await new Promise((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('Could not decode image'));
      el.src = objectUrl;
    });

    const w = img.naturalWidth || img.width || 1;
    const h = img.naturalHeight || img.height || 1;
    const scale = Math.min(1, maxDim / Math.max(w, h));
    const targetW = Math.max(1, Math.round(w * scale));
    const targetH = Math.max(1, Math.round(h * scale));

    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Canvas unavailable');
    ctx.drawImage(img, 0, 0, targetW, targetH);

    const dataUrl = canvas.toDataURL('image/jpeg', quality);
    const base64 = dataUrl.split(',')[1] || '';
    return {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      mimeType: 'image/jpeg',
      base64,
      previewUrl: dataUrl,
    };
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

export async function queueStockPhotos(zoneId, sessionId, photos) {
  const db = await openDb();
  const record = {
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
    zoneId,
    sessionId: sessionId || null,
    createdAt: Date.now(),
    photos: photos.map((p) => ({ mimeType: p.mimeType, base64: p.base64 })),
  };
  await new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    tx.objectStore(STORE_NAME).put(record);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
  return record;
}

export async function getQueuedStockBatches(zoneId) {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readonly');
    const req = tx.objectStore(STORE_NAME).getAll();
    req.onsuccess = () => {
      const all = Array.isArray(req.result) ? req.result : [];
      const filtered = zoneId ? all.filter((b) => b.zoneId === zoneId) : all;
      filtered.sort((a, b) => a.createdAt - b.createdAt);
      resolve(filtered);
    };
    req.onerror = () => reject(req.error);
  });
}

export async function removeQueuedStockBatch(id) {
  const db = await openDb();
  await new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    tx.objectStore(STORE_NAME).delete(id);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export function previewRestockCalc(item, totalCounted) {
  const factor = Number(item.fatorConversao) > 0 ? Number(item.fatorConversao) : 1;
  const counted = Math.max(0, Number(totalCounted) || 0);
  const target = Number(item.estoqueAlvo) || 0;
  const safety = Number(item.margemSeguranca) || 0;
  const needed = Math.max(0, Math.round((target + safety - counted) * 10000) / 10000);
  let orderQty = 0;
  if (needed > 0) {
    const raw = needed / factor;
    if (item.arredondarPedido !== false) {
      orderQty = Math.ceil(Math.round(raw * 1e6) / 1e6);
    } else {
      orderQty = Math.ceil(Math.round(raw * 100 * 1e6) / 1e6) / 100;
    }
  }
  const unitCost = Math.max(0, Number(item.custoUnitario) || 0);
  return {
    needed,
    orderQty,
    estimatedCost: Math.round(orderQty * unitCost * 100) / 100,
    belowMin: counted < (Number(item.estoqueMinimo) || 0),
  };
}

export function formatQty(n) {
  const num = Number(n);
  if (!Number.isFinite(num)) return '0';
  return Number.isInteger(num) ? String(num) : String(Math.round(num * 1000) / 1000);
}

export function formatShortDateTime(iso) {
  if (!iso) return '';
  try {
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return String(iso).slice(0, 16);
    return d.toLocaleString(undefined, {
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return String(iso).slice(0, 16);
  }
}

export function formatShortDate(dateStr) {
  if (!dateStr) return '';
  try {
    const parts = String(dateStr).slice(0, 10).split('-');
    if (parts.length === 3) {
      return `${parts[2]}/${parts[1]}/${parts[0]}`;
    }
    return String(dateStr);
  } catch {
    return String(dateStr);
  }
}

export function downloadBlob(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}


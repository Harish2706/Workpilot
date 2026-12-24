/**
 * Privacy-first on-device run history backed by IndexedDB.
 * Stores BEFORE (original) and AFTER (processed) files directly inside the user's
 * browser — ZERO file bytes stored on the server or in PostgreSQL.
 */

export interface StoredFileBlob {
  name: string;
  mimeType: string;
  blob: Blob;
}

export interface LocalHistoryEntry {
  id: string;
  title: string;
  toolLabel: string;
  createdAt: string;
  timeSavedMin: number;
  summary?: string;
  beforeFile?: StoredFileBlob;
  afterFile?: StoredFileBlob;
}

const DB_NAME = 'workpilot-local-history';
const STORE_NAME = 'runs';
const DB_VERSION = 1;
const MAX_ENTRIES = 10;
const MAX_BLOB_BYTES = 10 * 1024 * 1024; // 10 MB per file guard for mobile browsers

function openDb(): Promise<IDBDatabase | null> {
  return new Promise((resolve) => {
    if (typeof indexedDB === 'undefined') {
      resolve(null);
      return;
    }
    try {
      const req = indexedDB.open(DB_NAME, DB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(STORE_NAME)) {
          db.createObjectStore(STORE_NAME, { keyPath: 'id' });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

function sanitizeBlob(file?: StoredFileBlob): StoredFileBlob | undefined {
  if (!file || !file.blob || file.blob.size === 0 || file.blob.size > MAX_BLOB_BYTES) {
    return undefined;
  }
  return file;
}

export async function saveLocalHistoryEntry(
  entry: Omit<LocalHistoryEntry, 'id' | 'createdAt'> & { id?: string; createdAt?: string },
): Promise<void> {
  const db = await openDb();
  if (!db) return;

  const record: LocalHistoryEntry = {
    id: entry.id ?? `run-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    title: entry.title,
    toolLabel: entry.toolLabel,
    createdAt: entry.createdAt ?? new Date().toISOString(),
    timeSavedMin: Math.max(1, Math.round(entry.timeSavedMin)),
    summary: entry.summary,
    beforeFile: sanitizeBlob(entry.beforeFile),
    afterFile: sanitizeBlob(entry.afterFile),
  };

  await new Promise<void>((resolve) => {
    try {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      const store = tx.objectStore(STORE_NAME);
      store.put(record);
      const getAll = store.getAll();
      getAll.onsuccess = () => {
        const all = (getAll.result as LocalHistoryEntry[]).sort((a, b) =>
          b.createdAt.localeCompare(a.createdAt),
        );
        for (const extra of all.slice(MAX_ENTRIES)) {
          store.delete(extra.id);
        }
      };
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
  db.close();
}

export async function listLocalHistoryEntries(): Promise<LocalHistoryEntry[]> {
  const db = await openDb();
  if (!db) return [];
  const rows = await new Promise<LocalHistoryEntry[]>((resolve) => {
    try {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const req = tx.objectStore(STORE_NAME).getAll();
      req.onsuccess = () => {
        const list = (req.result as LocalHistoryEntry[]) ?? [];
        list.sort((a, b) => b.createdAt.localeCompare(a.createdAt));
        resolve(list);
      };
      req.onerror = () => resolve([]);
    } catch {
      resolve([]);
    }
  });
  db.close();
  return rows;
}

export async function deleteLocalHistoryEntry(id: string): Promise<void> {
  const db = await openDb();
  if (!db) return;
  await new Promise<void>((resolve) => {
    try {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).delete(id);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
  db.close();
}

export async function clearAllLocalHistory(): Promise<void> {
  const db = await openDb();
  if (!db) return;
  await new Promise<void>((resolve) => {
    try {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
  db.close();
}

export function downloadStoredBlob(file: StoredFileBlob): void {
  const url = URL.createObjectURL(file.blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = file.name;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

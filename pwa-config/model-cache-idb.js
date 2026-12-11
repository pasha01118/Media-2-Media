/**
 * IndexedDB Model & Generation Queue Storage Manager (up to 2 GB model cache budget).
 * Works across Chrome, Firefox, Termux browsers, Android WebView, and Service Workers.
 * Never stores API keys or credentials — only model blobs, metadata, and generation jobs.
 */
(function (root) {
  'use strict';

  const DB_NAME = 'termuxdock_pwa_storage_v1';
  const DB_VERSION = 1;
  const STORE_MODELS = 'models';
  const STORE_QUEUE = 'generation_queue';
  const STORE_GALLERY = 'gallery';
  const MAX_MODEL_CACHE_BYTES = 2 * 1024 * 1024 * 1024; // 2 GB strict LRU cap

  function openDb() {
    return new Promise((resolve, reject) => {
      if (typeof indexedDB === 'undefined') {
        reject(new Error('IndexedDB is unavailable in this browser context.'));
        return;
      }
      const req = indexedDB.open(DB_NAME, DB_VERSION);
      req.onupgradeneeded = function (event) {
        const db = event.target.result;
        if (!db.objectStoreNames.contains(STORE_MODELS)) {
          const modelStore = db.createObjectStore(STORE_MODELS, { keyPath: 'id' });
          modelStore.createIndex('lastAccessedAt', 'lastAccessedAt', { unique: false });
        }
        if (!db.objectStoreNames.contains(STORE_QUEUE)) {
          db.createObjectStore(STORE_QUEUE, { keyPath: 'id' });
        }
        if (!db.objectStoreNames.contains(STORE_GALLERY)) {
          const galStore = db.createObjectStore(STORE_GALLERY, { keyPath: 'id' });
          galStore.createIndex('createdAt', 'createdAt', { unique: false });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error || new Error('Failed to open IndexedDB.'));
    });
  }

  function txDone(tx) {
    return new Promise((resolve, reject) => {
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error || new Error('IndexedDB transaction failed.'));
      tx.onabort = () => reject(tx.error || new Error('IndexedDB transaction aborted.'));
    });
  }

  function reqPromise(req) {
    return new Promise((resolve, reject) => {
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
    });
  }

  /**
   * Requests persistent storage where supported (Chrome, Firefox, Termux browsers)
   * so cached models up to 2 GB are not evicted under mild storage pressure.
   */
  async function requestPersistentStorage() {
    try {
      if (typeof navigator !== 'undefined' && navigator.storage && navigator.storage.persist) {
        return await navigator.storage.persist();
      }
    } catch {}
    return false;
  }

  /**
   * Returns current IndexedDB model cache usage vs the 2 GB limit plus browser storage estimate.
   */
  async function getModelCacheStats() {
    const db = await openDb();
    const tx = db.transaction(STORE_MODELS, 'readonly');
    const items = await reqPromise(tx.objectStore(STORE_MODELS).getAll());
    const usedBytes = items.reduce((sum, item) => sum + (Number(item.sizeBytes) || 0), 0);

    let browserQuotaBytes = null;
    let browserUsageBytes = null;
    try {
      if (typeof navigator !== 'undefined' && navigator.storage && navigator.storage.estimate) {
        const est = await navigator.storage.estimate();
        browserQuotaBytes = typeof est.quota === 'number' ? est.quota : null;
        browserUsageBytes = typeof est.usage === 'number' ? est.usage : null;
      }
    } catch {}

    return {
      modelCount: items.length,
      usedBytes,
      maxBytes: MAX_MODEL_CACHE_BYTES,
      percentUsed: Math.min(100, Number(((usedBytes / MAX_MODEL_CACHE_BYTES) * 100).toFixed(2))),
      browserQuotaBytes,
      browserUsageBytes,
      models: items.map((m) => ({
        id: m.id,
        name: m.name,
        mimeType: m.mimeType,
        sizeBytes: m.sizeBytes,
        cachedAt: m.cachedAt,
        lastAccessedAt: m.lastAccessedAt,
      })),
    };
  }

  /**
   * Stores a model Blob/ArrayBuffer in IndexedDB, performing LRU eviction automatically
   * if adding the model would exceed the 2 GB cap.
   */
  async function cacheModel(id, name, blobOrBuffer, mimeType = 'application/octet-stream') {
    const blob = blobOrBuffer instanceof Blob ? blobOrBuffer : new Blob([blobOrBuffer], { type: mimeType });
    const sizeBytes = blob.size;
    if (sizeBytes > MAX_MODEL_CACHE_BYTES) {
      throw new Error('Model exceeds the 2 GB IndexedDB cache limit.');
    }

    await requestPersistentStorage();
    const db = await openDb();

    // Evict least-recently-used models if needed to fit within 2 GB budget
    const existingStats = await getModelCacheStats();
    let projected = existingStats.usedBytes + sizeBytes;
    if (projected > MAX_MODEL_CACHE_BYTES) {
      const sortedLru = [...existingStats.models]
        .filter((m) => m.id !== id)
        .sort((a, b) => (a.lastAccessedAt || 0) - (b.lastAccessedAt || 0));
      const evictTx = db.transaction(STORE_MODELS, 'readwrite');
      const store = evictTx.objectStore(STORE_MODELS);
      for (const candidate of sortedLru) {
        if (projected <= MAX_MODEL_CACHE_BYTES) break;
        store.delete(candidate.id);
        projected -= candidate.sizeBytes || 0;
      }
      await txDone(evictTx);
    }

    const now = Date.now();
    const putTx = db.transaction(STORE_MODELS, 'readwrite');
    putTx.objectStore(STORE_MODELS).put({
      id: String(id),
      name: String(name || id).slice(0, 140),
      mimeType,
      sizeBytes,
      blob,
      cachedAt: now,
      lastAccessedAt: now,
    });
    await txDone(putTx);
    return await getModelCacheStats();
  }

  /** Retrieves a cached model blob by ID and updates its LRU timestamp. */
  async function getCachedModel(id) {
    const db = await openDb();
    const tx = db.transaction(STORE_MODELS, 'readwrite');
    const store = tx.objectStore(STORE_MODELS);
    const entry = await reqPromise(store.get(id));
    if (!entry) return null;
    entry.lastAccessedAt = Date.now();
    store.put(entry);
    await txDone(tx);
    return entry;
  }

  async function deleteCachedModel(id) {
    const db = await openDb();
    const tx = db.transaction(STORE_MODELS, 'readwrite');
    tx.objectStore(STORE_MODELS).delete(id);
    await txDone(tx);
    return await getModelCacheStats();
  }

  async function clearModelCache() {
    const db = await openDb();
    const tx = db.transaction(STORE_MODELS, 'readwrite');
    tx.objectStore(STORE_MODELS).clear();
    await txDone(tx);
    return await getModelCacheStats();
  }

  /** Enqueues an offline AI generation request for Background Sync / online replay. */
  async function enqueueGenerationJob(job) {
    const db = await openDb();
    const record = {
      id: job.id || 'job_' + Date.now() + '_' + Math.floor(Math.random() * 10000),
      endpoint: String(job.endpoint || '/api/generate'),
      task: String(job.task || 'textToImage'),
      prompt: String(job.prompt || '').slice(0, 1000),
      preference: String(job.preference || 'balanced'),
      status: 'queued',
      createdAt: Date.now(),
    };
    const tx = db.transaction(STORE_QUEUE, 'readwrite');
    tx.objectStore(STORE_QUEUE).put(record);
    await txDone(tx);
    return record;
  }

  async function listQueuedJobs() {
    const db = await openDb();
    const tx = db.transaction(STORE_QUEUE, 'readonly');
    const jobs = await reqPromise(tx.objectStore(STORE_QUEUE).getAll());
    return jobs.sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0));
  }

  async function removeQueuedJob(id) {
    const db = await openDb();
    const tx = db.transaction(STORE_QUEUE, 'readwrite');
    tx.objectStore(STORE_QUEUE).delete(id);
    await txDone(tx);
  }

  /** Saves generated artwork to the offline IndexedDB Gallery (max 30 recent items). */
  async function saveGalleryItem(item) {
    const db = await openDb();
    const record = {
      id: item.id || 'art_' + Date.now(),
      prompt: String(item.prompt || '').slice(0, 300),
      providerId: String(item.providerId || 'local'),
      imageUrl: String(item.imageUrl || ''),
      createdAt: Date.now(),
    };
    const tx = db.transaction(STORE_GALLERY, 'readwrite');
    const store = tx.objectStore(STORE_GALLERY);
    store.put(record);
    await txDone(tx);

    const all = await listGalleryItems();
    if (all.length > 30) {
      const trimTx = db.transaction(STORE_GALLERY, 'readwrite');
      const trimStore = trimTx.objectStore(STORE_GALLERY);
      for (const stale of all.slice(30)) trimStore.delete(stale.id);
      await txDone(trimTx);
    }
    return record;
  }

  async function listGalleryItems() {
    const db = await openDb();
    const tx = db.transaction(STORE_GALLERY, 'readonly');
    const items = await reqPromise(tx.objectStore(STORE_GALLERY).getAll());
    return items.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
  }

  async function clearGallery() {
    const db = await openDb();
    const tx = db.transaction(STORE_GALLERY, 'readwrite');
    tx.objectStore(STORE_GALLERY).clear();
    await txDone(tx);
  }

  root.TermuxDockModelCache = {
    MAX_MODEL_CACHE_BYTES,
    requestPersistentStorage,
    getModelCacheStats,
    cacheModel,
    getCachedModel,
    deleteCachedModel,
    clearModelCache,
    enqueueGenerationJob,
    listQueuedJobs,
    removeQueuedJob,
    saveGalleryItem,
    listGalleryItems,
    clearGallery,
  };
})(typeof self !== 'undefined' ? self : globalThis);

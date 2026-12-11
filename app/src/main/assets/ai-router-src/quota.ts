/**
 * Per-provider quota tracker with UTC daily window rollovers and `localStorage` persistence.
 * Never stores secrets or API keys — persists only numeric usage counters & timestamps.
 *
 * @module quota
 */

import type { QuotaRecord, QuotaStatus } from './types.js';

/** Default daily request quotas per provider (-1 denotes unlimited). */
export const DEFAULT_DAILY_QUOTAS: Readonly<Record<string, number>> = {
  'local-webgpu': -1,
  'local-webgl': -1,
  'local-wasm': -1,
  'local-comfyui': -1,
  'local-ollama': -1,
  'cloud-gemini': 1500,
  'cloud-groq': 1000,
  'cloud-hf': 300,
  'cloud-openrouter': 200,
  'gpu-replicate': 50,
  'gpu-runpod': 50,
  'gpu-vast': 50,
};

/** Optional storage adapter interface compatible with `window.localStorage`. */
export interface StorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

/**
 * Tracks per-provider free & paid request quotas with automatic daily UTC reset
 * and resilient `localStorage` persistence.
 */
export class QuotaTracker {
  private readonly storageKey: string;
  private readonly storage: StorageLike | null;
  private records: Map<string, QuotaRecord> = new Map();

  /**
   * @param storageKey Key used in `localStorage` (defaults to `termuxdock_ai_router_quotas_v1`).
   * @param customLimits Optional overrides for daily limits per provider ID (`-1` = unlimited).
   * @param storageOverride Optional storage backend for testing or non-browser environments.
   */
  constructor(
    storageKey = 'termuxdock_ai_router_quotas_v1',
    customLimits: Record<string, number> = {},
    storageOverride?: StorageLike | null
  ) {
    this.storageKey = storageKey;
    this.storage = storageOverride !== undefined ? storageOverride : this.resolveLocalStorage();
    this.loadFromStorage();

    // Ensure default and custom limits exist
    const mergedLimits: Record<string, number> = {
      ...DEFAULT_DAILY_QUOTAS,
      ...customLimits,
    };
    const today = this.todayUtc();
    for (const [providerId, limit] of Object.entries(mergedLimits)) {
      const existing = this.records.get(providerId);
      if (!existing) {
        this.records.set(providerId, {
          providerId,
          usedToday: 0,
          dailyLimit: limit,
          windowDateUtc: today,
          lastUpdatedAt: Date.now(),
          totalLifetimeCalls: 0,
        });
      } else if (providerId in customLimits) {
        existing.dailyLimit = limit;
      }
    }
    this.persist();
  }

  /**
   * Returns current quota status for a provider, automatically resetting if the UTC day rolled over.
   */
  public getStatus(providerId: string): QuotaStatus {
    const rec = this.ensureRecord(providerId);
    this.rolloverIfNeeded(rec);

    const unlimited = rec.dailyLimit < 0;
    const remaining = unlimited ? Number.POSITIVE_INFINITY : Math.max(0, rec.dailyLimit - rec.usedToday);
    const percentUsed = unlimited
      ? 0
      : rec.dailyLimit === 0
        ? 100
        : Math.min(100, Math.round((rec.usedToday / rec.dailyLimit) * 100));

    return {
      ...rec,
      remaining,
      percentUsed,
      exhausted: !unlimited && remaining <= 0,
      unlimited,
    };
  }

  /**
   * Returns quota status snapshots for all tracked providers.
   */
  public getAllStatuses(): Record<string, QuotaStatus> {
    const out: Record<string, QuotaStatus> = {};
    for (const providerId of this.records.keys()) {
      out[providerId] = this.getStatus(providerId);
    }
    return out;
  }

  /**
   * Returns true if the provider has at least `units` quota remaining today.
   */
  public hasRemainingQuota(providerId: string, units = 1): boolean {
    const status = this.getStatus(providerId);
    return status.unlimited || status.remaining >= units;
  }

  /**
   * Consumes `units` from a provider's daily quota and persists immediately to `localStorage`.
   */
  public consume(providerId: string, units = 1): QuotaStatus {
    const safeUnits = Math.max(0, Math.floor(units));
    const rec = this.ensureRecord(providerId);
    this.rolloverIfNeeded(rec);
    rec.usedToday += safeUnits;
    rec.totalLifetimeCalls += safeUnits;
    rec.lastUpdatedAt = Date.now();
    this.persist();
    return this.getStatus(providerId);
  }

  /**
   * Updates the daily quota limit for a specific provider (`-1` for unlimited).
   */
  public setLimit(providerId: string, dailyLimit: number): QuotaStatus {
    const rec = this.ensureRecord(providerId);
    rec.dailyLimit = dailyLimit;
    rec.lastUpdatedAt = Date.now();
    this.persist();
    return this.getStatus(providerId);
  }

  /** Resets today's usage count for one provider. */
  public resetProvider(providerId: string): QuotaStatus {
    const rec = this.ensureRecord(providerId);
    rec.usedToday = 0;
    rec.windowDateUtc = this.todayUtc();
    rec.lastUpdatedAt = Date.now();
    this.persist();
    return this.getStatus(providerId);
  }

  /** Resets today's usage counts across all tracked providers. */
  public resetAll(): void {
    const today = this.todayUtc();
    for (const rec of this.records.values()) {
      rec.usedToday = 0;
      rec.windowDateUtc = today;
      rec.lastUpdatedAt = Date.now();
    }
    this.persist();
  }

  private ensureRecord(providerId: string): QuotaRecord {
    let rec = this.records.get(providerId);
    if (!rec) {
      rec = {
        providerId,
        usedToday: 0,
        dailyLimit: DEFAULT_DAILY_QUOTAS[providerId] ?? 100,
        windowDateUtc: this.todayUtc(),
        lastUpdatedAt: Date.now(),
        totalLifetimeCalls: 0,
      };
      this.records.set(providerId, rec);
    }
    return rec;
  }

  private rolloverIfNeeded(rec: QuotaRecord): void {
    const today = this.todayUtc();
    if (rec.windowDateUtc !== today) {
      rec.usedToday = 0;
      rec.windowDateUtc = today;
      rec.lastUpdatedAt = Date.now();
      this.persist();
    }
  }

  private todayUtc(): string {
    return new Date().toISOString().slice(0, 10);
  }

  private resolveLocalStorage(): StorageLike | null {
    try {
      if (typeof globalThis !== 'undefined' && 'localStorage' in globalThis && globalThis.localStorage) {
        const testKey = '__ai_router_quota_probe__';
        globalThis.localStorage.setItem(testKey, '1');
        globalThis.localStorage.removeItem(testKey);
        return globalThis.localStorage;
      }
    } catch {
      // Blocked by privacy settings or non-browser runtime
    }
    return null;
  }

  private loadFromStorage(): void {
    if (!this.storage) return;
    try {
      const raw = this.storage.getItem(this.storageKey);
      if (!raw) return;
      const parsed = JSON.parse(raw) as Record<string, Partial<QuotaRecord>>;
      if (!parsed || typeof parsed !== 'object') return;
      for (const [id, item] of Object.entries(parsed)) {
        if (!item || typeof item !== 'object') continue;
        this.records.set(id, {
          providerId: id,
          usedToday: typeof item.usedToday === 'number' && item.usedToday >= 0 ? item.usedToday : 0,
          dailyLimit: typeof item.dailyLimit === 'number' ? item.dailyLimit : DEFAULT_DAILY_QUOTAS[id] ?? 100,
          windowDateUtc: typeof item.windowDateUtc === 'string' ? item.windowDateUtc : this.todayUtc(),
          lastUpdatedAt: typeof item.lastUpdatedAt === 'number' ? item.lastUpdatedAt : Date.now(),
          totalLifetimeCalls:
            typeof item.totalLifetimeCalls === 'number' && item.totalLifetimeCalls >= 0
              ? item.totalLifetimeCalls
              : 0,
        });
      }
    } catch {
      // Ignore malformed persisted data
    }
  }

  private persist(): void {
    if (!this.storage) return;
    try {
      const serializable: Record<string, QuotaRecord> = {};
      for (const [id, rec] of this.records.entries()) {
        serializable[id] = rec;
      }
      this.storage.setItem(this.storageKey, JSON.stringify(serializable));
    } catch {
      // Ignore storage quota exceptions
    }
  }
}

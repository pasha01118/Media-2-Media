/**
 * Hardware-, network-, battery-, and quota-aware Smart AI Router.
 * Selects the optimal {@link AIProvider} for each task and supports transparent fallbacks.
 *
 * @module router
 */

import { detectHardware } from './hardware.js';
import { QuotaTracker } from './quota.js';
import type {
  AIProvider,
  AITaskType,
  ChatRequest,
  ChatResult,
  EditImageRequest,
  HardwareProfile,
  ImageGenerationResult,
  ImageToImageRequest,
  RouteOptions,
  RouterDecision,
  RoutingPreference,
  ScoredCandidate,
  TextToImageRequest,
} from './types.js';

/**
 * Intelligent multi-provider AI router that evaluates runtime hardware,
 * network conditions, battery level, free quota remaining, and quality/speed preferences.
 */
export class SmartAIRouter {
  private readonly providers: Map<string, AIProvider> = new Map();
  public readonly quota: QuotaTracker;
  private cachedHardware: HardwareProfile | null = null;
  private readonly hardwareCacheTtlMs: number;

  /**
   * @param providers Initial list of {@link AIProvider} implementations.
   * @param quota Optional custom {@link QuotaTracker} instance.
   * @param hardwareCacheTtlMs Cache duration (ms) for hardware detection (default 15s).
   */
  constructor(
    providers: AIProvider[] = [],
    quota: QuotaTracker = new QuotaTracker(),
    hardwareCacheTtlMs = 15_000
  ) {
    this.quota = quota;
    this.hardwareCacheTtlMs = hardwareCacheTtlMs;
    for (const provider of providers) {
      this.registerProvider(provider);
    }
  }

  /** Registers or replaces a provider in the router. */
  public registerProvider(provider: AIProvider): void {
    this.providers.set(provider.id, provider);
  }

  /** Unregisters a provider by ID. */
  public removeProvider(providerId: string): boolean {
    return this.providers.delete(providerId);
  }

  /** Returns all registered providers. */
  public listProviders(): AIProvider[] {
    return Array.from(this.providers.values());
  }

  /** Retrieves a registered provider by ID. */
  public getProvider<T extends AIProvider = AIProvider>(providerId: string): T | undefined {
    return this.providers.get(providerId) as T | undefined;
  }

  /** Returns cached or freshly detected runtime hardware profile. */
  public async getHardware(forceRefresh = false): Promise<HardwareProfile> {
    const now = Date.now();
    if (
      !forceRefresh &&
      this.cachedHardware &&
      now - this.cachedHardware.detectedAt < this.hardwareCacheTtlMs
    ) {
      return this.cachedHardware;
    }
    this.cachedHardware = await detectHardware();
    return this.cachedHardware;
  }

  /**
   * Scores every provider supporting `task` and returns a transparent {@link RouterDecision}.
   */
  public async selectProvider(
    task: AITaskType,
    options: RouteOptions = {}
  ): Promise<RouterDecision> {
    const preference: RoutingPreference = options.preference ?? 'balanced';
    const excluded = new Set(options.excludeProviderIds ?? []);
    const hardware = await this.getHardware(Boolean(options.refreshHardware));

    const candidates = this.listProviders().filter(
      (p) => p.capabilities.includes(task) && !excluded.has(p.id)
    );

    const evaluated = await Promise.all(
      candidates.map(async (provider) => {
        const availability = await Promise.resolve(provider.isAvailable(hardware));
        const quotaStatus = this.quota.getStatus(provider.id);
        return this.scoreProvider(provider, availability.available, availability.reason, quotaStatus.remaining, quotaStatus.exhausted, hardware, preference, options.preferredProviderId);
      })
    );

    evaluated.sort((a, b) => {
      if (a.available !== b.available) return a.available ? -1 : 1;
      return b.score - a.score;
    });

    const winner = evaluated.find((c) => c.available && c.score > -100);
    return {
      task,
      preference,
      selectedProvider: winner ? this.providers.get(winner.providerId) ?? null : null,
      rankedCandidates: evaluated,
      hardware,
      decidedAt: Date.now(),
    };
  }

  /** Routes and executes a `textToImage` task with automatic fallback and quota tracking. */
  public async textToImage(
    request: TextToImageRequest,
    options: RouteOptions = {}
  ): Promise<{ result: ImageGenerationResult; decision: RouterDecision }> {
    return this.executeWithFallback('textToImage', options, (provider) =>
      provider.textToImage(request)
    );
  }

  /** Routes and executes an `imageToImage` task with automatic fallback and quota tracking. */
  public async imageToImage(
    request: ImageToImageRequest,
    options: RouteOptions = {}
  ): Promise<{ result: ImageGenerationResult; decision: RouterDecision }> {
    return this.executeWithFallback('imageToImage', options, (provider) =>
      provider.imageToImage(request)
    );
  }

  /** Routes and executes an `editImage` task with automatic fallback and quota tracking. */
  public async editImage(
    request: EditImageRequest,
    options: RouteOptions = {}
  ): Promise<{ result: ImageGenerationResult; decision: RouterDecision }> {
    return this.executeWithFallback('editImage', options, (provider) =>
      provider.editImage(request)
    );
  }

  /** Routes and executes a `chat` completion with automatic fallback and quota tracking. */
  public async chat(
    request: ChatRequest,
    options: RouteOptions = {}
  ): Promise<{ result: ChatResult; decision: RouterDecision }> {
    return this.executeWithFallback('chat', options, (provider) => provider.chat(request));
  }

  private async executeWithFallback<T>(
    task: AITaskType,
    options: RouteOptions,
    runner: (provider: AIProvider) => Promise<T>
  ): Promise<{ result: T; decision: RouterDecision }> {
    const decision = await this.selectProvider(task, options);
    const maxAttempts = 1 + (options.maxFallbacks ?? 2);
    const viable = decision.rankedCandidates
      .filter((c) => c.available)
      .slice(0, maxAttempts);

    if (viable.length === 0) {
      const details = decision.rankedCandidates
        .map((c) => `${c.providerId}: ${c.availabilityReason}`)
        .join('; ');
      throw new Error(`No available AI provider for "${task}". Candidates: ${details}`);
    }

    const errors: string[] = [];
    for (const candidate of viable) {
      const provider = this.providers.get(candidate.providerId);
      if (!provider) continue;
      try {
        const result = await runner(provider);
        this.quota.consume(provider.id, 1);
        return {
          result,
          decision: { ...decision, selectedProvider: provider },
        };
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        errors.push(`${provider.id}: ${msg}`);
      }
    }

    throw new Error(`All providers failed for "${task}": ${errors.join(' | ')}`);
  }

  private scoreProvider(
    provider: AIProvider,
    available: boolean,
    availabilityReason: string,
    quotaRemaining: number,
    quotaExhausted: boolean,
    hardware: HardwareProfile,
    preference: RoutingPreference,
    preferredProviderId?: string
  ): ScoredCandidate {
    const reasons: string[] = [];
    let score = 0;

    if (!available) {
      return {
        providerId: provider.id,
        providerName: provider.name,
        category: provider.category,
        score: -999,
        available: false,
        availabilityReason,
        quotaRemaining: Number.isFinite(quotaRemaining) ? quotaRemaining : -1,
        reasons: [availabilityReason],
      };
    }

    if (quotaExhausted) {
      return {
        providerId: provider.id,
        providerName: provider.name,
        category: provider.category,
        score: -500,
        available: false,
        availabilityReason: 'Daily free/budget quota exhausted.',
        quotaRemaining: 0,
        reasons: ['Daily quota exhausted (persisted in localStorage).'],
      };
    }

    // 1. Quality vs Speed weighting
    switch (preference) {
      case 'quality':
        score += provider.qualityRating * 6 + provider.speedRating * 2;
        reasons.push(`Quality-first weighting (Q=${provider.qualityRating}, S=${provider.speedRating})`);
        break;
      case 'speed':
        score += provider.speedRating * 6 + provider.qualityRating * 2;
        reasons.push(`Speed-first weighting (S=${provider.speedRating}, Q=${provider.qualityRating})`);
        break;
      case 'free':
        score += provider.qualityRating * 3 + provider.speedRating * 3;
        if (provider.isFreeTier) {
          score += 35;
          reasons.push('Free-tier / local bonus (+35)');
        } else {
          score -= 35;
          reasons.push('Paid Cloud GPU penalty in free mode (-35)');
        }
        break;
      case 'offline':
        if (provider.supportsOffline) {
          score += 60 + provider.qualityRating * 3 + provider.speedRating * 2;
          reasons.push('Offline-capable provider (+60)');
        } else {
          score -= 120;
          reasons.push('Requires internet in offline mode (-120)');
        }
        break;
      case 'balanced':
      default:
        score += provider.qualityRating * 4 + provider.speedRating * 4;
        if (provider.isFreeTier) {
          score += 12;
          reasons.push('Balanced free/local preference (+12)');
        }
        break;
    }

    // 2. Local GPU bonus (ComfyUI / Ollama on localhost: unlimited, private, fast)
    if (provider.category === 'local-gpu') {
      score += 24;
      reasons.push('Localhost GPU server active (+24)');
    }

    // 3. Hardware capability adjustments for in-browser Local providers
    if (provider.category === 'local') {
      if (provider.id === 'local-webgpu' && hardware.webgpu.adapterAvailable) {
        score += 18;
        reasons.push('WebGPU hardware adapter detected (+18)');
      }
      if (hardware.deviceMemoryGb !== null && hardware.deviceMemoryGb < 4) {
        score -= 12;
        reasons.push(`Low device RAM (${hardware.deviceMemoryGb} GB) penalty (-12)`);
      } else if (hardware.cpuCores >= 6) {
        score += 6;
        reasons.push(`Multi-core CPU (${hardware.cpuCores} cores) bonus (+6)`);
      }

      // Battery saver check: avoid heavy local GPU/CPU synthesis when battery < 20% and discharging
      if (
        hardware.battery.supported &&
        hardware.battery.charging === false &&
        hardware.battery.level !== null &&
        hardware.battery.level < 0.2
      ) {
        score -= 22;
        reasons.push(`Low discharging battery (${Math.round(hardware.battery.level * 100)}%) (-22)`);
      }
    }

    // 4. Network conditions
    const slowNetwork =
      hardware.network.saveData ||
      hardware.network.effectiveType === '2g' ||
      hardware.network.effectiveType === 'slow-2g';

    if (!hardware.network.online) {
      if (provider.supportsOffline) {
        score += 50;
        reasons.push('Offline mode: local/localhost prioritized (+50)');
      }
    } else if (slowNetwork) {
      if (provider.supportsOffline) {
        score += 20;
        reasons.push(`Slow/metered network (${hardware.network.effectiveType}) favors local (+20)`);
      } else {
        score -= 15;
        reasons.push('Slow/metered network penalty for cloud provider (-15)');
      }
    }

    // 5. Free quota remaining bonus / low-quota caution
    if (Number.isFinite(quotaRemaining)) {
      if (quotaRemaining <= 5) {
        score -= 14;
        reasons.push(`Low quota remaining (${quotaRemaining} left) (-14)`);
      } else if (quotaRemaining >= 50) {
        score += 6;
        reasons.push(`Healthy quota (${quotaRemaining} remaining) (+6)`);
      }
    } else {
      score += 5;
      reasons.push('Unlimited local quota (+5)');
    }

    // 6. Explicit caller pin
    if (preferredProviderId && provider.id === preferredProviderId) {
      score += 100;
      reasons.push('Explicitly requested by caller (+100)');
    }

    return {
      providerId: provider.id,
      providerName: provider.name,
      category: provider.category,
      score,
      available: true,
      availabilityReason,
      quotaRemaining: Number.isFinite(quotaRemaining) ? quotaRemaining : -1,
      reasons,
    };
  }
}

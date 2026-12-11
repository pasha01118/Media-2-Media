/**
 * TermuxDock AI Router — Zero-dependency ESM TypeScript library.
 *
 * Exports:
 * - Runtime hardware detection (`detectHardware`, `detectWebGPU`, `detectWebGL`, `detectBattery`, `detectNetwork`)
 * - Quota tracking with `localStorage` persistence (`QuotaTracker`)
 * - Unified `AIProvider` implementations across 4 tiers:
 *   - Local: `WebGPUProvider`, `WebGLProvider`, `WasmProvider`
 *   - Cloud Free: `GeminiProvider`, `GroqProvider`, `HuggingFaceInferenceProvider`, `OpenRouterProvider`
 *   - Cloud GPU: `ReplicateProvider`, `RunPodProvider`, `VastAIProvider`
 *   - Local GPU: `ComfyUIProvider` (localhost:8188), `OllamaProvider` (localhost:11434)
 * - Smart router (`SmartAIRouter`, `createDefaultAIRouter`)
 *
 * @module index
 */

export * from './types.js';
export * from './hardware.js';
export * from './quota.js';
export * from './router.js';
export * from './providers/base.js';
export * from './providers/local.js';
export * from './providers/cloudFree.js';
export * from './providers/cloudGpu.js';
export * from './providers/localGpu.js';

import {
  GeminiProvider,
  GroqProvider,
  HuggingFaceInferenceProvider,
  OpenRouterProvider,
} from './providers/cloudFree.js';
import { ReplicateProvider, RunPodProvider, VastAIProvider } from './providers/cloudGpu.js';
import { WasmProvider, WebGLProvider, WebGPUProvider } from './providers/local.js';
import { ComfyUIProvider, OllamaProvider } from './providers/localGpu.js';
import { QuotaTracker } from './quota.js';
import { SmartAIRouter } from './router.js';
import type { ProviderConfigMap } from './types.js';

/**
 * Convenience factory creating a {@link SmartAIRouter} pre-registered with all 12 built-in
 * Local, Local GPU, Cloud Free, and Cloud GPU providers.
 *
 * @param config Optional runtime API keys & localhost endpoints (kept strictly in memory).
 * @param quota Optional custom {@link QuotaTracker}.
 */
export function createDefaultAIRouter(
  config: ProviderConfigMap = {},
  quota: QuotaTracker = new QuotaTracker()
): SmartAIRouter {
  const providers = [
    // Tier 1: Local GPU (localhost containers)
    new ComfyUIProvider({
      baseUrl: config.comfyUiBaseUrl,
      checkpoint: config.comfyUiCheckpoint,
    }),
    new OllamaProvider({
      baseUrl: config.ollamaBaseUrl,
      model: config.ollamaModel,
    }),

    // Tier 2: Cloud Free-Tier REST providers
    new GeminiProvider({
      apiKey: config.geminiApiKey,
      chatModel: config.geminiModel,
    }),
    new GroqProvider({
      apiKey: config.groqApiKey,
      model: config.groqModel,
    }),
    new HuggingFaceInferenceProvider({
      apiKey: config.hfApiKey,
      imageModel: config.hfImageModel,
      chatModel: config.hfChatModel,
    }),
    new OpenRouterProvider({
      apiKey: config.openRouterApiKey,
      model: config.openRouterModel,
    }),

    // Tier 3: Cloud GPU REST providers
    new ReplicateProvider({
      apiKey: config.replicateApiKey,
      imageModelPath: config.replicateImageVersion,
      chatModelPath: config.replicateChatVersion,
    }),
    new RunPodProvider({
      apiKey: config.runPodApiKey,
      endpointId: config.runPodEndpointId,
    }),
    new VastAIProvider({
      apiKey: config.vastApiKey,
      endpointUrl: config.vastEndpointUrl,
    }),

    // Tier 4: Zero-network Local Browser GPU / CPU fallbacks
    new WebGPUProvider(),
    new WebGLProvider(),
    new WasmProvider(),
  ];

  return new SmartAIRouter(providers, quota);
}

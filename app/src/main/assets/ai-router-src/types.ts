/**
 * Core TypeScript types and unified provider contracts for the zero-dependency
 * multi-provider AI Router library.
 *
 * @module types
 */

/** Supported high-level AI inference task types. */
export type AITaskType = 'textToImage' | 'imageToImage' | 'editImage' | 'chat';

/** Routing optimization profile used by {@link SmartAIRouter}. */
export type RoutingPreference = 'balanced' | 'quality' | 'speed' | 'free' | 'offline';

/** Logical tier grouping for providers. */
export type ProviderCategory = 'local' | 'local-gpu' | 'cloud-free' | 'cloud-gpu';

/** Canonical identifiers for built-in providers. */
export type BuiltInProviderId =
  | 'local-webgpu'
  | 'local-webgl'
  | 'local-wasm'
  | 'cloud-gemini'
  | 'cloud-groq'
  | 'cloud-hf'
  | 'cloud-openrouter'
  | 'gpu-replicate'
  | 'gpu-runpod'
  | 'gpu-vast'
  | 'local-comfyui'
  | 'local-ollama';

/** WebGPU capability snapshot detected via `navigator.gpu`. */
export interface WebGPUInfo {
  supported: boolean;
  adapterAvailable: boolean;
  vendor?: string;
  architecture?: string;
  description?: string;
  maxBufferSize?: number;
}

/** WebGL capability snapshot detected via Canvas/OffscreenCanvas. */
export interface WebGLInfo {
  webgl2: boolean;
  webgl1: boolean;
  renderer?: string;
  vendor?: string;
  maxTextureSize?: number;
}

/** Battery status snapshot from `navigator.getBattery()`. */
export interface BatteryInfo {
  supported: boolean;
  /** Battery charge level from 0.0 to 1.0, or null if unavailable. */
  level: number | null;
  charging: boolean | null;
  chargingTimeSec: number | null;
  dischargingTimeSec: number | null;
}

/** Network Information API snapshot from `navigator.connection` & `navigator.onLine`. */
export interface NetworkInfo {
  supported: boolean;
  online: boolean;
  /** Effective connection type: 'slow-2g' | '2g' | '3g' | '4g' | 'unknown'. */
  effectiveType: string;
  /** Downlink speed estimate in Mbps, or null if unsupported. */
  downlinkMbps: number | null;
  /** Round-trip time estimate in milliseconds, or null if unsupported. */
  rttMs: number | null;
  /** True when user enabled data saver mode. */
  saveData: boolean;
}

/** Complete runtime hardware & environment capabilities snapshot. */
export interface HardwareProfile {
  webgpu: WebGPUInfo;
  webgl: WebGLInfo;
  wasmSupported: boolean;
  /** Logical CPU cores via `navigator.hardwareConcurrency`. */
  cpuCores: number;
  /** Approximate device RAM in GiB via `navigator.deviceMemory`, or null if unsupported. */
  deviceMemoryGb: number | null;
  battery: BatteryInfo;
  network: NetworkInfo;
  /** Epoch timestamp (ms) when detection ran. */
  detectedAt: number;
}

/** Parameters for generating a new image from a text prompt. */
export interface TextToImageRequest {
  prompt: string;
  negativePrompt?: string;
  width?: number;
  height?: number;
  steps?: number;
  seed?: number;
  model?: string;
  signal?: AbortSignal;
}

/** Parameters for transforming an existing image guided by a prompt. */
export interface ImageToImageRequest {
  /** Base64 data URL or Blob of the input image. */
  image: string;
  prompt: string;
  negativePrompt?: string;
  /** Denoising/transform strength from 0.0 to 1.0. */
  strength?: number;
  steps?: number;
  seed?: number;
  model?: string;
  signal?: AbortSignal;
}

/** Parameters for editing an image (optionally with an inpainting mask). */
export interface EditImageRequest {
  /** Base64 data URL of the source image. */
  image: string;
  /** Optional base64 data URL mask (white = edit region). */
  mask?: string;
  instruction: string;
  strength?: number;
  model?: string;
  signal?: AbortSignal;
}

/** Single chat conversation turn. */
export interface ChatMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

/** Parameters for text chat completion. */
export interface ChatRequest {
  messages: ChatMessage[];
  model?: string;
  temperature?: number;
  maxTokens?: number;
  signal?: AbortSignal;
}

/** Unified result returned by image generation/editing methods. */
export interface ImageGenerationResult {
  providerId: string;
  task: 'textToImage' | 'imageToImage' | 'editImage';
  /** Output image as a `data:image/...;base64,...` URL or remote image URL. */
  imageUrl: string;
  mimeType: string;
  width?: number;
  height?: number;
  latencyMs: number;
  metadata?: Record<string, unknown>;
}

/** Unified result returned by chat completions. */
export interface ChatResult {
  providerId: string;
  model: string;
  text: string;
  latencyMs: number;
  usage?: {
    promptTokens?: number;
    completionTokens?: number;
    totalTokens?: number;
  };
  metadata?: Record<string, unknown>;
}

/** Availability check result for an individual provider. */
export interface ProviderAvailability {
  available: boolean;
  reason: string;
}

/**
 * Unified AI provider contract implemented by all Local, Cloud Free,
 * Cloud GPU, and Local GPU backends.
 */
export interface AIProvider {
  /** Unique provider identifier (e.g. `local-webgpu`, `cloud-gemini`, `local-comfyui`). */
  readonly id: string;
  /** Human-readable provider display name. */
  readonly name: string;
  /** Tier classification used by the smart router. */
  readonly category: ProviderCategory;
  /** Supported AI task types. */
  readonly capabilities: readonly AITaskType[];
  /** Relative quality score (1-10) for routing heuristics. */
  readonly qualityRating: number;
  /** Relative speed score (1-10) for routing heuristics. */
  readonly speedRating: number;
  /** True when the provider does not incur per-request paid GPU charges. */
  readonly isFreeTier: boolean;
  /** True when the provider can run with zero internet connectivity. */
  readonly supportsOffline: boolean;

  /** Checks whether this provider can currently execute on the detected hardware/network. */
  isAvailable(hardware: HardwareProfile): Promise<ProviderAvailability> | ProviderAvailability;

  /** Generates an image from a text prompt. */
  textToImage(request: TextToImageRequest): Promise<ImageGenerationResult>;

  /** Transforms an existing image using a prompt. */
  imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult>;

  /** Edits an image according to an instruction and optional mask. */
  editImage(request: EditImageRequest): Promise<ImageGenerationResult>;

  /** Runs a multi-turn chat completion. */
  chat(request: ChatRequest): Promise<ChatResult>;
}

/** Persisted quota usage record for one provider. */
export interface QuotaRecord {
  providerId: string;
  usedToday: number;
  dailyLimit: number;
  /** UTC YYYY-MM-DD key representing the active daily quota window. */
  windowDateUtc: string;
  lastUpdatedAt: number;
  totalLifetimeCalls: number;
}

/** Computed quota status snapshot returned by {@link QuotaTracker}. */
export interface QuotaStatus extends QuotaRecord {
  remaining: number;
  percentUsed: number;
  exhausted: boolean;
  unlimited: boolean;
}

/** Candidate provider evaluation details produced by {@link SmartAIRouter}. */
export interface ScoredCandidate {
  providerId: string;
  providerName: string;
  category: ProviderCategory;
  score: number;
  available: boolean;
  availabilityReason: string;
  quotaRemaining: number;
  reasons: string[];
}

/** Detailed routing decision explaining why a provider was chosen. */
export interface RouterDecision {
  task: AITaskType;
  preference: RoutingPreference;
  selectedProvider: AIProvider | null;
  rankedCandidates: ScoredCandidate[];
  hardware: HardwareProfile;
  decidedAt: number;
}

/** Options for {@link SmartAIRouter.selectProvider} and execution methods. */
export interface RouteOptions {
  preference?: RoutingPreference;
  /** Explicitly prefer or pin a specific provider ID when available. */
  preferredProviderId?: string;
  /** Exclude specific provider IDs from consideration. */
  excludeProviderIds?: string[];
  /** Force a fresh hardware detection instead of using cached hardware profile. */
  refreshHardware?: boolean;
  /** Maximum number of fallback providers to try if the top choice fails. */
  maxFallbacks?: number;
}

/** Runtime credentials & endpoints passed in memory (never hardcoded). */
export interface ProviderConfigMap {
  geminiApiKey?: string;
  geminiModel?: string;
  groqApiKey?: string;
  groqModel?: string;
  hfApiKey?: string;
  hfImageModel?: string;
  hfChatModel?: string;
  openRouterApiKey?: string;
  openRouterModel?: string;
  replicateApiKey?: string;
  replicateImageVersion?: string;
  replicateChatVersion?: string;
  runPodApiKey?: string;
  runPodEndpointId?: string;
  vastApiKey?: string;
  vastEndpointUrl?: string;
  comfyUiBaseUrl?: string;
  comfyUiCheckpoint?: string;
  ollamaBaseUrl?: string;
  ollamaModel?: string;
}

/**
 * Shared HTTP, encoding, URL validation, and base provider helpers (zero dependencies).
 *
 * @module providers/base
 */

import type {
  AIProvider,
  AITaskType,
  ChatRequest,
  ChatResult,
  EditImageRequest,
  HardwareProfile,
  ImageGenerationResult,
  ImageToImageRequest,
  ProviderAvailability,
  ProviderCategory,
  TextToImageRequest,
} from '../types.js';

const LOCAL_LOOPBACK_HOSTS = new Set(['localhost', '127.0.0.1', '10.0.2.2']);

/**
 * Validates that an endpoint uses `https://` for remote hosts or `http://` for local loopback hosts.
 */
export function assertSafeEndpointUrl(rawUrl: string): string {
  const trimmed = rawUrl.trim().replace(/\/+$/, '');
  const parsed = new URL(trimmed);
  const isLocal = LOCAL_LOOPBACK_HOSTS.has(parsed.hostname.toLowerCase());
  if (parsed.protocol === 'https:') return trimmed;
  if (parsed.protocol === 'http:' && isLocal) return trimmed;
  throw new Error(
    `Unsafe endpoint URL "${trimmed}": HTTPS is required for non-localhost endpoints.`
  );
}

/**
 * Executes a `fetch` request with an explicit timeout and optional caller `AbortSignal`.
 */
export async function fetchWithTimeout(
  url: string,
  init: RequestInit = {},
  timeoutMs = 30_000
): Promise<Response> {
  const controller = new AbortController();
  const externalSignal = init.signal;

  const onExternalAbort = (): void => controller.abort(externalSignal?.reason);
  if (externalSignal) {
    if (externalSignal.aborted) {
      controller.abort(externalSignal.reason);
    } else {
      externalSignal.addEventListener('abort', onExternalAbort, { once: true });
    }
  }

  const timer = setTimeout(() => controller.abort(new Error(`Request timed out after ${timeoutMs}ms`)), timeoutMs);
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timer);
    if (externalSignal) {
      externalSignal.removeEventListener('abort', onExternalAbort);
    }
  }
}

/**
 * Performs a JSON REST request and throws a descriptive error on non-2xx HTTP responses.
 */
export async function fetchJson<T>(
  url: string,
  init: RequestInit = {},
  timeoutMs = 30_000
): Promise<T> {
  const response = await fetchWithTimeout(url, init, timeoutMs);
  if (!response.ok) {
    const bodyText = await response.text().catch(() => '');
    throw new Error(`HTTP ${response.status} from ${url}: ${bodyText.slice(0, 240)}`);
  }
  return (await response.json()) as T;
}

/**
 * Converts binary bytes (`ArrayBuffer`) into a base64 `data:<mimeType>;base64,...` URL.
 */
export function arrayBufferToDataUrl(buffer: ArrayBuffer, mimeType = 'image/png'): string {
  const bytes = new Uint8Array(buffer);
  let binary = '';
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const chunk = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...chunk);
  }
  const base64 = btoa(binary);
  return `data:${mimeType};base64,${base64}`;
}

/**
 * Strips the `data:<mime>;base64,` prefix if present and returns raw base64 + mimeType.
 */
export function parseDataUrl(input: string): { mimeType: string; base64: string } {
  const trimmed = input.trim();
  if (trimmed.startsWith('data:') && trimmed.includes(',')) {
    const header = trimmed.slice(5, trimmed.indexOf(','));
    const mimeType = header.split(';')[0] || 'image/png';
    const base64 = trimmed.slice(trimmed.indexOf(',') + 1);
    return { mimeType, base64 };
  }
  return { mimeType: 'image/png', base64: trimmed };
}

/**
 * Converts a base64 data URL into a `Blob` suitable for multipart/binary `fetch` uploads.
 */
export function dataUrlToBlob(dataUrl: string): Blob {
  const { mimeType, base64 } = parseDataUrl(dataUrl);
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return new Blob([bytes], { type: mimeType });
}

/**
 * Deterministic 32-bit FNV-1a hash helper for seeding local procedural pipelines.
 */
export function hashString(input: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < input.length; i++) {
    hash ^= input.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  return hash >>> 0;
}

/**
 * Abstract convenience base class throwing explicit errors for unsupported tasks.
 */
export abstract class BaseAIProvider implements AIProvider {
  public abstract readonly id: string;
  public abstract readonly name: string;
  public abstract readonly category: ProviderCategory;
  public abstract readonly capabilities: readonly AITaskType[];
  public abstract readonly qualityRating: number;
  public abstract readonly speedRating: number;
  public abstract readonly isFreeTier: boolean;
  public abstract readonly supportsOffline: boolean;

  public abstract isAvailable(hardware: HardwareProfile): Promise<ProviderAvailability> | ProviderAvailability;

  public async textToImage(_request: TextToImageRequest): Promise<ImageGenerationResult> {
    throw new Error(`Provider "${this.id}" does not support textToImage.`);
  }

  public async imageToImage(_request: ImageToImageRequest): Promise<ImageGenerationResult> {
    throw new Error(`Provider "${this.id}" does not support imageToImage.`);
  }

  public async editImage(_request: EditImageRequest): Promise<ImageGenerationResult> {
    throw new Error(`Provider "${this.id}" does not support editImage.`);
  }

  public async chat(_request: ChatRequest): Promise<ChatResult> {
    throw new Error(`Provider "${this.id}" does not support chat.`);
  }
}

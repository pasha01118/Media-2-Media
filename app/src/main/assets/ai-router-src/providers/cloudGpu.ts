/**
 * Cloud GPU REST Providers: Replicate, RunPod Serverless, and Vast.ai Worker endpoints.
 *
 * @module providers/cloudGpu
 */

import type {
  AITaskType,
  ChatRequest,
  ChatResult,
  EditImageRequest,
  HardwareProfile,
  ImageGenerationResult,
  ImageToImageRequest,
  ProviderAvailability,
  TextToImageRequest,
} from '../types.js';
import { assertSafeEndpointUrl, BaseAIProvider, fetchJson } from './base.js';

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Replicate Cloud GPU provider via `https://api.replicate.com/v1/predictions` with status polling.
 */
export class ReplicateProvider extends BaseAIProvider {
  public readonly id = 'gpu-replicate';
  public readonly name = 'Replicate (Cloud GPU)';
  public readonly category = 'cloud-gpu' as const;
  public readonly capabilities: readonly AITaskType[] = [
    'textToImage',
    'imageToImage',
    'editImage',
    'chat',
  ];
  public readonly qualityRating = 10;
  public readonly speedRating = 7;
  public readonly isFreeTier = false;
  public readonly supportsOffline = false;

  private apiKey: string;
  private imageModelPath: string;
  private chatModelPath: string;

  constructor(options: { apiKey?: string; imageModelPath?: string; chatModelPath?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.imageModelPath = options.imageModelPath ?? 'black-forest-labs/flux-schnell';
    this.chatModelPath = options.chatModelPath ?? 'meta/meta-llama-3-70b-instruct';
  }

  public setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — Replicate unavailable.' };
    if (!this.apiKey) return { available: false, reason: 'Replicate API token not configured.' };
    return { available: true, reason: 'Replicate Cloud GPU token ready.' };
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    return this.runImagePrediction('textToImage', request.model ?? this.imageModelPath, {
      prompt: request.prompt,
      negative_prompt: request.negativePrompt,
      width: request.width ?? 1024,
      height: request.height ?? 1024,
      num_inference_steps: request.steps ?? 4,
      seed: request.seed,
    }, request.signal);
  }

  public async imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult> {
    return this.runImagePrediction('imageToImage', request.model ?? this.imageModelPath, {
      image: request.image,
      prompt: request.prompt,
      prompt_strength: request.strength ?? 0.65,
      num_inference_steps: request.steps ?? 20,
      seed: request.seed,
    }, request.signal);
  }

  public async editImage(request: EditImageRequest): Promise<ImageGenerationResult> {
    return this.runImagePrediction('editImage', request.model ?? this.imageModelPath, {
      image: request.image,
      mask: request.mask,
      prompt: request.instruction,
      prompt_strength: request.strength ?? 0.75,
    }, request.signal);
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.chatModelPath;
    const prompt = request.messages.map((m) => `${m.role.toUpperCase()}: ${m.content}`).join('\n');
    const output = await this.createAndPollPrediction(model, {
      prompt,
      temperature: request.temperature ?? 0.7,
      max_tokens: request.maxTokens ?? 1024,
    }, request.signal);

    const text = Array.isArray(output) ? output.join('') : String(output ?? '');
    return {
      providerId: this.id,
      model,
      text: text.trim(),
      latencyMs: Math.round(performance.now() - start),
    };
  }

  private async runImagePrediction(
    task: 'textToImage' | 'imageToImage' | 'editImage',
    modelPath: string,
    input: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<ImageGenerationResult> {
    const start = performance.now();
    const output = await this.createAndPollPrediction(modelPath, input, signal);
    const imageUrl = Array.isArray(output) ? String(output[0] ?? '') : String(output ?? '');
    if (!imageUrl) throw new Error('Replicate prediction returned no output image URL.');
    return {
      providerId: this.id,
      task,
      imageUrl,
      mimeType: 'image/png',
      latencyMs: Math.round(performance.now() - start),
      metadata: { modelPath },
    };
  }

  private async createAndPollPrediction(
    modelPath: string,
    input: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<unknown> {
    const endpoint = `https://api.replicate.com/v1/models/${modelPath}/predictions`;
    let prediction = await fetchJson<{
      id: string;
      status: string;
      output?: unknown;
      error?: string;
      urls?: { get?: string };
    }>(endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.apiKey}`,
        Prefer: 'wait=20',
      },
      body: JSON.stringify({ input }),
      signal,
    }, 35_000);

    let attempts = 0;
    while (
      (prediction.status === 'starting' || prediction.status === 'processing') &&
      prediction.urls?.get &&
      attempts < 30
    ) {
      await sleep(1500);
      attempts++;
      prediction = await fetchJson(prediction.urls.get, {
        headers: { Authorization: `Bearer ${this.apiKey}` },
        signal,
      });
    }

    if (prediction.status !== 'succeeded') {
      throw new Error(`Replicate prediction ${prediction.status}: ${prediction.error ?? 'failed'}`);
    }
    return prediction.output;
  }
}

/**
 * RunPod Serverless Cloud GPU provider via `https://api.runpod.ai/v2/{endpointId}/runsync`.
 */
export class RunPodProvider extends BaseAIProvider {
  public readonly id = 'gpu-runpod';
  public readonly name = 'RunPod (Cloud GPU)';
  public readonly category = 'cloud-gpu' as const;
  public readonly capabilities: readonly AITaskType[] = [
    'textToImage',
    'imageToImage',
    'editImage',
    'chat',
  ];
  public readonly qualityRating = 9;
  public readonly speedRating = 8;
  public readonly isFreeTier = false;
  public readonly supportsOffline = false;

  private apiKey: string;
  private endpointId: string;

  constructor(options: { apiKey?: string; endpointId?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.endpointId = options.endpointId?.trim() ?? '';
  }

  public configure(apiKey: string, endpointId: string): void {
    this.apiKey = apiKey.trim();
    this.endpointId = endpointId.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — RunPod unreachable.' };
    if (!this.apiKey || !this.endpointId) {
      return { available: false, reason: 'RunPod API key and endpointId required.' };
    }
    return { available: true, reason: `RunPod serverless endpoint ${this.endpointId} ready.` };
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    return this.invokeImage('textToImage', {
      task: 'textToImage',
      prompt: request.prompt,
      negative_prompt: request.negativePrompt,
      width: request.width ?? 1024,
      height: request.height ?? 1024,
      steps: request.steps ?? 20,
    }, request.signal);
  }

  public async imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult> {
    return this.invokeImage('imageToImage', {
      task: 'imageToImage',
      image: request.image,
      prompt: request.prompt,
      strength: request.strength ?? 0.65,
    }, request.signal);
  }

  public async editImage(request: EditImageRequest): Promise<ImageGenerationResult> {
    return this.invokeImage('editImage', {
      task: 'editImage',
      image: request.image,
      mask: request.mask,
      instruction: request.instruction,
    }, request.signal);
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const res = await this.callRunSync<{ text?: string; output?: string }>({
      task: 'chat',
      messages: request.messages,
      temperature: request.temperature ?? 0.7,
      max_tokens: request.maxTokens ?? 1024,
    }, request.signal);

    return {
      providerId: this.id,
      model: request.model ?? `runpod:${this.endpointId}`,
      text: String(res.text ?? res.output ?? '').trim(),
      latencyMs: Math.round(performance.now() - start),
    };
  }

  private async invokeImage(
    task: 'textToImage' | 'imageToImage' | 'editImage',
    input: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<ImageGenerationResult> {
    const start = performance.now();
    const res = await this.callRunSync<{ image_url?: string; image?: string }>(input, signal);
    const imageUrl = res.image_url ?? res.image ?? '';
    if (!imageUrl) throw new Error('RunPod worker returned no image output.');
    return {
      providerId: this.id,
      task,
      imageUrl,
      mimeType: 'image/png',
      latencyMs: Math.round(performance.now() - start),
    };
  }

  private async callRunSync<T>(input: Record<string, unknown>, signal?: AbortSignal): Promise<T> {
    const url = `https://api.runpod.ai/v2/${encodeURIComponent(this.endpointId)}/runsync`;
    const envelope = await fetchJson<{ status?: string; output?: T; error?: string }>(
      url,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${this.apiKey}`,
        },
        body: JSON.stringify({ input }),
        signal,
      },
      60_000
    );
    if (envelope.error || envelope.status === 'FAILED') {
      throw new Error(`RunPod error: ${envelope.error ?? 'FAILED'}`);
    }
    return (envelope.output ?? ({} as T)) as T;
  }
}

/**
 * Vast.ai Cloud GPU worker REST provider (connects to an HTTPS Vast.ai inference endpoint).
 */
export class VastAIProvider extends BaseAIProvider {
  public readonly id = 'gpu-vast';
  public readonly name = 'Vast.ai (Cloud GPU)';
  public readonly category = 'cloud-gpu' as const;
  public readonly capabilities: readonly AITaskType[] = [
    'textToImage',
    'imageToImage',
    'editImage',
    'chat',
  ];
  public readonly qualityRating = 9;
  public readonly speedRating = 7;
  public readonly isFreeTier = false;
  public readonly supportsOffline = false;

  private apiKey: string;
  private endpointUrl: string;

  constructor(options: { apiKey?: string; endpointUrl?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.endpointUrl = options.endpointUrl?.trim() ?? '';
  }

  public configure(apiKey: string, endpointUrl: string): void {
    this.apiKey = apiKey.trim();
    this.endpointUrl = endpointUrl.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — Vast.ai unreachable.' };
    if (!this.apiKey || !this.endpointUrl) {
      return { available: false, reason: 'Vast.ai API key and HTTPS worker endpointUrl required.' };
    }
    try {
      assertSafeEndpointUrl(this.endpointUrl);
      return { available: true, reason: 'Vast.ai GPU worker configured.' };
    } catch (err) {
      return { available: false, reason: err instanceof Error ? err.message : 'Invalid Vast.ai URL.' };
    }
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    return this.postImage('textToImage', '/generate', {
      prompt: request.prompt,
      negative_prompt: request.negativePrompt,
      width: request.width ?? 1024,
      height: request.height ?? 1024,
      steps: request.steps ?? 20,
    }, request.signal);
  }

  public async imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult> {
    return this.postImage('imageToImage', '/img2img', {
      image: request.image,
      prompt: request.prompt,
      strength: request.strength ?? 0.65,
    }, request.signal);
  }

  public async editImage(request: EditImageRequest): Promise<ImageGenerationResult> {
    return this.postImage('editImage', '/edit', {
      image: request.image,
      mask: request.mask,
      instruction: request.instruction,
    }, request.signal);
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const base = assertSafeEndpointUrl(this.endpointUrl);
    const data = await fetchJson<{
      choices?: Array<{ message?: { content?: string } }>;
      text?: string;
    }>(`${base}/v1/chat/completions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.apiKey}`,
      },
      body: JSON.stringify({
        model: request.model ?? 'vast-default',
        messages: request.messages,
        temperature: request.temperature ?? 0.7,
        max_tokens: request.maxTokens ?? 1024,
      }),
      signal: request.signal,
    }, 60_000);

    return {
      providerId: this.id,
      model: request.model ?? 'vast-gpu',
      text: (data.choices?.[0]?.message?.content ?? data.text ?? '').trim(),
      latencyMs: Math.round(performance.now() - start),
    };
  }

  private async postImage(
    task: 'textToImage' | 'imageToImage' | 'editImage',
    route: string,
    payload: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<ImageGenerationResult> {
    const start = performance.now();
    const base = assertSafeEndpointUrl(this.endpointUrl);
    const data = await fetchJson<{ imageUrl?: string; image?: string }>(
      `${base}${route}`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${this.apiKey}`,
        },
        body: JSON.stringify(payload),
        signal,
      },
      60_000
    );
    const imageUrl = data.imageUrl ?? data.image ?? '';
    if (!imageUrl) throw new Error('Vast.ai endpoint returned no image output.');
    return {
      providerId: this.id,
      task,
      imageUrl,
      mimeType: 'image/png',
      latencyMs: Math.round(performance.now() - start),
    };
  }
}

/**
 * Local GPU / Edge Container Providers via localhost REST:
 * - ComfyUI (`http://localhost:8188`) for textToImage, imageToImage, and editImage
 * - Ollama (`http://localhost:11434`) for local LLM chat
 *
 * @module providers/localGpu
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
import {
  arrayBufferToDataUrl,
  assertSafeEndpointUrl,
  BaseAIProvider,
  dataUrlToBlob,
  fetchJson,
  fetchWithTimeout,
} from './base.js';

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Local ComfyUI GPU provider connecting to `http://localhost:8188` via standard `fetch()`.
 * Supports live liveness detection (`/system_stats`), workflow queuing (`/prompt`),
 * history polling (`/history/{id}`), and output retrieval (`/view`).
 */
export class ComfyUIProvider extends BaseAIProvider {
  public readonly id = 'local-comfyui';
  public readonly name = 'ComfyUI (localhost:8188)';
  public readonly category = 'local-gpu' as const;
  public readonly capabilities: readonly AITaskType[] = ['textToImage', 'imageToImage', 'editImage'];
  public readonly qualityRating = 10;
  public readonly speedRating = 9;
  public readonly isFreeTier = true;
  public readonly supportsOffline = true;

  private readonly baseUrl: string;
  private readonly defaultCheckpoint: string;

  constructor(options: { baseUrl?: string; checkpoint?: string } = {}) {
    super();
    this.baseUrl = assertSafeEndpointUrl(options.baseUrl ?? 'http://localhost:8188');
    this.defaultCheckpoint = options.checkpoint ?? 'v1-5-pruned-emaonly.safetensors';
  }

  public async isAvailable(_hardware: HardwareProfile): Promise<ProviderAvailability> {
    try {
      const res = await fetchWithTimeout(`${this.baseUrl}/system_stats`, { method: 'GET' }, 1800);
      if (res.ok) {
        return { available: true, reason: `ComfyUI live at ${this.baseUrl}` };
      }
      return { available: false, reason: `ComfyUI responded HTTP ${res.status}` };
    } catch {
      return { available: false, reason: `ComfyUI not reachable at ${this.baseUrl}` };
    }
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    const start = performance.now();
    const seed = request.seed ?? Math.floor(Math.random() * 1_000_000_000);
    const workflow = {
      '3': {
        class_type: 'KSampler',
        inputs: {
          seed,
          steps: request.steps ?? 20,
          cfg: 7.5,
          sampler_name: 'euler',
          scheduler: 'normal',
          denoise: 1.0,
          model: ['4', 0],
          positive: ['6', 0],
          negative: ['7', 0],
          latent_image: ['5', 0],
        },
      },
      '4': {
        class_type: 'CheckpointLoaderSimple',
        inputs: { ckpt_name: request.model ?? this.defaultCheckpoint },
      },
      '5': {
        class_type: 'EmptyLatentImage',
        inputs: { width: request.width ?? 512, height: request.height ?? 512, batch_size: 1 },
      },
      '6': {
        class_type: 'CLIPTextEncode',
        inputs: { text: request.prompt, clip: ['4', 1] },
      },
      '7': {
        class_type: 'CLIPTextEncode',
        inputs: { text: request.negativePrompt ?? '', clip: ['4', 1] },
      },
      '8': {
        class_type: 'VAEDecode',
        inputs: { samples: ['3', 0], vae: ['4', 2] },
      },
      '9': {
        class_type: 'SaveImage',
        inputs: { filename_prefix: 'TermuxDock', images: ['8', 0] },
      },
    };

    const imageUrl = await this.submitAndFetchFirstImage(workflow, request.signal);
    return {
      providerId: this.id,
      task: 'textToImage',
      imageUrl,
      mimeType: 'image/png',
      width: request.width ?? 512,
      height: request.height ?? 512,
      latencyMs: Math.round(performance.now() - start),
      metadata: { endpoint: this.baseUrl, seed },
    };
  }

  public async imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult> {
    const start = performance.now();
    const uploadedName = await this.uploadInputImage(request.image, request.signal);
    const seed = request.seed ?? Math.floor(Math.random() * 1_000_000_000);
    const workflow = {
      '1': { class_type: 'LoadImage', inputs: { image: uploadedName } },
      '2': { class_type: 'VAEEncode', inputs: { pixels: ['1', 0], vae: ['4', 2] } },
      '3': {
        class_type: 'KSampler',
        inputs: {
          seed,
          steps: request.steps ?? 20,
          cfg: 7.5,
          sampler_name: 'euler',
          scheduler: 'normal',
          denoise: request.strength ?? 0.65,
          model: ['4', 0],
          positive: ['6', 0],
          negative: ['7', 0],
          latent_image: ['2', 0],
        },
      },
      '4': {
        class_type: 'CheckpointLoaderSimple',
        inputs: { ckpt_name: request.model ?? this.defaultCheckpoint },
      },
      '6': { class_type: 'CLIPTextEncode', inputs: { text: request.prompt, clip: ['4', 1] } },
      '7': { class_type: 'CLIPTextEncode', inputs: { text: request.negativePrompt ?? '', clip: ['4', 1] } },
      '8': { class_type: 'VAEDecode', inputs: { samples: ['3', 0], vae: ['4', 2] } },
      '9': { class_type: 'SaveImage', inputs: { filename_prefix: 'TermuxDock_img2img', images: ['8', 0] } },
    };

    const imageUrl = await this.submitAndFetchFirstImage(workflow, request.signal);
    return {
      providerId: this.id,
      task: 'imageToImage',
      imageUrl,
      mimeType: 'image/png',
      latencyMs: Math.round(performance.now() - start),
    };
  }

  public async editImage(request: EditImageRequest): Promise<ImageGenerationResult> {
    return this.imageToImage({
      image: request.image,
      prompt: request.instruction,
      strength: request.strength ?? 0.72,
      model: request.model,
      signal: request.signal,
    }).then((res) => ({ ...res, task: 'editImage' }));
  }

  private async uploadInputImage(dataUrl: string, signal?: AbortSignal): Promise<string> {
    const blob = dataUrlToBlob(dataUrl);
    const form = new FormData();
    form.append('image', blob, `input_${Date.now()}.png`);
    const res = await fetchJson<{ name: string }>(`${this.baseUrl}/upload/image`, {
      method: 'POST',
      body: form,
      signal,
    });
    return res.name;
  }

  private async submitAndFetchFirstImage(
    workflow: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<string> {
    const queued = await fetchJson<{ prompt_id: string }>(`${this.baseUrl}/prompt`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt: workflow }),
      signal,
    });

    const promptId = queued.prompt_id;
    for (let attempt = 0; attempt < 45; attempt++) {
      await sleep(1000);
      const history = await fetchJson<
        Record<
          string,
          { outputs?: Record<string, { images?: Array<{ filename: string; subfolder: string; type: string }> }> }
        >
      >(`${this.baseUrl}/history/${encodeURIComponent(promptId)}`, { signal });

      const entry = history[promptId];
      const outputs = entry?.outputs ? Object.values(entry.outputs) : [];
      const firstImg = outputs.flatMap((o) => o.images ?? [])[0];
      if (firstImg) {
        const viewUrl =
          `${this.baseUrl}/view?filename=${encodeURIComponent(firstImg.filename)}` +
          `&subfolder=${encodeURIComponent(firstImg.subfolder ?? '')}` +
          `&type=${encodeURIComponent(firstImg.type ?? 'output')}`;
        const imgRes = await fetchWithTimeout(viewUrl, { signal }, 30_000);
        if (!imgRes.ok) throw new Error(`Failed to fetch ComfyUI output image (HTTP ${imgRes.status})`);
        return arrayBufferToDataUrl(
          await imgRes.arrayBuffer(),
          imgRes.headers.get('content-type') ?? 'image/png'
        );
      }
    }
    throw new Error('Timed out waiting for ComfyUI workflow completion.');
  }
}

/**
 * Local Ollama GPU/ARM64 provider connecting to `http://localhost:11434` via standard `fetch()`.
 */
export class OllamaProvider extends BaseAIProvider {
  public readonly id = 'local-ollama';
  public readonly name = 'Ollama (localhost:11434)';
  public readonly category = 'local-gpu' as const;
  public readonly capabilities: readonly AITaskType[] = ['chat'];
  public readonly qualityRating = 9;
  public readonly speedRating = 8;
  public readonly isFreeTier = true;
  public readonly supportsOffline = true;

  private readonly baseUrl: string;
  private defaultModel: string;

  constructor(options: { baseUrl?: string; model?: string } = {}) {
    super();
    this.baseUrl = assertSafeEndpointUrl(options.baseUrl ?? 'http://localhost:11434');
    this.defaultModel = options.model ?? 'llama3.2';
  }

  public async isAvailable(_hardware: HardwareProfile): Promise<ProviderAvailability> {
    try {
      const data = await fetchJson<{ models?: Array<{ name: string }> }>(
        `${this.baseUrl}/api/tags`,
        { method: 'GET' },
        1800
      );
      const count = data.models?.length ?? 0;
      if (count > 0 && data.models?.[0]?.name && this.defaultModel === 'llama3.2') {
        this.defaultModel = data.models[0].name;
      }
      return {
        available: true,
        reason: `Ollama live at ${this.baseUrl} (${count} local models).`,
      };
    } catch {
      return { available: false, reason: `Ollama not reachable at ${this.baseUrl}` };
    }
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.defaultModel;
    const data = await fetchJson<{
      model?: string;
      message?: { content?: string };
      prompt_eval_count?: number;
      eval_count?: number;
    }>(
      `${this.baseUrl}/api/chat`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          model,
          messages: request.messages,
          stream: false,
          options: {
            temperature: request.temperature ?? 0.7,
            num_predict: request.maxTokens ?? 1024,
          },
        }),
        signal: request.signal,
      },
      60_000
    );

    return {
      providerId: this.id,
      model: data.model ?? model,
      text: data.message?.content?.trim() ?? '',
      latencyMs: Math.round(performance.now() - start),
      usage: {
        promptTokens: data.prompt_eval_count,
        completionTokens: data.eval_count,
        totalTokens: (data.prompt_eval_count ?? 0) + (data.eval_count ?? 0),
      },
    };
  }
}

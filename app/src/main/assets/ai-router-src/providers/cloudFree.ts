/**
 * Cloud Free-Tier REST Providers: Gemini, Groq, Hugging Face Inference, and OpenRouter.
 * API keys are supplied strictly at runtime in memory — never hardcoded or stored in localStorage.
 *
 * @module providers/cloudFree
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
  BaseAIProvider,
  dataUrlToBlob,
  fetchJson,
  fetchWithTimeout,
  parseDataUrl,
} from './base.js';

/** Configuration for {@link GeminiProvider}. */
export interface GeminiProviderOptions {
  apiKey?: string;
  chatModel?: string;
  imageModel?: string;
}

/**
 * Google Gemini Cloud Free-Tier provider (chat + multimodal image edit/generation via REST).
 */
export class GeminiProvider extends BaseAIProvider {
  public readonly id = 'cloud-gemini';
  public readonly name = 'Gemini (Cloud Free)';
  public readonly category = 'cloud-free' as const;
  public readonly capabilities: readonly AITaskType[] = ['chat', 'textToImage', 'editImage'];
  public readonly qualityRating = 9;
  public readonly speedRating = 8;
  public readonly isFreeTier = true;
  public readonly supportsOffline = false;

  private apiKey: string;
  private chatModel: string;
  private imageModel: string;

  constructor(options: GeminiProviderOptions = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.chatModel = options.chatModel ?? 'gemini-2.5-flash';
    this.imageModel = options.imageModel ?? 'gemini-2.0-flash-preview-image-generation';
  }

  /** Updates the in-memory runtime API key. */
  public setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — cloud API unavailable.' };
    if (!this.apiKey) return { available: false, reason: 'Gemini runtime API key not configured.' };
    return { available: true, reason: 'Gemini API key configured & online.' };
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.chatModel;
    const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;

    const contents = request.messages
      .filter((m) => m.role !== 'system')
      .map((m) => ({
        role: m.role === 'assistant' ? 'model' : 'user',
        parts: [{ text: m.content }],
      }));
    const systemPrompt = request.messages.find((m) => m.role === 'system')?.content;

    const payload: Record<string, unknown> = {
      contents,
      generationConfig: {
        temperature: request.temperature ?? 0.7,
        maxOutputTokens: request.maxTokens ?? 1024,
      },
    };
    if (systemPrompt) {
      payload.systemInstruction = { parts: [{ text: systemPrompt }] };
    }

    const data = await fetchJson<{
      candidates?: Array<{ content?: { parts?: Array<{ text?: string }> } }>;
      usageMetadata?: { promptTokenCount?: number; candidatesTokenCount?: number; totalTokenCount?: number };
    }>(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-goog-api-key': this.apiKey,
      },
      body: JSON.stringify(payload),
      signal: request.signal,
    });

    const text =
      data.candidates?.[0]?.content?.parts
        ?.map((p) => p.text ?? '')
        .join('')
        .trim() ?? '';

    return {
      providerId: this.id,
      model,
      text,
      latencyMs: Math.round(performance.now() - start),
      usage: {
        promptTokens: data.usageMetadata?.promptTokenCount,
        completionTokens: data.usageMetadata?.candidatesTokenCount,
        totalTokens: data.usageMetadata?.totalTokenCount,
      },
    };
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    return this.generateOrEditImage('textToImage', request.prompt, undefined, request.model, request.signal);
  }

  public async editImage(request: EditImageRequest): Promise<ImageGenerationResult> {
    return this.generateOrEditImage('editImage', request.instruction, request.image, request.model, request.signal);
  }

  private async generateOrEditImage(
    task: 'textToImage' | 'editImage',
    prompt: string,
    sourceDataUrl: string | undefined,
    modelOverride: string | undefined,
    signal?: AbortSignal
  ): Promise<ImageGenerationResult> {
    const start = performance.now();
    const model = modelOverride ?? this.imageModel;
    const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;

    const parts: Array<Record<string, unknown>> = [{ text: prompt }];
    if (sourceDataUrl) {
      const { mimeType, base64 } = parseDataUrl(sourceDataUrl);
      parts.push({ inlineData: { mimeType, data: base64 } });
    }

    const data = await fetchJson<{
      candidates?: Array<{
        content?: { parts?: Array<{ inlineData?: { mimeType?: string; data?: string } }> };
      }>;
    }>(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-goog-api-key': this.apiKey,
      },
      body: JSON.stringify({
        contents: [{ role: 'user', parts }],
        generationConfig: { responseModalities: ['IMAGE', 'TEXT'] },
      }),
      signal,
    }, 60_000);

    const imgPart = data.candidates?.[0]?.content?.parts?.find((p) => p.inlineData?.data);
    if (!imgPart?.inlineData?.data) {
      throw new Error('Gemini response did not include inline image data.');
    }
    const mimeType = imgPart.inlineData.mimeType ?? 'image/png';
    return {
      providerId: this.id,
      task,
      imageUrl: `data:${mimeType};base64,${imgPart.inlineData.data}`,
      mimeType,
      latencyMs: Math.round(performance.now() - start),
    };
  }
}

/**
 * Groq ultra-fast Cloud Free-Tier chat provider (OpenAI-compatible REST endpoint).
 */
export class GroqProvider extends BaseAIProvider {
  public readonly id = 'cloud-groq';
  public readonly name = 'Groq (Cloud Free)';
  public readonly category = 'cloud-free' as const;
  public readonly capabilities: readonly AITaskType[] = ['chat'];
  public readonly qualityRating = 8;
  public readonly speedRating = 10;
  public readonly isFreeTier = true;
  public readonly supportsOffline = false;

  private apiKey: string;
  private defaultModel: string;

  constructor(options: { apiKey?: string; model?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.defaultModel = options.model ?? 'llama-3.3-70b-versatile';
  }

  public setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — Groq unreachable.' };
    if (!this.apiKey) return { available: false, reason: 'Groq runtime API key not configured.' };
    return { available: true, reason: 'Groq API ready.' };
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.defaultModel;
    const data = await fetchJson<{
      choices?: Array<{ message?: { content?: string } }>;
      usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number };
    }>('https://api.groq.com/openai/v1/chat/completions', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.apiKey}`,
      },
      body: JSON.stringify({
        model,
        messages: request.messages,
        temperature: request.temperature ?? 0.7,
        max_tokens: request.maxTokens ?? 1024,
      }),
      signal: request.signal,
    });

    return {
      providerId: this.id,
      model,
      text: data.choices?.[0]?.message?.content?.trim() ?? '',
      latencyMs: Math.round(performance.now() - start),
      usage: {
        promptTokens: data.usage?.prompt_tokens,
        completionTokens: data.usage?.completion_tokens,
        totalTokens: data.usage?.total_tokens,
      },
    };
  }
}

/**
 * Hugging Face Inference API Cloud Free-Tier provider (textToImage, imageToImage, chat).
 */
export class HuggingFaceInferenceProvider extends BaseAIProvider {
  public readonly id = 'cloud-hf';
  public readonly name = 'HF Inference (Cloud Free)';
  public readonly category = 'cloud-free' as const;
  public readonly capabilities: readonly AITaskType[] = ['textToImage', 'imageToImage', 'chat'];
  public readonly qualityRating = 8;
  public readonly speedRating = 6;
  public readonly isFreeTier = true;
  public readonly supportsOffline = false;

  private apiKey: string;
  private imageModel: string;
  private chatModel: string;

  constructor(options: { apiKey?: string; imageModel?: string; chatModel?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.imageModel = options.imageModel ?? 'black-forest-labs/FLUX.1-schnell';
    this.chatModel = options.chatModel ?? 'Qwen/Qwen2.5-7B-Instruct';
  }

  public setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — Hugging Face unreachable.' };
    if (!this.apiKey) return { available: false, reason: 'HF Inference token not configured.' };
    return { available: true, reason: 'HF Inference token ready.' };
  }

  public async textToImage(request: TextToImageRequest): Promise<ImageGenerationResult> {
    const start = performance.now();
    const model = request.model ?? this.imageModel;
    const url = `https://router.huggingface.co/hf-inference/models/${model}`;
    const response = await fetchWithTimeout(
      url,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${this.apiKey}`,
        },
        body: JSON.stringify({
          inputs: request.prompt,
          parameters: {
            negative_prompt: request.negativePrompt,
            width: request.width,
            height: request.height,
            num_inference_steps: request.steps,
          },
        }),
        signal: request.signal,
      },
      60_000
    );
    if (!response.ok) {
      throw new Error(`HF Inference HTTP ${response.status}: ${(await response.text()).slice(0, 200)}`);
    }
    const mimeType = response.headers.get('content-type') ?? 'image/png';
    const imageUrl = arrayBufferToDataUrl(await response.arrayBuffer(), mimeType);
    return {
      providerId: this.id,
      task: 'textToImage',
      imageUrl,
      mimeType,
      width: request.width,
      height: request.height,
      latencyMs: Math.round(performance.now() - start),
      metadata: { model },
    };
  }

  public async imageToImage(request: ImageToImageRequest): Promise<ImageGenerationResult> {
    const start = performance.now();
    const model = request.model ?? this.imageModel;
    const url = `https://router.huggingface.co/hf-inference/models/${model}`;
    const blob = dataUrlToBlob(request.image);
    const response = await fetchWithTimeout(
      url,
      {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${this.apiKey}`,
          'Content-Type': blob.type || 'image/png',
        },
        body: blob,
        signal: request.signal,
      },
      60_000
    );
    if (!response.ok) {
      throw new Error(`HF img2img HTTP ${response.status}: ${(await response.text()).slice(0, 200)}`);
    }
    const mimeType = response.headers.get('content-type') ?? 'image/png';
    const imageUrl = arrayBufferToDataUrl(await response.arrayBuffer(), mimeType);
    return {
      providerId: this.id,
      task: 'imageToImage',
      imageUrl,
      mimeType,
      latencyMs: Math.round(performance.now() - start),
      metadata: { model },
    };
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.chatModel;
    const data = await fetchJson<{
      choices?: Array<{ message?: { content?: string } }>;
    }>('https://router.huggingface.co/v1/chat/completions', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.apiKey}`,
      },
      body: JSON.stringify({
        model,
        messages: request.messages,
        temperature: request.temperature ?? 0.7,
        max_tokens: request.maxTokens ?? 1024,
      }),
      signal: request.signal,
    });
    return {
      providerId: this.id,
      model,
      text: data.choices?.[0]?.message?.content?.trim() ?? '',
      latencyMs: Math.round(performance.now() - start),
    };
  }
}

/**
 * OpenRouter Cloud Free-Tier provider (accesses `:free` multi-model chat endpoints via REST).
 */
export class OpenRouterProvider extends BaseAIProvider {
  public readonly id = 'cloud-openrouter';
  public readonly name = 'OpenRouter (Cloud Free)';
  public readonly category = 'cloud-free' as const;
  public readonly capabilities: readonly AITaskType[] = ['chat'];
  public readonly qualityRating = 8;
  public readonly speedRating = 7;
  public readonly isFreeTier = true;
  public readonly supportsOffline = false;

  private apiKey: string;
  private defaultModel: string;

  constructor(options: { apiKey?: string; model?: string } = {}) {
    super();
    this.apiKey = options.apiKey?.trim() ?? '';
    this.defaultModel = options.model ?? 'meta-llama/llama-3.3-70b-instruct:free';
  }

  public setApiKey(key: string): void {
    this.apiKey = key.trim();
  }

  public isAvailable(hardware: HardwareProfile): ProviderAvailability {
    if (!hardware.network.online) return { available: false, reason: 'Offline — OpenRouter unreachable.' };
    if (!this.apiKey) return { available: false, reason: 'OpenRouter API key not configured.' };
    return { available: true, reason: 'OpenRouter free-tier ready.' };
  }

  public async chat(request: ChatRequest): Promise<ChatResult> {
    const start = performance.now();
    const model = request.model ?? this.defaultModel;
    const data = await fetchJson<{
      choices?: Array<{ message?: { content?: string } }>;
      usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number };
    }>('https://openrouter.ai/api/v1/chat/completions', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.apiKey}`,
        'X-Title': 'TermuxDock AI Router',
      },
      body: JSON.stringify({
        model,
        messages: request.messages,
        temperature: request.temperature ?? 0.7,
        max_tokens: request.maxTokens ?? 1024,
      }),
      signal: request.signal,
    });

    return {
      providerId: this.id,
      model,
      text: data.choices?.[0]?.message?.content?.trim() ?? '',
      latencyMs: Math.round(performance.now() - start),
      usage: {
        promptTokens: data.usage?.prompt_tokens,
        completionTokens: data.usage?.completion_tokens,
        totalTokens: data.usage?.total_tokens,
      },
    };
  }
}

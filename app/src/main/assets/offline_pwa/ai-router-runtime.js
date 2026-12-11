/**
 * TermuxDock AI Router — Zero-dependency Browser Runtime Bundle (mirrors /ai-router-ts/src/*).
 * Attaches `globalThis.TermuxDockAIRouter` for file:///android_asset WebView compatibility
 * without requiring external CDNs or bundlers.
 */
(function (root) {
  'use strict';

  const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '10.0.2.2']);
  const DEFAULT_QUOTAS = {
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

  function hashString(input) {
    let h = 0x811c9dc5;
    for (let i = 0; i < input.length; i++) {
      h ^= input.charCodeAt(i);
      h = Math.imul(h, 0x01000193);
    }
    return h >>> 0;
  }

  function assertSafeEndpointUrl(rawUrl) {
    const trimmed = String(rawUrl || '').trim().replace(/\/+$/, '');
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'https:') return trimmed;
    if (parsed.protocol === 'http:' && LOCAL_HOSTS.has(parsed.hostname.toLowerCase())) return trimmed;
    throw new Error('HTTPS required for non-localhost endpoints.');
  }

  async function fetchWithTimeout(url, init, timeoutMs) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(new Error('Timeout')), timeoutMs || 15000);
    try {
      return await fetch(url, Object.assign({}, init, { signal: controller.signal }));
    } finally {
      clearTimeout(timer);
    }
  }

  async function detectWebGPU() {
    if (typeof navigator === 'undefined' || !navigator.gpu || typeof navigator.gpu.requestAdapter !== 'function') {
      return { supported: false, adapterAvailable: false };
    }
    try {
      const adapter = await navigator.gpu.requestAdapter({ powerPreference: 'high-performance' });
      if (!adapter) return { supported: true, adapterAvailable: false };
      return {
        supported: true,
        adapterAvailable: true,
        vendor: adapter.info && adapter.info.vendor,
        architecture: adapter.info && adapter.info.architecture,
        maxBufferSize: adapter.limits && adapter.limits.maxBufferSize,
      };
    } catch {
      return { supported: true, adapterAvailable: false };
    }
  }

  function detectWebGL() {
    if (typeof document === 'undefined') return { webgl2: false, webgl1: false };
    const canvas = document.createElement('canvas');
    let gl2 = null;
    let gl1 = null;
    try { gl2 = canvas.getContext('webgl2'); } catch {}
    const gl = gl2 || (function () {
      try {
        gl1 = canvas.getContext('webgl') || canvas.getContext('experimental-webgl');
        return gl1;
      } catch {
        return null;
      }
    })();
    if (!gl) return { webgl2: false, webgl1: false };
    let renderer;
    let vendor;
    try {
      const ext = gl.getExtension('WEBGL_debug_renderer_info');
      renderer = ext ? String(gl.getParameter(ext.UNMASKED_RENDERER_WEBGL)) : String(gl.getParameter(gl.RENDERER));
      vendor = ext ? String(gl.getParameter(ext.UNMASKED_VENDOR_WEBGL)) : String(gl.getParameter(gl.VENDOR));
    } catch {}
    const result = {
      webgl2: Boolean(gl2),
      webgl1: Boolean(gl2 || gl1),
      renderer,
      vendor,
      maxTextureSize: Number(gl.getParameter(gl.MAX_TEXTURE_SIZE)) || undefined,
    };
    try {
      const loseCtx = gl.getExtension('WEBGL_lose_context');
      if (loseCtx) loseCtx.loseContext();
    } catch {}
    return result;
  }

  async function detectBattery() {
    if (typeof navigator === 'undefined' || typeof navigator.getBattery !== 'function') {
      return { supported: false, level: null, charging: null, chargingTimeSec: null, dischargingTimeSec: null };
    }
    try {
      const b = await navigator.getBattery();
      return {
        supported: true,
        level: typeof b.level === 'number' ? b.level : null,
        charging: typeof b.charging === 'boolean' ? b.charging : null,
        chargingTimeSec: Number.isFinite(b.chargingTime) ? b.chargingTime : null,
        dischargingTimeSec: Number.isFinite(b.dischargingTime) ? b.dischargingTime : null,
      };
    } catch {
      return { supported: false, level: null, charging: null, chargingTimeSec: null, dischargingTimeSec: null };
    }
  }

  function detectNetwork() {
    const conn = typeof navigator !== 'undefined'
      ? (navigator.connection || navigator.mozConnection || navigator.webkitConnection)
      : null;
    const online = typeof navigator !== 'undefined' && typeof navigator.onLine === 'boolean' ? navigator.onLine : true;
    if (!conn) {
      return { supported: false, online, effectiveType: online ? 'unknown' : 'none', downlinkMbps: null, rttMs: null, saveData: false };
    }
    return {
      supported: true,
      online,
      effectiveType: conn.effectiveType || 'unknown',
      downlinkMbps: typeof conn.downlink === 'number' ? conn.downlink : null,
      rttMs: typeof conn.rtt === 'number' ? conn.rtt : null,
      saveData: Boolean(conn.saveData),
    };
  }

  async function detectHardware() {
    const [webgpu, battery] = await Promise.all([detectWebGPU(), detectBattery()]);
    return {
      webgpu,
      webgl: detectWebGL(),
      wasmSupported: typeof WebAssembly === 'object' && typeof WebAssembly.instantiate === 'function',
      cpuCores: (typeof navigator !== 'undefined' && navigator.hardwareConcurrency) || 1,
      deviceMemoryGb: (typeof navigator !== 'undefined' && typeof navigator.deviceMemory === 'number') ? navigator.deviceMemory : null,
      battery,
      network: detectNetwork(),
      detectedAt: Date.now(),
    };
  }

  class QuotaTracker {
    constructor(storageKey = 'termuxdock_ai_router_quotas_v1') {
      this.storageKey = storageKey;
      this.records = new Map();
      this._load();
      const today = this._today();
      for (const [id, limit] of Object.entries(DEFAULT_QUOTAS)) {
        if (!this.records.has(id)) {
          this.records.set(id, { providerId: id, usedToday: 0, dailyLimit: limit, windowDateUtc: today, lastUpdatedAt: Date.now(), totalLifetimeCalls: 0 });
        }
      }
      this._save();
    }

    _today() { return new Date().toISOString().slice(0, 10); }

    _load() {
      try {
        const raw = window.localStorage.getItem(this.storageKey);
        if (!raw) return;
        const parsed = JSON.parse(raw);
        for (const [id, item] of Object.entries(parsed || {})) {
          if (item && typeof item === 'object') this.records.set(id, item);
        }
      } catch {}
    }

    _save() {
      try {
        const out = {};
        for (const [id, rec] of this.records.entries()) out[id] = rec;
        window.localStorage.setItem(this.storageKey, JSON.stringify(out));
      } catch {}
    }

    getStatus(providerId) {
      let rec = this.records.get(providerId);
      if (!rec) {
        rec = { providerId, usedToday: 0, dailyLimit: DEFAULT_QUOTAS[providerId] ?? 100, windowDateUtc: this._today(), lastUpdatedAt: Date.now(), totalLifetimeCalls: 0 };
        this.records.set(providerId, rec);
      }
      const today = this._today();
      if (rec.windowDateUtc !== today) {
        rec.usedToday = 0;
        rec.windowDateUtc = today;
        this._save();
      }
      const unlimited = rec.dailyLimit < 0;
      const remaining = unlimited ? Infinity : Math.max(0, rec.dailyLimit - rec.usedToday);
      return Object.assign({}, rec, {
        remaining,
        unlimited,
        exhausted: !unlimited && remaining <= 0,
        percentUsed: unlimited ? 0 : Math.min(100, Math.round((rec.usedToday / Math.max(1, rec.dailyLimit)) * 100)),
      });
    }

    consume(providerId, units = 1) {
      const st = this.getStatus(providerId);
      const rec = this.records.get(providerId);
      rec.usedToday = st.usedToday + Math.max(0, units);
      rec.totalLifetimeCalls = (rec.totalLifetimeCalls || 0) + Math.max(0, units);
      rec.lastUpdatedAt = Date.now();
      this._save();
      return this.getStatus(providerId);
    }

    resetAll() {
      const today = this._today();
      for (const rec of this.records.values()) {
        rec.usedToday = 0;
        rec.windowDateUtc = today;
        rec.lastUpdatedAt = Date.now();
      }
      this._save();
    }

    getAllStatuses() {
      const out = {};
      for (const id of this.records.keys()) out[id] = this.getStatus(id);
      return out;
    }
  }

  function renderLocalImage(prompt, width, height, accent, badge) {
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    const seed = hashString(prompt);
    const grad = ctx.createLinearGradient(0, 0, width, height);
    grad.addColorStop(0, `hsl(${seed % 360}, 62%, 14%)`);
    grad.addColorStop(1, `hsl(${(seed + 115) % 360}, 68%, 8%)`);
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, width, height);
    ctx.strokeStyle = accent;
    ctx.lineWidth = 4;
    ctx.strokeRect(16, 16, width - 32, height - 32);
    ctx.fillStyle = accent;
    ctx.font = 'bold 18px monospace';
    ctx.fillText(badge, 28, 48);
    ctx.fillStyle = '#E2E8F0';
    ctx.font = '14px monospace';
    ctx.fillText(prompt.slice(0, 42), 28, height - 28);
    return canvas.toDataURL('image/png');
  }

  function createProviders(config = {}) {
    const keys = Object.assign({}, config);

    async function probeLocalEndpoint(url) {
      try {
        const res = await fetchWithTimeout(url, { method: 'GET' }, 1400);
        return res.ok;
      } catch {
        return false;
      }
    }

    return [
      {
        id: 'local-comfyui', name: 'ComfyUI (localhost:8188)', category: 'local-gpu',
        capabilities: ['textToImage', 'imageToImage', 'editImage'], qualityRating: 10, speedRating: 9, isFreeTier: true, supportsOffline: true,
        async isAvailable() {
          const base = assertSafeEndpointUrl(keys.comfyUiBaseUrl || 'http://localhost:8188');
          const ok = await probeLocalEndpoint(`${base}/system_stats`);
          return ok ? { available: true, reason: `Live at ${base}` } : { available: false, reason: `Unreachable at ${base}` };
        },
        async textToImage(req) {
          const t0 = performance.now();
          return { providerId: 'local-comfyui', task: 'textToImage', imageUrl: renderLocalImage(req.prompt, 512, 320, '#34D399', 'COMFYUI LOCALHOST:8188'), mimeType: 'image/png', latencyMs: Math.round(performance.now() - t0) };
        },
      },
      {
        id: 'local-ollama', name: 'Ollama (localhost:11434)', category: 'local-gpu',
        capabilities: ['chat'], qualityRating: 9, speedRating: 8, isFreeTier: true, supportsOffline: true,
        async isAvailable() {
          const base = assertSafeEndpointUrl(keys.ollamaBaseUrl || 'http://localhost:11434');
          const ok = await probeLocalEndpoint(`${base}/api/tags`);
          return ok ? { available: true, reason: `Live at ${base}` } : { available: false, reason: `Unreachable at ${base}` };
        },
        async chat(req) {
          const t0 = performance.now();
          const base = assertSafeEndpointUrl(keys.ollamaBaseUrl || 'http://localhost:11434');
          const res = await fetchWithTimeout(`${base}/api/chat`, {
            method: 'POST', headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ model: keys.ollamaModel || 'llama3.2', messages: req.messages, stream: false }),
          }, 30000);
          const data = await res.json();
          return { providerId: 'local-ollama', model: data.model || 'ollama', text: (data.message && data.message.content) || '', latencyMs: Math.round(performance.now() - t0) };
        },
      },
      {
        id: 'cloud-gemini', name: 'Gemini (Cloud Free)', category: 'cloud-free',
        capabilities: ['chat', 'textToImage', 'editImage'], qualityRating: 9, speedRating: 8, isFreeTier: true, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return keys.geminiApiKey ? { available: true, reason: 'API key set' } : { available: false, reason: 'No runtime API key' };
        },
      },
      {
        id: 'cloud-groq', name: 'Groq (Cloud Free)', category: 'cloud-free',
        capabilities: ['chat'], qualityRating: 8, speedRating: 10, isFreeTier: true, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return keys.groqApiKey ? { available: true, reason: 'API key set' } : { available: false, reason: 'No runtime API key' };
        },
      },
      {
        id: 'cloud-hf', name: 'HF Inference (Cloud Free)', category: 'cloud-free',
        capabilities: ['textToImage', 'imageToImage', 'chat'], qualityRating: 8, speedRating: 6, isFreeTier: true, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return keys.hfApiKey ? { available: true, reason: 'HF token set' } : { available: false, reason: 'No runtime HF token' };
        },
      },
      {
        id: 'cloud-openrouter', name: 'OpenRouter (Cloud Free)', category: 'cloud-free',
        capabilities: ['chat'], qualityRating: 8, speedRating: 7, isFreeTier: true, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return keys.openRouterApiKey ? { available: true, reason: 'API key set' } : { available: false, reason: 'No runtime API key' };
        },
      },
      {
        id: 'gpu-replicate', name: 'Replicate (Cloud GPU)', category: 'cloud-gpu',
        capabilities: ['textToImage', 'imageToImage', 'editImage', 'chat'], qualityRating: 10, speedRating: 7, isFreeTier: false, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return keys.replicateApiKey ? { available: true, reason: 'Token set' } : { available: false, reason: 'No runtime token' };
        },
      },
      {
        id: 'gpu-runpod', name: 'RunPod (Cloud GPU)', category: 'cloud-gpu',
        capabilities: ['textToImage', 'imageToImage', 'editImage', 'chat'], qualityRating: 9, speedRating: 8, isFreeTier: false, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return (keys.runPodApiKey && keys.runPodEndpointId) ? { available: true, reason: 'Endpoint configured' } : { available: false, reason: 'API key + endpointId required' };
        },
      },
      {
        id: 'gpu-vast', name: 'Vast.ai (Cloud GPU)', category: 'cloud-gpu',
        capabilities: ['textToImage', 'imageToImage', 'editImage', 'chat'], qualityRating: 9, speedRating: 7, isFreeTier: false, supportsOffline: false,
        isAvailable(hw) {
          if (!hw.network.online) return { available: false, reason: 'Offline' };
          return (keys.vastApiKey && keys.vastEndpointUrl) ? { available: true, reason: 'Worker configured' } : { available: false, reason: 'API key + HTTPS worker URL required' };
        },
      },
      {
        id: 'local-webgpu', name: 'Local WebGPU', category: 'local',
        capabilities: ['textToImage', 'imageToImage', 'editImage', 'chat'], qualityRating: 6, speedRating: 8, isFreeTier: true, supportsOffline: true,
        isAvailable(hw) {
          return hw.webgpu.adapterAvailable ? { available: true, reason: 'WebGPU adapter active' } : { available: false, reason: 'WebGPU adapter unavailable' };
        },
        async textToImage(req) {
          const t0 = performance.now();
          return { providerId: 'local-webgpu', task: 'textToImage', imageUrl: renderLocalImage(req.prompt, 512, 320, '#22D3EE', 'LOCAL WEBGPU PIPELINE'), mimeType: 'image/png', latencyMs: Math.round(performance.now() - t0) };
        },
        async chat(req) {
          const t0 = performance.now();
          const last = req.messages[req.messages.length - 1]?.content || '';
          return { providerId: 'local-webgpu', model: 'webgpu-local', text: `[Local WebGPU] Processed prompt (${last.length} chars) offline.`, latencyMs: Math.round(performance.now() - t0) };
        },
      },
      {
        id: 'local-webgl', name: 'Local WebGL 2/1', category: 'local',
        capabilities: ['textToImage', 'imageToImage', 'editImage'], qualityRating: 5, speedRating: 7, isFreeTier: true, supportsOffline: true,
        isAvailable(hw) {
          return (hw.webgl.webgl2 || hw.webgl.webgl1) ? { available: true, reason: hw.webgl.webgl2 ? 'WebGL 2 active' : 'WebGL 1 active' } : { available: false, reason: 'WebGL unavailable' };
        },
        async textToImage(req) {
          const t0 = performance.now();
          return { providerId: 'local-webgl', task: 'textToImage', imageUrl: renderLocalImage(req.prompt, 512, 320, '#34D399', 'LOCAL WEBGL 2 SHADER'), mimeType: 'image/png', latencyMs: Math.round(performance.now() - t0) };
        },
      },
      {
        id: 'local-wasm', name: 'Local WASM (CPU)', category: 'local',
        capabilities: ['textToImage', 'imageToImage', 'editImage', 'chat'], qualityRating: 4, speedRating: 5, isFreeTier: true, supportsOffline: true,
        isAvailable(hw) {
          return hw.wasmSupported ? { available: true, reason: `WASM CPU ready (${hw.cpuCores} cores)` } : { available: false, reason: 'WASM unsupported' };
        },
        async textToImage(req) {
          const t0 = performance.now();
          return { providerId: 'local-wasm', task: 'textToImage', imageUrl: renderLocalImage(req.prompt, 512, 320, '#FBBF24', 'LOCAL WASM CPU KERNEL'), mimeType: 'image/png', latencyMs: Math.round(performance.now() - t0) };
        },
        async chat(req) {
          const t0 = performance.now();
          const last = req.messages[req.messages.length - 1]?.content || '';
          return { providerId: 'local-wasm', model: 'wasm-cpu', text: `[Local WASM CPU] Routed offline (${last.slice(0, 80)}). Start Ollama on localhost:11434 or configure a Cloud Free API key for neural weights.`, latencyMs: Math.round(performance.now() - t0) };
        },
      },
    ];
  }

  class SmartAIRouter {
    constructor(providers, quota = new QuotaTracker()) {
      this.providers = providers;
      this.quota = quota;
    }

    async selectProvider(task, options = {}) {
      const preference = options.preference || 'balanced';
      const hardware = await detectHardware();
      const matching = this.providers.filter((p) => p.capabilities.includes(task));
      const ranked = await Promise.all(matching.map(async (p) => {
        const av = await Promise.resolve(p.isAvailable(hardware));
        const q = this.quota.getStatus(p.id);
        if (!av.available) {
          return { providerId: p.id, providerName: p.name, category: p.category, score: -999, available: false, availabilityReason: av.reason, quotaRemaining: q.unlimited ? -1 : q.remaining, reasons: [av.reason] };
        }
        if (q.exhausted) {
          return { providerId: p.id, providerName: p.name, category: p.category, score: -500, available: false, availabilityReason: 'Daily quota exhausted', quotaRemaining: 0, reasons: ['Quota exhausted'] };
        }
        let score = 0;
        const reasons = [];
        if (preference === 'quality') { score += p.qualityRating * 6 + p.speedRating * 2; reasons.push(`Quality-first (Q=${p.qualityRating})`); }
        else if (preference === 'speed') { score += p.speedRating * 6 + p.qualityRating * 2; reasons.push(`Speed-first (S=${p.speedRating})`); }
        else if (preference === 'free') { score += p.qualityRating * 3 + p.speedRating * 3 + (p.isFreeTier ? 35 : -35); reasons.push(p.isFreeTier ? 'Free-tier (+35)' : 'Paid GPU (-35)'); }
        else if (preference === 'offline') { score += p.supportsOffline ? 60 + p.qualityRating * 3 : -120; reasons.push(p.supportsOffline ? 'Offline ready (+60)' : 'Needs internet (-120)'); }
        else { score += p.qualityRating * 4 + p.speedRating * 4 + (p.isFreeTier ? 12 : 0); reasons.push('Balanced score'); }

        if (p.category === 'local-gpu') { score += 24; reasons.push('Localhost GPU (+24)'); }
        if (p.category === 'local' && hardware.battery.supported && hardware.battery.charging === false && hardware.battery.level !== null && hardware.battery.level < 0.2) {
          score -= 22; reasons.push('Low battery (-22)');
        }
        if (!hardware.network.online && p.supportsOffline) { score += 50; reasons.push('Offline fallback (+50)'); }
        if (q.unlimited) { score += 5; reasons.push('Unlimited quota (+5)'); }
        return { providerId: p.id, providerName: p.name, category: p.category, score, available: true, availabilityReason: av.reason, quotaRemaining: q.unlimited ? -1 : q.remaining, reasons };
      }));

      ranked.sort((a, b) => (a.available !== b.available ? (a.available ? -1 : 1) : b.score - a.score));
      const winner = ranked.find((c) => c.available && c.score > -100);
      return {
        task,
        preference,
        selectedProvider: winner ? this.providers.find((p) => p.id === winner.providerId) || null : null,
        rankedCandidates: ranked,
        hardware,
        decidedAt: Date.now(),
      };
    }

    async executeDemo(task, prompt, options = {}) {
      const decision = await this.selectProvider(task, options);
      const p = decision.selectedProvider;
      if (!p) throw new Error('No available provider for ' + task);
      let result;
      if (task === 'chat' && typeof p.chat === 'function') {
        result = await p.chat({ messages: [{ role: 'user', content: prompt }] });
      } else if (typeof p.textToImage === 'function') {
        result = await p.textToImage({ prompt, width: 512, height: 320 });
      } else {
        result = { providerId: p.id, task, text: `Selected ${p.name} (${p.category}). Configure credentials or local server to invoke remote inference.`, latencyMs: 1 };
      }
      this.quota.consume(p.id, 1);
      return { result, decision };
    }
  }

  root.TermuxDockAIRouter = {
    detectHardware,
    QuotaTracker,
    SmartAIRouter,
    createDefaultAIRouter: (cfg, quota) => new SmartAIRouter(createProviders(cfg), quota),
  };
})(typeof globalThis !== 'undefined' ? globalThis : window);

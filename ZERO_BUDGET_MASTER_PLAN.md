
# 🎞️Media 2 Media 

## 🧪 Zero-Budget Experimental Prototype — Master Plan

> **Status**: Experimental Prototype | **Budget**: $0 | **Mode**: Research & Test (3+ months) | **Target**: Multi-platform, Local-First, Cloud-Burst

---

## 🎯 Project Vision

Build a **provider-agnostic, locally-deployable AI image generation platform** that:
- Runs **entirely on free tiers** (zero budget)
- Works **offline** with local GPU when available
- **Bursts to cloud** free GPU when local unavailable
- Deploys **identically** via Docker on: Windows, Linux, macOS, Android (Termux), Kaggle, HF Spaces, Colab, Lightning
- Supports **Android APK** via Termux + WebView wrapper
- Integrates **any local GPU** (NVIDIA/AMD/Apple Silicon) automatically

---

## 🏗️ Core Architecture

```
                    UNIFIED AI GATEWAY
         (Single API -> Routes to Best Available Provider)

        LOCAL GPU          FREE CLOUD GPU        EDGE/FREE API
     (Auto-detect)       PROVIDERS              TIERS
   • NVIDIA/AMD         • Kaggle (30h/wk)      • Gemini 1.5 Flash
   • Apple Silicon      • HF ZeroGPU (45m/d)   • Groq (14k/d)
   • CPU fallback       • Lightning (22h/mo)   • HF Inference (30k/mo)
   • Ollama/llama.cpp   • SageMaker Lab (4h/wk)• OpenRouter free
                        • RunPod/Vast (spot)   • Replicate ($10)
                        • Colab (unreliable)   • Together AI ($1)
```

---

## 🆓 Complete Free GPU Provider Matrix (2024/2025)

### Tier 1: Always Available (API-Based, No GPU Needed)

| Provider | Free Quota | Models | Best For | Integration |
|----------|------------|--------|----------|-------------|
| **Google Gemini 1.5 Flash** | 1,500 RPM / 1M tokens/min | gemini-1.5-flash, 2.0-flash-exp | Text, Vision, Multimodal, JSON | REST API |
| **Groq** | 14,400 req/day (600 RPM) | Llama-3.1-70B/8B, Gemma2, Mixtral | Ultra-fast text, streaming, JSON | REST API |
| **Hugging Face Inference** | 30,000 req/month | SDXL, Flux-schnell, Qwen-Image-Edit, Llama | Images, Editing, Text | REST API |
| **OpenRouter (Free Models)** | 20-30 RPM | Gemini-2.0-flash-exp:free, Llama-3.1-8B:free, Qwen-2.5:free | Fallback text | REST API |
| **Together AI** | $1 credit = ~10M tokens | Llama-3.1-405B, Flux, Qwen2.5 | Large model testing | REST API |

### Tier 2: Free GPU Compute (Container/Notebook Based)

| Platform | GPU | Free Quota | VRAM | Best For | Access Method |
|----------|-----|------------|------|----------|---------------|
| **Kaggle Notebooks** | 2× T4 | **30 hrs/week** | 32 GB | Batch gen, LoRA training, ComfyUI headless | Web UI / CLI |
| **HF Spaces (ZeroGPU)** | A10G/T4 | **45 min/day** | 24 GB | Gradio demos, inference endpoints | Web UI / Docker deploy |
| **Lightning AI Studios** | T4/A10G | **22 hrs/month** | 24 GB | Persistent dev env, VS Code browser | Web UI / CLI |
| **SageMaker Studio Lab** | T4 | **4 hrs/week** | 16 GB | JupyterLab, persistent storage | Web UI (free tier) |
| **Google Colab** | T4/K80 | ~12 hrs (unreliable) | 16 GB | Prototyping only | Web UI |
| **Replicate** | T4/A100 | $10 credit (~14h T4) | 24-40 GB | Burst workloads, async API | REST API + Webhooks |

### Tier 3: Spot/Community Cloud (Requires $5-10 Credit)

| Platform | GPU | Spot Price | Free Credit | Best For |
|----------|-----|------------|-------------|----------|
| **RunPod Community** | RTX 3090/4090 | $0.17-0.35/hr | $5-10 occasionally | Persistent ComfyUI, training |
| **Vast.ai** | RTX 3090/4090 | $0.12-0.18/hr | $5-10 occasionally | Cheapest spot, custom containers |
| **Lambda Cloud** | RTX 6000 Ada/A100 | $0.50-2.00/hr | $20/month credit | High-VRAM models (48GB) |

### Tier 4: Local Hardware (Unlimited)

| Hardware | VRAM | Models Supported | Setup |
|----------|------|------------------|-------|
| **NVIDIA RTX 3060 12GB** | 12 GB | Flux-dev, SDXL, Qwen-Image, Llama-3.1-8B | Docker + ComfyUI |
| **NVIDIA RTX 3090/4090 24GB** | 24 GB | Flux-dev, SD3, Llama-3.1-70B, Hunyuan Video | Docker + ComfyUI |
| **Apple Silicon (M1/M2/M3 Max)** | 32-96 GB unified | Llama.cpp, MLX, DiffusionKit | Native / Docker |
| **AMD ROCm (7900 XTX 24GB)** | 24 GB | ROCm PyTorch, ComfyUI (experimental) | Docker + ROCm |
| **CPU Only (llama.cpp)** | RAM | Any GGUF model (slow) | Native binary |

---

## 🐳 Universal Docker Deployment Strategy

### Base Image Strategy
```dockerfile
# Dockerfile.universal
FROM nvidia/cuda:12.4-runtime-ubuntu22.04 AS cuda-base
FROM ubuntu:22.04 AS cpu-base
FROM ghcr.io/rocm/rocm:6.2-ubuntu22.04 AS rocm-base
FROM cuda-base AS runtime
COPY --from=cpu-base /opt/cpu /opt/cpu
COPY --from=rocm-base /opt/rocm /opt/rocm
ENTRYPOINT ["/entrypoint.sh"]
```

### Entrypoint Auto-Detection
```bash
#!/bin/bash
detect_hardware() {
    if command -v nvidia-smi &>/dev/null; then echo "cuda"; export COMFYUI_ARGS="--cuda"
    elif [[ "$(uname -s)" == "Darwin" && "$(uname -m)" == "arm64" ]]; then echo "metal"; export COMFYUI_ARGS="--metal"
    elif command -v rocm-smi &>/dev/null; then echo "rocm"; export COMFYUI_ARGS="--rocm"
    else echo "cpu"; export COMFYUI_ARGS="--cpu --onnx"; fi
}
HW=$(detect_hardware)
echo "Detected hardware: $HW"
case $HW in
    cuda) exec python -m comfyui.main $COMFYUI_ARGS --port 8188 ;;
    metal) exec python -m comfyui.main $COMFYUI_ARGS --port 8188 ;;
    rocm) exec python -m comfyui.main $COMFYUI_ARGS --port 8188 ;;
    cpu) exec python -m comfyui.main $COMFYUI_ARGS --port 8188 ;;
esac
```

### Docker Compose for All Platforms
```yaml
services:
  gateway:
    build: .
    ports: ["3000:3000", "8188:8188", "11434:11434"]
    volumes: ["./models:/models", "./outputs:/outputs", "./config:/config"]
    environment: [PROVIDER_MODE=auto, HF_TOKEN=${HF_TOKEN}, GEMINI_API_KEY=${GEMINI_API_KEY}]
    deploy:
      resources:
        reservations:
          devices:
            - driver: nvidia
              count: all
              capabilities: [gpu]
    profiles: ["local", "kaggle", "lightning", "runpod", "vast"]
  cloud-burst:
    image: ghcr.io/your-org/cloud-burst:latest
    environment: [KAGGLE_USERNAME=${KAGGLE_USERNAME}, KAGGLE_KEY=${KAGGLE_KEY}, HF_TOKEN=${HF_TOKEN}, REPLICATE_API_TOKEN=${REPLICATE_API_TOKEN}]
    profiles: ["cloud-burst"]
```

---

## 📱 Android Deployment Strategy

### Option 1: Termux + Docker (Rootless) — RECOMMENDED
```bash
pkg install proot-distro docker-cli
proot-distro install ubuntu
proot-distro login ubuntu -- bash -c "
    curl -fsSL https://get.docker.com | sh
    docker run -d --name ai-gateway -p 3000:3000 -p 8188:8188 -v ~/models:/models -v ~/outputs:/outputs ghcr.io/your-org/ai-gateway:latest
"
```

### Option 2: Termux + Python Direct (No Docker)
```bash
pkg install python python-pip rust libjpeg-turbo zlib
pip install --no-cache-dir torch torchvision --index-url https://download.pytorch.org/whl/cpu
pip install comfyui fastapi uvicorn
```

### Option 3: Native APK via WebView Wrapper
```kotlin
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true
        webView.loadUrl("http://10.0.2.2:3000")
        setContentView(webView)
    }
}
```

### Option 4: PWA (Progressive Web App) — EASIEST
- Add `manifest.json` + Service Worker to web app
- Install from Chrome/Edge: "Add to Home Screen"
- Works offline with cached models
- No APK build needed

---

## 🤖 Google AI Studio Prompts for Android Development

### Prompt 1: Complete Termux Docker Setup Script
```
Create a complete, production-ready bash script that:
1. Installs Docker rootless in Termux (Android 7+)
2. Pulls and runs a multi-architecture AI gateway container (supports ARM64)
3. Configures persistent volumes for models/outputs on Android storage
4. Sets up auto-start on Termux boot (via termux:boot)
5. Includes health checks and auto-restart
6. Handles Android storage permissions (SAF)
7. Provides a simple web UI to manage the container
Requirements: Works on Android 7+ (API 24+), No root required, ARM64 compatible, Handles Termux:API for notifications, Includes uninstall/cleanup function, Well-commented for learning
```

### Prompt 2: Android WebView Wrapper App
```
Create a complete Android Studio project (Kotlin) for a WebView wrapper app that:
1. Loads the local AI gateway at http://localhost:3000 (or configurable URL)
2. Handles cleartext HTTP for localhost (Android 9+ network security config)
3. Implements JavaScript bridge for native features: File picker (images, models), Share sheet (generated images), Notification channels (generation complete), Storage access (SAF for model downloads)
4. Supports offline mode with cached PWA assets
5. Handles permission requests gracefully
6. Includes settings screen for: Server URL (local/remote), Theme (light/dark/system), Notification preferences, Cache management
7. Follows Material 3 design, Targets API 24+ (Android 7.0+), Includes ProGuard rules for release
```

### Prompt 3: PWA Manifest & Service Worker
```
Create a complete PWA configuration for the AI gateway web app:
1. manifest.json with: App name, icons (192x192, 512x512, maskable), Display: standalone, orientation: portrait, Shortcuts: Generate, Gallery, Settings, Categories: ["graphics", "creativity", "art"]
2. Service Worker (Workbox) with: Cache-first for static assets, Stale-while-revalidate for API calls, Offline fallback page, Background sync for generation queue, Cache models in IndexedDB (up to 2GB)
3. Install prompt handling, Update notification when new version available
4. Works in Termux browser, Chrome, Firefox, WebView
```

### Prompt 4: Auto-Detection & Provider Selection Library
```
Create a TypeScript library (ESM, zero deps) that:
1. Detects available hardware at runtime: WebGPU support (navigator.gpu), WebGL 2 / WebGL 1, CPU cores, memory (navigator.deviceMemory), Battery status (navigator.getBattery), Network type (navigator.connection)
2. Exposes a unified `AIProvider` interface: textToImage, imageToImage, editImage, chat
3. Implements providers for: Local (WebGPU, WebGL, WASM), Cloud Free (Gemini, Groq, HF Inference, OpenRouter), Cloud GPU (Replicate, RunPod, Vast via REST), Local GPU (ComfyUI via fetch to localhost:8188, Ollama localhost:11434)
4. Smart router: selects best provider based on task type, quality/speed preference, available hardware, free quota remaining, network conditions
5. Includes quota tracking with localStorage persistence, TypeScript types included, JSDoc comments
```

---

## ☁️ Cloud Free GPU Provider Integration Code

### Unified Cloud Provider Interface
```typescript
interface CloudProvider {
  name: string;
  type: 'kaggle' | 'hf-zero' | 'lightning' | 'replicate' | 'runpod' | 'vast' | 'sagemaker';
  freeQuota: { hours: number; reset: 'daily' | 'weekly' | 'monthly' };
  maxVRAM: number;
  startupTimeMs: number;
  reliability: number;
  deploy(config: DeployConfig): Promise<Deployment>;
  getStatus(deploymentId: string): Promise<DeploymentStatus>;
  terminate(deploymentId: string): Promise<void>;
  infer(deploymentId: string, request: InferenceRequest): Promise<InferenceResponse>;
  getRemainingQuota(): Promise<{ hours: number; percent: number }>;
}

class KaggleProvider implements CloudProvider {
  name = 'kaggle'; type = 'kaggle';
  freeQuota = { hours: 30, reset: 'weekly' };
  maxVRAM = 32; startupTimeMs = 60000; reliability = 0.9;
  async deploy(config: DeployConfig): Promise<Deployment> {
    const kernel = await this.kaggle.kernels.push({
      name: `ai-gateway-${Date.now()}`,
      code: this.generateComfyUIKernel(config),
      gpu: 't4-x2', env: { HF_TOKEN: config.hfToken }
    });
    return { id: kernel.id, url: kernel.url, status: 'starting' };
  }
  private generateComfyUIKernel(config: DeployConfig): string { /* ... */ }
}
```

---

## 📋 Implementation Checklist

### Phase 1: Core Gateway (Week 1-2)
- [ ] Universal Docker image (CUDA/CPU/ROCm/Metal)
- [ ] Auto-detection entrypoint
- [ ] Unified REST API (OpenAPI spec)
- [ ] Provider abstraction layer
- [ ] Smart router with quota tracking
- [ ] Health checks & metrics

### Phase 2: Free Cloud Integration (Week 2-3)
- [ ] Kaggle kernel deployer
- [ ] HF ZeroGPU Space deployer
- [ ] Lightning Studio deployer
- [ ] Replicate burst handler
- [ ] SageMaker Lab notebook runner
- [ ] Quota monitoring dashboard

### Phase 3: Local Deployment (Week 3-4)
- [ ] Termux Docker setup script
- [ ] Termux native Python runner
- [ ] Android WebView wrapper app
- [ ] PWA manifest + Service Worker
- [ ] Desktop installers (Windows/macOS/Linux)

### Phase 4: Android App (Week 4-5)
- [ ] Native APK (WebView + JS Bridge)
- [ ] File picker / Share / Notifications
- [ ] Offline PWA mode
- [ ] Termux:Boot auto-start
- [ ] Play Store prep (optional)

### Phase 5: Model Ecosystem (Week 5-6)
- [ ] Model downloader (HF, CivitAI, local)
- [ ] GGUF converter (for llama.cpp)
- [ ] ONNX exporter (for web)
- [ ] LoRA trainer (Kaggle integration)
- [ ] Model versioning & cache

---

## 🔑 Required Free Accounts & Tokens

| Service | Free Tier | Token/Key | Used For |
|---------|-----------|-----------|----------|
| **Google AI Studio** | 1.5M tokens/min | `GEMINI_API_KEY` | Primary text/vision |
| **Groq** | 14.4K req/day | `GROQ_API_KEY` | Fast text |
| **Hugging Face** | 30K req/mo | `HF_TOKEN` | Images, models, ZeroGPU |
| **OpenRouter** | 20-30 RPM | `OPENROUTER_KEY` | Fallback text |
| **Together AI** | $1 credit | `TOGETHER_KEY` | Large models |
| **Replicate** | $10 credit | `REPLICATE_TOKEN` | Burst GPU |
| **Kaggle** | 30h/wk | `KAGGLE_USERNAME` + `KAGGLE_KEY` | Batch GPU |
| **Lightning AI** | 22h/mo | `LIGHTNING_API_KEY` | Persistent dev |
| **SageMaker Lab** | 4h/wk | AWS account | Jupyter GPU |
| **RunPod/Vast** | Spot credit | API keys | Cheap spot GPU |

---

## 📊 Monthly Free Capacity (Zero Budget)

| Resource | Capacity | Notes |
|----------|----------|-------|
| **Text Generation** | ~2M tokens | Gemini + Groq + Together |
| **Image Generation** | ~25,000 | HF Inference (30K) + ZeroGPU + Kaggle |
| **Image Editing** | ~30,000 | Qwen-Image-Edit (HF 30K) + ZeroGPU |
| **Video Generation** | ~500 | Kaggle (LTX/Hunyuan) + ZeroGPU |
| **Training/LoRA** | 30 hrs | Kaggle (2× T4) |
| **Persistent Dev** | 22 hrs | Lightning Studio |
| **Local (if GPU)** | Unlimited | Your hardware |

---

## 🚀 Quick Start Commands

```bash
# 1. Clone & configure
git clone https://github.com/your-org/ai-gateway
cd ai-gateway
cp .env.example .env  # Add your free API keys

# 2. Local GPU (if available)
docker compose --profile local up -d

# 3. No GPU? Use cloud burst
docker compose --profile cloud-burst up -d

# 4. Android Termux
# Run: ./scripts/termux-setup.sh

# 5. Development
docker compose --profile local up gateway --build
# Access: http://localhost:3000
```

---

## 📚 Key Resources & Links

### Free GPU Platforms
- Kaggle: https://www.kaggle.com/code (30h/wk T4×2)
- HF Spaces: https://huggingface.co/spaces (ZeroGPU 45m/d)
- Lightning: https://lightning.ai/studios (22h/mo)
- SageMaker Lab: https://studiolab.sagemaker.aws (4h/wk)
- Replicate: https://replicate.com ($10 credit)
- RunPod: https://runpod.io (spot from $0.17/h)
- Vast.ai: https://vast.ai (spot from $0.12/h)

### Model Sources (All Free)
- Hugging Face: https://huggingface.co/models
- CivitAI: https://civitai.com (SDXL/Flux LoRAs)
- GitHub: ComfyUI, Automatic1111, Fooocus

### Android/Termux
- Termux: https://termux.dev / F-Droid
- Termux:API: https://github.com/termux/termux-api
- proot-distro: Ubuntu in Termux

---

## ⚠️ Known Limitations & Mitigations

| Limitation | Mitigation |
|------------|------------|
| No guaranteed GPU availability | Multi-provider fallback chain |
| Cold starts (30-60s) | Keep warm with periodic pings |
| Free tier rate limits | Quota tracking + auto-throttle |
| No persistent cloud storage | Sync to local / HF datasets |
| Android Termux Docker limited | Native Python fallback |
| Colab unreliable | Don't depend on it |
| Spot instances preemptible | Checkpointing + auto-resume |

---

## 📝 License & Philosophy

```
This is an EXPERIMENTAL PROTOTYPE for RESEARCH & LEARNING.
- Zero budget by design
- Free tiers only (no paid dependencies)
- Open source (MIT/Apache 2.0)
- Community-driven
- Not for production use
- Educational purpose
```

---

**Last Updated**: 2026-12-11  
**Version**: 0.1.0-experimental  
**Maintainer**: Research Phase
package com.example.scripts

import android.content.Context
import com.example.model.GeneratedScript
import com.example.model.ScriptCategory

/**
 * Loads the bundled zero-dependency ESM TypeScript AI Router library source files
 * from `assets/ai-router-src/` so users can read JSDoc-annotated TypeScript modules,
 * copy/share them, and export them to Android SAF storage.
 */
object TypeScriptLibraryAssetLoader {

    private data class TsAssetSpec(
        val id: String,
        val assetPath: String,
        val exportFileName: String,
        val title: String,
        val subtitle: String,
        val category: ScriptCategory,
        val language: String,
        val highlights: List<String>
    )

    private val specs = listOf(
        // -------------------- PWA & Workbox Configuration --------------------
        TsAssetSpec(
            id = "pwa_manifest_json",
            assetPath = "offline_pwa/manifest.json",
            exportFileName = "manifest.json",
            title = "PWA · Web App Manifest (manifest.json)",
            subtitle = "Standalone portrait, 192/512/maskable icons, Generate/Gallery/Settings shortcuts",
            category = ScriptCategory.PWA_CONFIG,
            language = "json",
            highlights = listOf(
                "Configures standalone display, portrait orientation, and categories [\"graphics\", \"creativity\", \"art\"].",
                "Registers 192x192, 512x512, and maskable PNG icons plus Generate, Gallery, and Settings app shortcuts."
            )
        ),
        TsAssetSpec(
            id = "pwa_workbox_sw",
            assetPath = "offline_pwa/sw.js",
            exportFileName = "sw.js",
            title = "PWA · Workbox Service Worker (sw.js)",
            subtitle = "CacheFirst static, SWR API, offline.html fallback, Background Sync queue",
            category = ScriptCategory.PWA_CONFIG,
            language = "javascript",
            highlights = listOf(
                "Uses Workbox CacheFirst for static assets, StaleWhileRevalidate for /api/* & /v1/*, and offline.html fallback.",
                "Queues failed POST /api/generate calls with BackgroundSyncPlugin (24h retention) + air-gapped native SW fallback."
            )
        ),
        TsAssetSpec(
            id = "pwa_model_cache_idb",
            assetPath = "offline_pwa/model-cache-idb.js",
            exportFileName = "model-cache-idb.js",
            title = "PWA · 2 GB IndexedDB Model Cache",
            subtitle = "LRU-evicted model blob store (up to 2 GB), persistent storage & offline queue",
            category = ScriptCategory.PWA_CONFIG,
            language = "javascript",
            highlights = listOf(
                "Caches AI model blobs in IndexedDB up to 2 GB with automatic least-recently-used eviction.",
                "Requests navigator.storage.persist() and backs the offline Gallery and Background Sync queue fallback."
            )
        ),
        TsAssetSpec(
            id = "pwa_lifecycle_client",
            assetPath = "offline_pwa/pwa-client.js",
            exportFileName = "pwa-client.js",
            title = "PWA · Install Prompt & Update Client",
            subtitle = "beforeinstallprompt handler, SW update notification & cross-browser sync",
            category = ScriptCategory.PWA_CONFIG,
            language = "javascript",
            highlights = listOf(
                "Captures beforeinstallprompt for Chrome/Termux browsers and provides contextual Add-to-Home-Screen hints for Firefox/WebView.",
                "Detects waiting Service Worker updates and sends SKIP_WAITING for seamless zero-broken-state reloads."
            )
        ),
        TsAssetSpec(
            id = "pwa_offline_fallback",
            assetPath = "offline_pwa/offline.html",
            exportFileName = "offline.html",
            title = "PWA · Offline Fallback Page (offline.html)",
            subtitle = "Precached offline shell when local AI gateway or network is unreachable",
            category = ScriptCategory.PWA_CONFIG,
            language = "html",
            highlights = listOf(
                "Served automatically by Workbox Navigation catch handler when requests fail offline.",
                "Offers direct retry and one-tap return to cached Generate, Gallery, and 2 GB model cache tools."
            )
        ),
        // -------------------- Zero-Dep ESM TypeScript AI Router --------------------
        TsAssetSpec(
            id = "ts_router_index",
            assetPath = "ai-router-src/index.ts",
            exportFileName = "ai-router-index.ts",
            title = "TS · Entry & Factory (index.ts)",
            subtitle = "Zero-dep ESM barrel exports & createDefaultAIRouter()",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Exports hardware detection, QuotaTracker, SmartAIRouter, and all 12 built-in providers.",
                "Factory wires Local GPU (ComfyUI/Ollama), Cloud Free, Cloud GPU, and Local WebGPU/WebGL/WASM."
            )
        ),
        TsAssetSpec(
            id = "ts_router_types",
            assetPath = "ai-router-src/types.ts",
            exportFileName = "ai-router-types.ts",
            title = "TS · AIProvider & Types (types.ts)",
            subtitle = "Unified textToImage, imageToImage, editImage, chat interfaces",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Defines HardwareProfile, AIProvider, QuotaStatus, RouterDecision, and request/result contracts.",
                "Fully documented with JSDoc comments and strict TypeScript types."
            )
        ),
        TsAssetSpec(
            id = "ts_router_hardware",
            assetPath = "ai-router-src/hardware.ts",
            exportFileName = "ai-router-hardware.ts",
            title = "TS · Hardware Detector (hardware.ts)",
            subtitle = "Detects WebGPU, WebGL 2/1, CPU cores, deviceMemory, Battery & Network",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Probes navigator.gpu, WebGL2/1 renderer, hardwareConcurrency, deviceMemory, getBattery(), and navigator.connection.",
                "Safe fallbacks across browsers, Android WebViews, and non-DOM ESM runtimes."
            )
        ),
        TsAssetSpec(
            id = "ts_router_quota",
            assetPath = "ai-router-src/quota.ts",
            exportFileName = "ai-router-quota.ts",
            title = "TS · Quota Tracker (quota.ts)",
            subtitle = "UTC daily quota windows persisted in localStorage",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Persists only numeric usage counts and UTC window dates in localStorage (never API keys).",
                "Automatically resets free-tier daily budgets when the UTC calendar day rolls over."
            )
        ),
        TsAssetSpec(
            id = "ts_router_core",
            assetPath = "ai-router-src/router.ts",
            exportFileName = "ai-router-router.ts",
            title = "TS · SmartAIRouter (router.ts)",
            subtitle = "Hardware, battery, network, quota & quality/speed scoring + fallback",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Scores candidates transparently across quality, speed, free quota, battery level, and network type.",
                "Executes with automatic fallback to next-best provider and updates QuotaTracker on success."
            )
        ),
        TsAssetSpec(
            id = "ts_providers_local",
            assetPath = "ai-router-src/providers/local.ts",
            exportFileName = "ai-router-providers-local.ts",
            title = "TS · Local Providers (WebGPU/WebGL/WASM)",
            subtitle = "Zero-network browser GPU shaders & embedded WASM kernel",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "WebGPUProvider, WebGLProvider (GLSL fragment shader), and WasmProvider (embedded valid WASM bytes).",
                "Guarantees 100% offline fallback across textToImage, imageToImage, editImage, and chat."
            )
        ),
        TsAssetSpec(
            id = "ts_providers_cloud_free",
            assetPath = "ai-router-src/providers/cloudFree.ts",
            exportFileName = "ai-router-providers-cloud-free.ts",
            title = "TS · Cloud Free (Gemini/Groq/HF/OpenRouter)",
            subtitle = "Zero-dependency fetch() REST clients with in-memory runtime keys",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Supports Gemini, Groq, Hugging Face Inference, and OpenRouter free-tier endpoints.",
                "API keys are passed strictly at runtime in memory — never hardcoded."
            )
        ),
        TsAssetSpec(
            id = "ts_providers_cloud_gpu",
            assetPath = "ai-router-src/providers/cloudGpu.ts",
            exportFileName = "ai-router-providers-cloud-gpu.ts",
            title = "TS · Cloud GPU (Replicate/RunPod/Vast)",
            subtitle = "Serverless & worker REST clients with prediction polling",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "Replicate async prediction polling, RunPod /runsync, and HTTPS-verified Vast.ai workers.",
                "Unified textToImage, imageToImage, editImage, and chat interface."
            )
        ),
        TsAssetSpec(
            id = "ts_providers_local_gpu",
            assetPath = "ai-router-src/providers/localGpu.ts",
            exportFileName = "ai-router-providers-local-gpu.ts",
            title = "TS · Local GPU (ComfyUI :8188 & Ollama :11434)",
            subtitle = "Live localhost REST workflow queueing & local LLM chat",
            category = ScriptCategory.TS_LIBRARY,
            language = "typescript",
            highlights = listOf(
                "ComfyUIProvider probes /system_stats, queues /prompt workflows, polls /history, and downloads /view PNGs.",
                "OllamaProvider probes /api/tags and runs local /api/chat completions."
            )
        )
    )

    fun loadAll(context: Context): List<GeneratedScript> {
        return specs.mapNotNull { spec ->
            val content = runCatching {
                context.assets.open(spec.assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: return@mapNotNull null

            GeneratedScript(
                id = spec.id,
                fileName = spec.exportFileName,
                title = spec.title,
                subtitle = spec.subtitle,
                category = spec.category,
                language = spec.language,
                learningHighlights = spec.highlights,
                content = content,
                termuxRunCommand = "ls -la \"\$HOME/storage/shared/TermuxDock/scripts/${spec.exportFileName}\""
            )
        }
    }
}

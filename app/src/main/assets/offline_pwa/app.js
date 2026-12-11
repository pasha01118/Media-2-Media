(function () {
  const logEl = document.getElementById('bridge-log');
  const hwEl = document.getElementById('hw-output');
  const routerEl = document.getElementById('router-output');
  const urlEl = document.getElementById('target-url');
  const badgeEl = document.getElementById('conn-badge');
  const previewEl = document.getElementById('img-preview');

  const params = new URLSearchParams(window.location.search);
  const targetUrl = params.get('target') || 'http://localhost:3000';
  const reason = params.get('reason') || '';
  urlEl.textContent = targetUrl;

  if (reason) {
    document.getElementById('status-msg').textContent =
      'Gateway offline (' + reason + '). Cached PWA + TypeScript Smart AI Router active.';
  }

  function appendLog(title, payload) {
    const line = '[' + new Date().toLocaleTimeString() + '] ' + title + '\n' +
      (typeof payload === 'string' ? payload : JSON.stringify(payload, null, 2));
    logEl.textContent = line;
  }

  // Initialize zero-dependency AI Router + localStorage QuotaTracker
  const aiLib = window.TermuxDockAIRouter;
  const router = aiLib ? aiLib.createDefaultAIRouter() : null;

  async function refreshHardware() {
    if (!aiLib) {
      hwEl.textContent = 'AI Router runtime not loaded.';
      return;
    }
    const hw = await aiLib.detectHardware();
    hwEl.textContent = JSON.stringify({
      webgpu: hw.webgpu,
      webgl: hw.webgl,
      wasmSupported: hw.wasmSupported,
      cpuCores: hw.cpuCores,
      deviceMemoryGb: hw.deviceMemoryGb,
      battery: hw.battery,
      network: hw.network,
    }, null, 2);
  }

  refreshHardware();

  document.getElementById('btn-detect-hw').addEventListener('click', refreshHardware);

  document.getElementById('btn-reset-quota').addEventListener('click', function () {
    if (!router) return;
    router.quota.resetAll();
    routerEl.textContent = 'All localStorage daily quotas reset.\n' + JSON.stringify(router.quota.getAllStatuses(), null, 2);
  });

  document.getElementById('btn-show-quotas').addEventListener('click', function () {
    if (!router) return;
    routerEl.textContent = JSON.stringify(router.quota.getAllStatuses(), null, 2);
  });

  document.getElementById('btn-route-run').addEventListener('click', async function () {
    if (!router) return;
    const task = document.getElementById('sel-task').value;
    const preference = document.getElementById('sel-pref').value;
    routerEl.textContent = 'Evaluating hardware, localhost GPUs, network & quotas for ' + task + '...';
    try {
      const { result, decision } = await router.executeDemo(
        task,
        'ARM64 cyberpunk neon server rack schematic',
        { preference }
      );
      if (result && result.imageUrl) {
        previewEl.src = result.imageUrl;
        previewEl.style.display = 'block';
      }
      const summary = {
        selectedProvider: decision.selectedProvider ? decision.selectedProvider.name : null,
        latencyMs: result.latencyMs,
        textOutput: result.text || undefined,
        topCandidates: decision.rankedCandidates.slice(0, 6).map(function (c) {
          return {
            id: c.providerId,
            available: c.available,
            score: c.score,
            quotaRemaining: c.quotaRemaining < 0 ? 'unlimited' : c.quotaRemaining,
            reason: c.reasons[0] || c.availabilityReason,
          };
        }),
      };
      routerEl.textContent = JSON.stringify(summary, null, 2);
    } catch (err) {
      routerEl.textContent = 'Routing error: ' + String(err);
    }
  });

  // Callback registry invoked by native AndroidBridge via window.__onAndroidBridgeResult
  const callbacks = {};
  window.__onAndroidBridgeResult = function (callbackId, payload) {
    const fn = callbacks[callbackId];
    if (fn) {
      delete callbacks[callbackId];
      fn(payload);
    } else {
      appendLog('Bridge Event (' + callbackId + ')', payload);
    }
  };

  function makeCallbackId(prefix) {
    return prefix + '_' + Date.now() + '_' + Math.floor(Math.random() * 10000);
  }

  function hasBridge() {
    if (typeof window.AndroidBridge === 'undefined') {
      appendLog('Bridge Unavailable', 'window.AndroidBridge is not attached in this browser context.');
      return false;
    }
    return true;
  }

  if (typeof window.AndroidBridge !== 'undefined') {
    badgeEl.textContent = 'PWA + BRIDGE + ROUTER';
    badgeEl.classList.add('ok');
  }

  document.getElementById('btn-retry').addEventListener('click', function () {
    if (hasBridge() && typeof window.AndroidBridge.reloadConfiguredServer === 'function') {
      window.AndroidBridge.reloadConfiguredServer();
    } else {
      window.location.href = targetUrl;
    }
  });

  document.getElementById('btn-caps').addEventListener('click', function () {
    if (!hasBridge()) return;
    try {
      const caps = JSON.parse(window.AndroidBridge.getBridgeCapabilities());
      appendLog('Native Bridge Capabilities', caps);
    } catch (e) {
      appendLog('Capabilities Error', String(e));
    }
  });

  document.getElementById('btn-pick-image').addEventListener('click', function () {
    if (!hasBridge()) return;
    const cbId = makeCallbackId('img');
    callbacks[cbId] = function (res) {
      appendLog('Image Selected', {
        name: res.name,
        mimeType: res.mimeType,
        sizeBytes: res.sizeBytes,
        hasPreview: Boolean(res.dataUrl),
      });
      if (res.dataUrl) {
        previewEl.src = res.dataUrl;
        previewEl.style.display = 'block';
      }
    };
    window.AndroidBridge.pickImage(cbId);
  });

  document.getElementById('btn-pick-model').addEventListener('click', function () {
    if (!hasBridge()) return;
    const cbId = makeCallbackId('model');
    callbacks[cbId] = function (res) {
      appendLog('Model File Selected (SAF)', res);
    };
    window.AndroidBridge.pickModelFile(cbId);
  });

  document.getElementById('btn-share-img').addEventListener('click', function () {
    if (!hasBridge()) return;
    let dataUrl = previewEl.src && previewEl.src.startsWith('data:image/') ? previewEl.src : '';
    if (!dataUrl) {
      const canvas = document.createElement('canvas');
      canvas.width = 512;
      canvas.height = 320;
      const ctx = canvas.getContext('2d');
      const grad = ctx.createLinearGradient(0, 0, 512, 320);
      grad.addColorStop(0, '#0B0F14');
      grad.addColorStop(1, '#083344');
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, 512, 320);
      ctx.strokeStyle = '#22D3EE';
      ctx.lineWidth = 4;
      ctx.strokeRect(20, 20, 472, 280);
      ctx.fillStyle = '#34D399';
      ctx.font = 'bold 24px monospace';
      ctx.fillText('TERMUXDOCK AI ROUTER', 48, 130);
      ctx.fillStyle = '#A5F3FC';
      ctx.font = '15px monospace';
      ctx.fillText('Generated Artifact · ' + new Date().toISOString(), 48, 174);
      dataUrl = canvas.toDataURL('image/png');
      previewEl.src = dataUrl;
      previewEl.style.display = 'block';
    }
    const result = window.AndroidBridge.shareGeneratedImage(
      dataUrl,
      'ai_router_output.png',
      'Generated via TermuxDock AI Router'
    );
    appendLog('Share Sheet Result', result);
  });

  document.getElementById('btn-notify').addEventListener('click', function () {
    if (!hasBridge()) return;
    const result = window.AndroidBridge.notifyGenerationComplete(
      'AI Generation Complete',
      'Smart AI Router output is ready to inspect or share.'
    );
    appendLog('Notification Channel Dispatch', result);
  });

  document.getElementById('btn-saf-dir').addEventListener('click', function () {
    if (!hasBridge()) return;
    const cbId = makeCallbackId('saf');
    callbacks[cbId] = function (res) {
      appendLog('SAF Storage Linked', res);
    };
    window.AndroidBridge.requestSafStorage(cbId);
  });
})();

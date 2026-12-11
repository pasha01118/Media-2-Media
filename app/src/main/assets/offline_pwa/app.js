(function () {
  'use strict';

  const logEl = document.getElementById('bridge-log');
  const hwEl = document.getElementById('hw-output');
  const routerEl = document.getElementById('router-output');
  const urlEl = document.getElementById('target-url');
  const badgeEl = document.getElementById('conn-badge');
  const swStatusEl = document.getElementById('sw-status-line');
  const netPillEl = document.getElementById('net-pill');
  const previewEl = document.getElementById('img-preview');
  const promptInput = document.getElementById('prompt-input');

  const installBanner = document.getElementById('install-banner');
  const installHintEl = document.getElementById('install-hint');
  const updateBanner = document.getElementById('update-banner');

  const queueCountBadge = document.getElementById('queue-count-badge');
  const queueListEl = document.getElementById('queue-list');
  const galleryCountBadge = document.getElementById('gallery-count-badge');
  const galleryGridEl = document.getElementById('gallery-grid');

  const modelUsageBadge = document.getElementById('model-usage-badge');
  const modelProgressFill = document.getElementById('model-progress-fill');
  const modelStatText = document.getElementById('model-stat-text');
  const browserQuotaText = document.getElementById('browser-quota-text');
  const modelListEl = document.getElementById('model-list');

  const dockerDaemonBadge = document.getElementById('docker-daemon-badge');
  const dockerDaemonMeta = document.getElementById('docker-daemon-meta');
  const dockerKpiRunning = document.getElementById('docker-kpi-running');
  const dockerKpiHealthy = document.getElementById('docker-kpi-healthy');
  const dockerKpiCpu = document.getElementById('docker-kpi-cpu');
  const dockerKpiMem = document.getElementById('docker-kpi-mem');
  const dockerListEl = document.getElementById('docker-container-list');
  const dockerAutoPollBtn = document.getElementById('btn-docker-autopoll');

  const params = new URLSearchParams(window.location.search);
  const targetUrl = params.get('target') || 'http://localhost:3000';
  const reason = params.get('reason') || '';
  urlEl.textContent = targetUrl;

  if (reason) {
    document.getElementById('status-msg').textContent =
      'Gateway offline (' + reason + '). Workbox PWA + Smart AI Router active.';
  }

  function appendLog(title, payload) {
    const line =
      '[' +
      new Date().toLocaleTimeString() +
      '] ' +
      title +
      '\n' +
      (typeof payload === 'string' ? payload : JSON.stringify(payload, null, 2));
    logEl.textContent = line;
  }

  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return '0 B';
    const units = ['B', 'KB', 'MB', 'GB'];
    let idx = 0;
    let val = bytes;
    while (val >= 1024 && idx < units.length - 1) {
      val /= 1024;
      idx++;
    }
    return val.toFixed(idx >= 2 ? 1 : 0) + ' ' + units[idx];
  }

  // -------------------- Shortcut Tab Routing (Generate / Gallery / Settings) --------------------
  const validTabs = ['generate', 'gallery', 'settings'];
  let hwLoadedOnce = false;

  function activateTab(tabName) {
    const chosen = validTabs.includes(tabName) ? tabName : 'generate';
    validTabs.forEach(function (name) {
      const btn = document.getElementById('tab-' + name);
      const panel = document.getElementById('panel-' + name);
      if (btn) btn.classList.toggle('active', name === chosen);
      if (panel) panel.classList.toggle('hidden', name !== chosen);
    });
    if (chosen === 'gallery') refreshGallery();
    if (chosen === 'settings') {
      refreshModelCacheUi();
      if (!hwLoadedOnce) {
        hwLoadedOnce = true;
        refreshHardware();
      }
    }
  }

  document.querySelectorAll('.tab-btn').forEach(function (btn) {
    btn.addEventListener('click', function () {
      const tab = btn.getAttribute('data-tab') || 'generate';
      activateTab(tab);
      try {
        window.history.replaceState(null, '', '?shortcut=' + tab + '#' + tab);
      } catch {}
    });
  });

  const initialShortcut =
    params.get('shortcut') || (window.location.hash ? window.location.hash.replace('#', '') : 'generate');

  window.addEventListener('hashchange', function () {
    const hashTab = window.location.hash.replace('#', '');
    if (validTabs.includes(hashTab)) activateTab(hashTab);
  });

  document.getElementById('btn-goto-generate').addEventListener('click', function () {
    activateTab('generate');
  });

  // -------------------- PWA Lifecycle (Workbox SW, Install Prompt, Update Banner) --------------------
  function updateNetworkIndicator(isOnline) {
    netPillEl.textContent = isOnline ? 'ONLINE' : 'OFFLINE';
    netPillEl.className = isOnline ? 'badge ok' : 'badge';
  }
  updateNetworkIndicator(navigator.onLine !== false);

  const pwaApi = window.TermuxDockPwaClient;
  const pwaClient = pwaApi
    ? new pwaApi.PwaLifecycleController({
        onSwStatus: function (state, msg) {
          swStatusEl.textContent = msg;
          if (state === 'ACTIVE') {
            badgeEl.textContent =
              typeof window.AndroidBridge !== 'undefined' ? 'SW + BRIDGE' : 'WORKBOX ACTIVE';
            badgeEl.classList.add('ok');
          } else if (state === 'FILE_MODE') {
            badgeEl.textContent = 'ASSET FALLBACK';
          }
        },
        onInstallAvailable: function (available) {
          installBanner.classList.toggle('hidden', !available);
        },
        onInstalled: function () {
          installBanner.classList.add('hidden');
          swStatusEl.textContent = 'Installed in standalone portrait mode.';
        },
        onUpdateAvailable: function () {
          updateBanner.classList.remove('hidden');
        },
        onConnectivityChanged: function (online) {
          updateNetworkIndicator(online);
          if (online) {
            replayQueuedJobs(true);
          }
        },
        onSwMessage: function (data) {
          if (data && data.type === 'GENERATION_QUEUE_REPLAYED') {
            refreshQueueUi();
            routerEl.textContent =
              'Background Sync replayed ' +
              data.replayedCount +
              ' queued generation job(s) via Service Worker.';
          }
        },
      })
    : null;

  if (pwaClient) {
    pwaClient.registerServiceWorker('./sw.js');
    // Show subtle contextual install hint in Firefox/Termux browsers when not standalone
    if (!pwaClient.isStandalone && window.location.protocol.startsWith('http')) {
      const ua = navigator.userAgent || '';
      if (/Firefox/i.test(ua)) {
        installHintEl.textContent =
          'Firefox detected: open the browser menu and select "Install" or "Add to Home screen".';
        installBanner.classList.remove('hidden');
      }
    }
  }

  document.getElementById('btn-install-app').addEventListener('click', async function () {
    if (!pwaClient) return;
    const outcome = await pwaClient.promptInstall();
    installHintEl.textContent = outcome.message;
  });

  document.getElementById('btn-dismiss-install').addEventListener('click', function () {
    installBanner.classList.add('hidden');
  });

  document.getElementById('btn-apply-update').addEventListener('click', function () {
    if (pwaClient) pwaClient.applyUpdate();
  });

  document.getElementById('btn-dismiss-update').addEventListener('click', function () {
    updateBanner.classList.add('hidden');
  });

  document.getElementById('btn-check-update').addEventListener('click', async function () {
    if (!pwaClient) return;
    const found = await pwaClient.checkForUpdates();
    swStatusEl.textContent = found
      ? 'Update ready — tap "Update Now" in the banner above.'
      : 'Service Worker is up to date (' + new Date().toLocaleTimeString() + ').';
  });

  document.getElementById('btn-open-offline-page').addEventListener('click', function () {
    window.location.href = './offline.html';
  });

  // -------------------- IndexedDB 2 GB Model Cache, Queue & Gallery --------------------
  const modelDb = window.TermuxDockModelCache;

  async function refreshModelCacheUi() {
    if (!modelDb) return;
    try {
      const stats = await modelDb.getModelCacheStats();
      modelUsageBadge.textContent = formatBytes(stats.usedBytes) + ' / 2 GB';
      modelProgressFill.style.width = Math.max(stats.percentUsed, stats.modelCount > 0 ? 2 : 0) + '%';
      modelStatText.textContent =
        stats.modelCount + ' model(s) cached · ' + stats.percentUsed + '% of 2 GB budget';
      if (stats.browserQuotaBytes) {
        browserQuotaText.textContent =
          'Browser quota: ' +
          formatBytes(stats.browserUsageBytes || 0) +
          ' / ' +
          formatBytes(stats.browserQuotaBytes);
      } else {
        browserQuotaText.textContent = 'Browser quota estimate unavailable';
      }

      modelListEl.textContent = '';
      if (stats.models.length === 0) {
        const emptyRow = document.createElement('div');
        emptyRow.className = 'list-row';
        const sub = document.createElement('span');
        sub.className = 'list-row-sub';
        sub.textContent = 'No models cached in IndexedDB yet. Tap "Cache 4 MB Test Model" to verify 2 GB LRU storage.';
        emptyRow.appendChild(sub);
        modelListEl.appendChild(emptyRow);
        return;
      }

      stats.models.forEach(function (model) {
        const row = document.createElement('div');
        row.className = 'list-row';

        const meta = document.createElement('div');
        meta.className = 'list-row-meta';
        const title = document.createElement('div');
        title.className = 'list-row-title';
        title.textContent = model.name;
        const sub = document.createElement('div');
        sub.className = 'list-row-sub';
        sub.textContent =
          formatBytes(model.sizeBytes) + ' · ' + model.mimeType + ' · Cached ' + new Date(model.cachedAt).toLocaleTimeString();
        meta.appendChild(title);
        meta.appendChild(sub);

        const delBtn = document.createElement('button');
        delBtn.className = 'danger';
        delBtn.textContent = 'Remove';
        delBtn.addEventListener('click', async function () {
          await modelDb.deleteCachedModel(model.id);
          refreshModelCacheUi();
        });

        row.appendChild(meta);
        row.appendChild(delBtn);
        modelListEl.appendChild(row);
      });
    } catch (err) {
      modelStatText.textContent = 'IndexedDB error: ' + String(err);
    }
  }

  document.getElementById('btn-cache-sample-model').addEventListener('click', async function () {
    if (!modelDb) return;
    try {
      const sampleBytes = new Uint8Array(4 * 1024 * 1024); // 4 MB synthetic GGUF/ONNX shard
      sampleBytes[0] = 0x47; // G
      sampleBytes[1] = 0x47; // G
      sampleBytes[2] = 0x55; // U
      sampleBytes[3] = 0x46; // F
      const id = 'model_shard_' + Date.now();
      await modelDb.cacheModel(
        id,
        'sdxl-turbo-q4-shard-' + String(Date.now()).slice(-4) + '.gguf',
        sampleBytes.buffer,
        'application/octet-stream'
      );
      await refreshModelCacheUi();
    } catch (err) {
      modelStatText.textContent = 'Cache write failed: ' + String(err);
    }
  });

  document.getElementById('btn-request-persist').addEventListener('click', async function () {
    if (!modelDb) return;
    const granted = await modelDb.requestPersistentStorage();
    browserQuotaText.textContent = granted
      ? 'Persistent storage GRANTED by browser'
      : 'Persistent storage controlled by browser policy';
  });

  document.getElementById('btn-clear-models').addEventListener('click', async function () {
    if (!modelDb) return;
    await modelDb.clearModelCache();
    refreshModelCacheUi();
  });

  // -------------------- Background Sync Generation Queue --------------------
  async function refreshQueueUi() {
    if (!modelDb) return;
    try {
      const jobs = await modelDb.listQueuedJobs();
      queueCountBadge.textContent = jobs.length + ' QUEUED';
      queueListEl.textContent = '';

      if (jobs.length === 0) {
        const emptyRow = document.createElement('div');
        emptyRow.className = 'list-row';
        const sub = document.createElement('span');
        sub.className = 'list-row-sub';
        sub.textContent = 'Queue empty. Use "Queue Background Sync" to test offline job queuing and replay.';
        emptyRow.appendChild(sub);
        queueListEl.appendChild(emptyRow);
        return;
      }

      jobs.forEach(function (job) {
        const row = document.createElement('div');
        row.className = 'list-row';

        const meta = document.createElement('div');
        meta.className = 'list-row-meta';
        const title = document.createElement('div');
        title.className = 'list-row-title';
        title.textContent = '[' + job.task + '] ' + job.prompt;
        const sub = document.createElement('div');
        sub.className = 'list-row-sub';
        sub.textContent =
          'Mode: ' + job.preference + ' · Queued ' + new Date(job.createdAt).toLocaleTimeString();
        meta.appendChild(title);
        meta.appendChild(sub);

        const rmBtn = document.createElement('button');
        rmBtn.textContent = 'Cancel';
        rmBtn.addEventListener('click', async function () {
          await modelDb.removeQueuedJob(job.id);
          refreshQueueUi();
        });

        row.appendChild(meta);
        row.appendChild(rmBtn);
        queueListEl.appendChild(row);
      });
    } catch {}
  }

  async function replayQueuedJobs(silent) {
    if (!modelDb) return;
    if (pwaClient) {
      await pwaClient.requestBackgroundSync();
    }
    const jobs = await modelDb.listQueuedJobs();
    if (jobs.length === 0) {
      if (!silent) routerEl.textContent = 'No queued generation jobs pending.';
      return;
    }

    let replayed = 0;
    const isHttp = window.location.protocol.startsWith('http');
    for (const job of jobs) {
      try {
        if (isHttp) {
          const res = await fetch('/api/generate', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(job),
          });
          if (res.ok) {
            await modelDb.removeQueuedJob(job.id);
            replayed++;
          }
        } else if (router) {
          await router.executeDemo(job.task, job.prompt, { preference: job.preference });
          await modelDb.removeQueuedJob(job.id);
          replayed++;
        }
      } catch {
        // Keep in IndexedDB until connectivity resumes
      }
    }
    await refreshQueueUi();
    if (!silent || replayed > 0) {
      routerEl.textContent =
        'Replayed ' + replayed + ' of ' + jobs.length + ' queued generation job(s).';
    }
  }

  document.getElementById('btn-enqueue-job').addEventListener('click', async function () {
    if (!modelDb) return;
    const task = document.getElementById('sel-task').value;
    const preference = document.getElementById('sel-pref').value;
    const prompt = (promptInput.value || 'ARM64 cyberpunk server schematic').trim();

    const record = await modelDb.enqueueGenerationJob({
      endpoint: '/api/generate',
      task,
      prompt,
      preference,
    });
    const syncMode = pwaClient ? await pwaClient.requestBackgroundSync() : 'manual';
    await refreshQueueUi();
    routerEl.textContent = JSON.stringify(
      {
        queuedJobId: record.id,
        syncTrigger: syncMode,
        note: 'Job persisted in IndexedDB and registered for Workbox Background Sync replay.',
      },
      null,
      2
    );
  });

  document.getElementById('btn-flush-queue').addEventListener('click', function () {
    replayQueuedJobs(false);
  });

  document.getElementById('btn-probe-api').addEventListener('click', async function () {
    if (!window.location.protocol.startsWith('http')) {
      routerEl.textContent = 'Open PWA over http://127.0.0.1 to test Workbox StaleWhileRevalidate /api/status caching.';
      return;
    }
    try {
      const res = await fetch('/api/status');
      const data = await res.json();
      routerEl.textContent =
        'GET /api/status (Workbox Stale-While-Revalidate):\n' + JSON.stringify(data, null, 2);
    } catch (err) {
      routerEl.textContent = 'API probe failed (served offline or stopped): ' + String(err);
    }
  });

  // -------------------- Offline Gallery --------------------
  async function refreshGallery() {
    if (!modelDb) return;
    try {
      const items = await modelDb.listGalleryItems();
      galleryCountBadge.textContent = items.length + ' ITEMS';
      galleryGridEl.textContent = '';

      if (items.length === 0) {
        const empty = document.createElement('p');
        empty.textContent = 'No generated images saved yet. Run "Route & Generate" in the Generate tab.';
        galleryGridEl.appendChild(empty);
        return;
      }

      items.forEach(function (item) {
        const card = document.createElement('div');
        card.className = 'gallery-card';
        if (item.imageUrl && item.imageUrl.startsWith('data:image/')) {
          const img = document.createElement('img');
          img.src = item.imageUrl;
          img.alt = item.prompt || 'Generated image';
          card.appendChild(img);
        }
        const cap = document.createElement('div');
        cap.className = 'gallery-caption';
        cap.textContent = (item.providerId || 'local') + ' · ' + (item.prompt || 'Untitled');
        card.appendChild(cap);
        galleryGridEl.appendChild(card);
      });
    } catch {}
  }

  document.getElementById('btn-clear-gallery').addEventListener('click', async function () {
    if (!modelDb) return;
    await modelDb.clearGallery();
    refreshGallery();
  });

  // -------------------- Zero-Dependency TypeScript AI Router --------------------
  const aiLib = window.TermuxDockAIRouter;
  const router = aiLib ? aiLib.createDefaultAIRouter() : null;

  async function refreshHardware() {
    if (!aiLib) {
      hwEl.textContent = 'AI Router runtime not loaded.';
      return;
    }
    const hw = await aiLib.detectHardware();
    hwEl.textContent = JSON.stringify(
      {
        webgpu: hw.webgpu,
        webgl: hw.webgl,
        wasmSupported: hw.wasmSupported,
        cpuCores: hw.cpuCores,
        deviceMemoryGb: hw.deviceMemoryGb,
        battery: hw.battery,
        network: hw.network,
      },
      null,
      2
    );
  }

  hwEl.textContent = 'Tap "Detect Hardware" to probe WebGPU, WebGL 2/1, CPU cores, memory, battery & network.';

  // -------------------- Local Rootless Docker Container Monitor (:2375) --------------------
  let dockerAutoPollEnabled = true;
  let dockerPollTimer = null;
  // Preserves expanded log drawer state & latest log payload across 10s container auto-polls
  const dockerLogStates = {};

  function getLogState(containerId) {
    if (!dockerLogStates[containerId]) {
      dockerLogStates[containerId] = {
        open: false,
        loading: false,
        stream: 'all',
        tail: 100,
        lines: [],
        rawText: '',
        error: null,
        fetchedAt: null,
      };
    }
    return dockerLogStates[containerId];
  }

  function demuxDockerBufferInJs(arrayBuffer, defaultStream) {
    const bytes = new Uint8Array(arrayBuffer);
    if (bytes.length === 0) return [];
    const decoder = new TextDecoder('utf-8');
    const stripAnsi = function (s) {
      return s.replace(/\u001b\[[;?0-9]*[A-Za-z]/g, '').replace(/\r$/, '');
    };

    const looksMux =
      bytes.length >= 8 &&
      bytes[0] <= 2 &&
      bytes[1] === 0 &&
      bytes[2] === 0 &&
      bytes[3] === 0;

    if (looksMux) {
      const view = new DataView(arrayBuffer);
      const out = [];
      let offset = 0;
      while (offset + 8 <= bytes.length) {
        const stByte = bytes[offset];
        if (stByte > 2 || bytes[offset + 1] !== 0 || bytes[offset + 2] !== 0 || bytes[offset + 3] !== 0) {
          break;
        }
        const len = view.getUint32(offset + 4, false);
        offset += 8;
        const avail = Math.min(len, bytes.length - offset);
        if (avail > 0) {
          const text = decoder.decode(bytes.subarray(offset, offset + avail));
          const stName = stByte === 2 ? 'stderr' : 'stdout';
          text.split('\n').forEach(function (ln) {
            const clean = stripAnsi(ln);
            if (clean) out.push({ stream: stName, text: clean });
          });
        }
        offset += avail;
      }
      if (out.length > 0) return out;
    }

    return decoder
      .decode(bytes)
      .split('\n')
      .map(function (ln) { return stripAnsi(ln); })
      .filter(Boolean)
      .map(function (ln) { return { stream: defaultStream, text: ln }; });
  }

  function renderLogBoxContents(logBox, metaEl, state) {
    logBox.textContent = '';
    if (state.loading) {
      metaEl.textContent = 'Fetching stdout/stderr logs from :2375...';
      const loadingDiv = document.createElement('div');
      loadingDiv.className = 'list-row-sub';
      loadingDiv.textContent = 'Loading container logs...';
      logBox.appendChild(loadingDiv);
      return;
    }
    if (state.error) {
      metaEl.textContent = 'Log fetch failed';
      const errDiv = document.createElement('div');
      errDiv.className = 'docker-log-text stderr';
      errDiv.textContent = state.error;
      logBox.appendChild(errDiv);
      return;
    }
    const ts = state.fetchedAt ? ' · Updated ' + new Date(state.fetchedAt).toLocaleTimeString() : '';
    metaEl.textContent =
      state.lines.length +
      ' line(s) · stream=' +
      state.stream +
      ' · tail=' +
      state.tail +
      ts;

    if (state.lines.length === 0) {
      const emptyDiv = document.createElement('div');
      emptyDiv.className = 'list-row-sub';
      emptyDiv.textContent = 'No log lines recorded for this stream filter yet.';
      logBox.appendChild(emptyDiv);
      return;
    }

    state.lines.forEach(function (entry) {
      const st = entry.stream === 'stderr' ? 'stderr' : 'stdout';
      const row = document.createElement('div');
      row.className = 'docker-log-line';

      const tag = document.createElement('span');
      tag.className = 'docker-log-tag ' + st;
      tag.textContent = st === 'stderr' ? 'ERR' : 'OUT';

      const txt = document.createElement('span');
      txt.className = 'docker-log-text ' + st;
      txt.textContent = entry.text || '';

      row.appendChild(tag);
      row.appendChild(txt);
      logBox.appendChild(row);
    });
    logBox.scrollTop = logBox.scrollHeight;
  }

  async function loadContainerLogs(containerId, logBox, metaEl) {
    const state = getLogState(containerId);
    state.loading = true;
    state.error = null;
    renderLogBoxContents(logBox, metaEl, state);

    try {
      if (window.location.protocol.startsWith('http')) {
        const qs =
          'id=' +
          encodeURIComponent(containerId) +
          '&tail=' +
          encodeURIComponent(String(state.tail)) +
          '&stream=' +
          encodeURIComponent(state.stream);
        const res = await fetch('/api/docker/logs?' + qs, { cache: 'no-store' });
        if (!res.ok) throw new Error('Loopback logs proxy HTTP ' + res.status);
        const data = await res.json();
        if (!data.ok) throw new Error(data.error || 'Unable to fetch logs');
        state.lines = Array.isArray(data.lines) ? data.lines : [];
        state.rawText = data.rawText || state.lines.map(function (x) { return x.text; }).join('\n');
        state.fetchedAt = data.fetchedAt || Date.now();
      } else {
        // Direct loopback fallback when opened via file:///android_asset
        const wantOut = state.stream === 'stderr' ? 0 : 1;
        const wantErr = state.stream === 'stdout' ? 0 : 1;
        const url =
          'http://127.0.0.1:2375/containers/' +
          encodeURIComponent(containerId) +
          '/logs?stdout=' +
          wantOut +
          '&stderr=' +
          wantErr +
          '&timestamps=1&tail=' +
          state.tail;
        const res = await fetch(url);
        if (!res.ok) throw new Error('Docker logs API HTTP ' + res.status);
        const buf = await res.arrayBuffer();
        const defStream = wantErr && !wantOut ? 'stderr' : 'stdout';
        state.lines = demuxDockerBufferInJs(buf, defStream);
        state.rawText = state.lines.map(function (x) { return x.text; }).join('\n');
        state.fetchedAt = Date.now();
      }
    } catch (err) {
      state.error = String(err && err.message ? err.message : err);
    } finally {
      state.loading = false;
      renderLogBoxContents(logBox, metaEl, state);
    }
  }

  function healthBadgeClass(health) {
    if (health === 'healthy') return 'badge ok';
    if (health === 'unhealthy') return 'badge err';
    if (health === 'starting') return 'badge';
    if (health === 'running') return 'badge cyan';
    return 'badge muted';
  }

  function renderDockerSnapshot(data) {
    if (!dockerDaemonBadge || !dockerListEl) return;

    dockerKpiRunning.textContent = (data.runningCount || 0) + ' / ' + (data.totalCount || 0);
    dockerKpiHealthy.textContent = String(data.healthyCount || 0);
    dockerKpiCpu.textContent = Number(data.totalCpuPercent || 0).toFixed(1) + '%';
    dockerKpiMem.textContent = Math.round(Number(data.totalMemUsageMb || 0)) + ' MB';

    dockerListEl.textContent = '';

    if (!data.daemonReachable) {
      dockerDaemonBadge.textContent = 'DAEMON OFFLINE';
      dockerDaemonBadge.className = 'badge err';
      dockerDaemonMeta.textContent =
        (data.error || 'Rootless Docker daemon unreachable on 127.0.0.1:2375.') +
        ' · Checked ' +
        new Date().toLocaleTimeString();

      const emptyCard = document.createElement('div');
      emptyCard.className = 'docker-container-card';
      const title = document.createElement('div');
      title.className = 'list-row-title';
      title.textContent = 'No rootless Docker daemon responding on 127.0.0.1:2375';
      const hint = document.createElement('div');
      hint.className = 'list-row-sub';
      hint.textContent =
        'Start rootless Docker in Termux (dockerd-rootless.sh -H tcp://127.0.0.1:2375) or deploy via Scripts -> 01_install_rootless_docker.sh, then tap Refresh :2375.';
      emptyCard.appendChild(title);
      emptyCard.appendChild(hint);
      dockerListEl.appendChild(emptyCard);
      return;
    }

    dockerDaemonBadge.textContent = 'DAEMON ONLINE';
    dockerDaemonBadge.className = 'badge ok';
    const verLabel = data.dockerVersion ? 'Docker ' + data.dockerVersion : 'Docker API';
    const archLabel = data.arch ? ' (' + data.arch + ')' : '';
    dockerDaemonMeta.textContent =
      verLabel +
      archLabel +
      ' · 127.0.0.1:2375 · ' +
      (data.latencyMs ? data.latencyMs + 'ms · ' : '') +
      'Updated ' +
      new Date().toLocaleTimeString();

    const containers = Array.isArray(data.containers) ? data.containers : [];
    if (containers.length === 0) {
      const emptyCard = document.createElement('div');
      emptyCard.className = 'docker-container-card';
      const sub = document.createElement('div');
      sub.className = 'list-row-sub';
      sub.textContent = 'Docker Engine is reachable on :2375, but no containers are created yet.';
      emptyCard.appendChild(sub);
      dockerListEl.appendChild(emptyCard);
      return;
    }

    containers.forEach(function (c) {
      const containerId = String(c.id || '');
      const logState = getLogState(containerId);

      const card = document.createElement('div');
      card.className = 'docker-container-card';

      const top = document.createElement('div');
      top.className = 'docker-container-top';

      const meta = document.createElement('div');
      meta.className = 'list-row-meta';
      const title = document.createElement('div');
      title.className = 'list-row-title';
      title.textContent = (c.name || containerId || 'container') + ' · ' + containerId;
      const sub = document.createElement('div');
      sub.className = 'list-row-sub';
      sub.textContent =
        (c.image || 'unknown') +
        ' · ' +
        (c.status || c.state || 'unknown') +
        (c.ports ? ' · ' + c.ports : '');
      meta.appendChild(title);
      meta.appendChild(sub);

      const healthPill = document.createElement('span');
      const healthVal = String(c.health || c.state || 'unknown').toLowerCase();
      healthPill.className = healthBadgeClass(healthVal);
      healthPill.textContent = healthVal.toUpperCase();

      top.appendChild(meta);
      top.appendChild(healthPill);
      card.appendChild(top);

      if (c.state === 'running') {
        const metricsRow = document.createElement('div');
        metricsRow.className = 'docker-metrics-row';

        const cpuChip = document.createElement('div');
        cpuChip.className = 'docker-metric-chip';
        cpuChip.textContent = 'CPU: ' + (c.hasStats ? Number(c.cpuPercent || 0).toFixed(1) + '%' : 'n/a');
        metricsRow.appendChild(cpuChip);

        const memChip = document.createElement('div');
        memChip.className = 'docker-metric-chip';
        memChip.textContent = c.hasStats
          ? 'RAM: ' + Number(c.memUsageMb || 0).toFixed(1) + ' MB (' + Number(c.memPercent || 0).toFixed(1) + '%)'
          : 'RAM: n/a';
        metricsRow.appendChild(memChip);

        const restartChip = document.createElement('div');
        restartChip.className = 'docker-metric-chip';
        restartChip.textContent = 'Restarts: ' + (c.restartCount || 0) + (c.pids ? ' · PIDs: ' + c.pids : '');
        metricsRow.appendChild(restartChip);

        if (c.hasStats && (c.netRxBytes || c.netTxBytes)) {
          const netChip = document.createElement('div');
          netChip.className = 'docker-metric-chip';
          netChip.textContent = 'Net: ' + formatBytes(c.netRxBytes || 0) + ' / ' + formatBytes(c.netTxBytes || 0);
          metricsRow.appendChild(netChip);
        }

        card.appendChild(metricsRow);

        if (c.hasStats && c.memLimitMb > 0) {
          const track = document.createElement('div');
          track.className = 'progress-track';
          track.style.marginTop = '2px';
          track.style.height = '6px';
          const fill = document.createElement('div');
          fill.className = 'progress-fill';
          fill.style.width = Math.min(100, Math.max(2, Number(c.memPercent || 0))) + '%';
          track.appendChild(fill);
          card.appendChild(track);
        }
      }

      if (c.lastHealthLog) {
        const logLine = document.createElement('div');
        logLine.className = 'list-row-sub';
        logLine.textContent = 'Last healthcheck: ' + c.lastHealthLog;
        card.appendChild(logLine);
      }

      // Inline Container Logs Toggle & Drawer (stdout / stderr)
      if (containerId) {
        const actionsRow = document.createElement('div');
        actionsRow.className = 'docker-card-actions';

        const toggleLogsBtn = document.createElement('button');
        toggleLogsBtn.type = 'button';
        toggleLogsBtn.textContent = logState.open ? 'Hide Logs' : 'View stdout / stderr Logs';
        if (logState.open) toggleLogsBtn.className = 'emerald';
        actionsRow.appendChild(toggleLogsBtn);
        card.appendChild(actionsRow);

        const drawer = document.createElement('div');
        drawer.className = 'docker-log-drawer' + (logState.open ? '' : ' hidden');

        const toolbar = document.createElement('div');
        toolbar.className = 'docker-log-toolbar';

        const streamSel = document.createElement('select');
        streamSel.className = 'field-select';
        streamSel.setAttribute('aria-label', 'Log stream filter');
        [
          ['all', 'Stream: All'],
          ['stdout', 'Stream: stdout'],
          ['stderr', 'Stream: stderr'],
        ].forEach(function (pair) {
          const opt = document.createElement('option');
          opt.value = pair[0];
          opt.textContent = pair[1];
          if (logState.stream === pair[0]) opt.selected = true;
          streamSel.appendChild(opt);
        });

        const tailSel = document.createElement('select');
        tailSel.className = 'field-select';
        tailSel.setAttribute('aria-label', 'Log tail line count');
        [50, 100, 300].forEach(function (count) {
          const opt = document.createElement('option');
          opt.value = String(count);
          opt.textContent = 'Tail: ' + count;
          if (logState.tail === count) opt.selected = true;
          tailSel.appendChild(opt);
        });

        const refreshLogsBtn = document.createElement('button');
        refreshLogsBtn.type = 'button';
        refreshLogsBtn.className = 'primary';
        refreshLogsBtn.textContent = 'Refresh Logs';

        const copyLogsBtn = document.createElement('button');
        copyLogsBtn.type = 'button';
        copyLogsBtn.textContent = 'Copy Logs';

        toolbar.appendChild(streamSel);
        toolbar.appendChild(tailSel);
        toolbar.appendChild(refreshLogsBtn);
        toolbar.appendChild(copyLogsBtn);

        const logMeta = document.createElement('div');
        logMeta.className = 'list-row-sub';

        const logBox = document.createElement('div');
        logBox.className = 'docker-log-box';
        logBox.setAttribute('role', 'log');
        logBox.setAttribute('aria-label', (c.name || containerId) + ' container logs');

        drawer.appendChild(toolbar);
        drawer.appendChild(logMeta);
        drawer.appendChild(logBox);
        card.appendChild(drawer);

        if (logState.open) {
          renderLogBoxContents(logBox, logMeta, logState);
        }

        toggleLogsBtn.addEventListener('click', function () {
          logState.open = !logState.open;
          drawer.classList.toggle('hidden', !logState.open);
          toggleLogsBtn.textContent = logState.open ? 'Hide Logs' : 'View stdout / stderr Logs';
          toggleLogsBtn.className = logState.open ? 'emerald' : '';
          if (logState.open) {
            loadContainerLogs(containerId, logBox, logMeta);
          }
        });

        streamSel.addEventListener('change', function () {
          logState.stream = streamSel.value;
          loadContainerLogs(containerId, logBox, logMeta);
        });

        tailSel.addEventListener('change', function () {
          logState.tail = Number(tailSel.value) || 100;
          loadContainerLogs(containerId, logBox, logMeta);
        });

        refreshLogsBtn.addEventListener('click', function () {
          loadContainerLogs(containerId, logBox, logMeta);
        });

        copyLogsBtn.addEventListener('click', async function () {
          const textToCopy = logState.rawText || '';
          if (!textToCopy) {
            logMeta.textContent = 'No log lines available to copy.';
            return;
          }
          try {
            if (navigator.clipboard && navigator.clipboard.writeText) {
              await navigator.clipboard.writeText(textToCopy);
              copyLogsBtn.textContent = 'Copied!';
              setTimeout(function () { copyLogsBtn.textContent = 'Copy Logs'; }, 1500);
            } else {
              logMeta.textContent = 'Clipboard API unavailable in this browser context.';
            }
          } catch {
            logMeta.textContent = 'Unable to copy logs to clipboard.';
          }
        });
      }

      dockerListEl.appendChild(card);
    });
  }

  async function refreshDockerContainers() {
    if (!dockerDaemonBadge) return;
    dockerDaemonBadge.textContent = 'PROBING :2375';
    dockerDaemonBadge.className = 'badge';

    try {
      if (window.location.protocol.startsWith('http')) {
        const res = await fetch('/api/docker/containers', { cache: 'no-store' });
        if (!res.ok) throw new Error('Loopback proxy HTTP ' + res.status);
        const data = await res.json();
        renderDockerSnapshot(data);
        return;
      }

      // Direct loopback fallback when opened via file:///android_asset
      const controller = new AbortController();
      const timeout = setTimeout(function () { controller.abort(); }, 2500);
      try {
        const directRes = await fetch('http://127.0.0.1:2375/containers/json?all=true', {
          signal: controller.signal,
        });
        if (!directRes.ok) throw new Error('Docker API HTTP ' + directRes.status);
        const rawList = await directRes.json();
        const mapped = (Array.isArray(rawList) ? rawList : []).map(function (c) {
          const st = String(c.State || '').toLowerCase();
          const statusStr = String(c.Status || st);
          const health = statusStr.toLowerCase().includes('(healthy)')
            ? 'healthy'
            : statusStr.toLowerCase().includes('(unhealthy)')
            ? 'unhealthy'
            : st === 'running'
            ? 'running'
            : 'stopped';
          const firstName = Array.isArray(c.Names) && c.Names[0] ? String(c.Names[0]).replace(/^\//, '') : '';
          return {
            id: String(c.Id || '').slice(0, 12),
            name: firstName || String(c.Id || '').slice(0, 12),
            image: c.Image || 'unknown',
            state: st,
            status: statusStr,
            health: health,
            restartCount: 0,
            hasStats: false,
          };
        });
        renderDockerSnapshot({
          daemonReachable: true,
          runningCount: mapped.filter(function (x) { return x.state === 'running'; }).length,
          healthyCount: mapped.filter(function (x) { return x.health === 'healthy'; }).length,
          totalCount: mapped.length,
          totalCpuPercent: 0,
          totalMemUsageMb: 0,
          containers: mapped,
        });
      } finally {
        clearTimeout(timeout);
      }
    } catch (err) {
      renderDockerSnapshot({
        daemonReachable: false,
        error: 'Unable to reach local rootless Docker (:2375) — ' + String(err && err.message ? err.message : err),
        containers: [],
      });
    }
  }

  function scheduleDockerAutoPoll() {
    if (dockerPollTimer) {
      clearInterval(dockerPollTimer);
      dockerPollTimer = null;
    }
    if (dockerAutoPollEnabled) {
      dockerPollTimer = setInterval(function () {
        if (document.visibilityState === 'visible') {
          refreshDockerContainers();
        }
      }, 10000);
    }
  }

  const refreshDockerBtn = document.getElementById('btn-docker-refresh');
  if (refreshDockerBtn) {
    refreshDockerBtn.addEventListener('click', refreshDockerContainers);
  }
  if (dockerAutoPollBtn) {
    dockerAutoPollBtn.addEventListener('click', function () {
      dockerAutoPollEnabled = !dockerAutoPollEnabled;
      dockerAutoPollBtn.textContent = dockerAutoPollEnabled ? 'Auto-Poll: ON (10s)' : 'Auto-Poll: OFF';
      dockerAutoPollBtn.className = dockerAutoPollEnabled ? 'emerald' : '';
      scheduleDockerAutoPoll();
    });
  }

  refreshQueueUi();
  refreshModelCacheUi();
  refreshDockerContainers();
  scheduleDockerAutoPoll();
  activateTab(initialShortcut);

  document.getElementById('btn-detect-hw').addEventListener('click', refreshHardware);

  document.getElementById('btn-reset-quota').addEventListener('click', function () {
    if (!router) return;
    router.quota.resetAll();
    hwEl.textContent =
      'All localStorage daily quotas reset.\n' + JSON.stringify(router.quota.getAllStatuses(), null, 2);
  });

  document.getElementById('btn-show-quotas').addEventListener('click', function () {
    if (!router) return;
    hwEl.textContent = JSON.stringify(router.quota.getAllStatuses(), null, 2);
  });

  document.getElementById('btn-route-run').addEventListener('click', async function () {
    if (!router) return;
    const task = document.getElementById('sel-task').value;
    const preference = document.getElementById('sel-pref').value;
    const prompt = (promptInput.value || 'ARM64 neon cyberpunk server rack blueprint').trim();
    routerEl.textContent = 'Evaluating hardware, localhost GPUs, network & quotas for ' + task + '...';
    try {
      const { result, decision } = await router.executeDemo(task, prompt, { preference });
      if (result && result.imageUrl) {
        previewEl.src = result.imageUrl;
        previewEl.style.display = 'block';
        if (modelDb) {
          await modelDb.saveGalleryItem({
            prompt,
            providerId: decision.selectedProvider ? decision.selectedProvider.id : 'local',
            imageUrl: result.imageUrl,
          });
        }
      }
      const summary = {
        selectedProvider: decision.selectedProvider ? decision.selectedProvider.name : null,
        latencyMs: result.latencyMs,
        textOutput: result.text || undefined,
        savedToOfflineGallery: Boolean(result && result.imageUrl),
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

  // -------------------- Native AndroidBridge Integration --------------------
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
    badgeEl.textContent = 'PWA + BRIDGE';
    badgeEl.classList.add('ok');
  }

  document.getElementById('btn-retry').addEventListener('click', function () {
    if (typeof window.AndroidBridge !== 'undefined' && typeof window.AndroidBridge.reloadConfiguredServer === 'function') {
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
      ctx.fillText('TERMUXDOCK AI PWA', 48, 130);
      ctx.fillStyle = '#A5F3FC';
      ctx.font = '15px monospace';
      ctx.fillText('Generated Artifact · ' + new Date().toISOString(), 48, 174);
      dataUrl = canvas.toDataURL('image/png');
      previewEl.src = dataUrl;
      previewEl.style.display = 'block';
    }
    const result = window.AndroidBridge.shareGeneratedImage(
      dataUrl,
      'termuxdock_pwa_output.png',
      'Generated via TermuxDock AI Gateway PWA'
    );
    appendLog('Share Sheet Result', result);
  });

  document.getElementById('btn-notify').addEventListener('click', function () {
    if (!hasBridge()) return;
    const result = window.AndroidBridge.notifyGenerationComplete(
      'AI Generation Complete',
      'TermuxDock PWA output is ready in your offline gallery.'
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

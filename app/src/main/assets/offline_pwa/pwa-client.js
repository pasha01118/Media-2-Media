/**
 * PWA Lifecycle Client:
 * - Service Worker registration & new-version update notification banner
 * - `beforeinstallprompt` install prompt handling (Chrome, Termux browsers, Edge)
 *   + contextual Add-to-Home-Screen hint (Firefox / WebView)
 * - Background Sync registration + online replay fallback
 */
(function (root) {
  'use strict';

  const GENERATION_SYNC_TAG = 'ai-generation-queue';

  class PwaLifecycleController {
    constructor(callbacks = {}) {
      this.callbacks = callbacks;
      this.deferredInstallPrompt = null;
      this.registration = null;
      this.waitingWorker = null;
      this.isStandalone = this._detectStandalone();
      this._bindGlobalEvents();
    }

    _detectStandalone() {
      try {
        return (
          window.matchMedia('(display-mode: standalone)').matches ||
          window.navigator.standalone === true
        );
      } catch {
        return false;
      }
    }

    _bindGlobalEvents() {
      // Capture install prompt for Chrome / Chromium / Termux browsers
      window.addEventListener('beforeinstallprompt', (event) => {
        event.preventDefault();
        this.deferredInstallPrompt = event;
        if (this.callbacks.onInstallAvailable) {
          this.callbacks.onInstallAvailable(true);
        }
      });

      window.addEventListener('appinstalled', () => {
        this.deferredInstallPrompt = null;
        this.isStandalone = true;
        if (this.callbacks.onInstalled) {
          this.callbacks.onInstalled();
        }
      });

      // Fallback replay for Firefox / Android WebView when network returns
      window.addEventListener('online', () => {
        this.requestBackgroundSync();
        if (this.callbacks.onConnectivityChanged) {
          this.callbacks.onConnectivityChanged(true);
        }
      });

      window.addEventListener('offline', () => {
        if (this.callbacks.onConnectivityChanged) {
          this.callbacks.onConnectivityChanged(false);
        }
      });
    }

    async registerServiceWorker(swUrl = './sw.js') {
      const protocol = window.location.protocol;
      if (protocol !== 'https:' && protocol !== 'http:') {
        const msg = 'Loaded via ' + protocol + ' — open over http://127.0.0.1 to activate Workbox Service Worker.';
        if (this.callbacks.onSwStatus) this.callbacks.onSwStatus('FILE_MODE', msg);
        return null;
      }

      if (!('serviceWorker' in navigator)) {
        if (this.callbacks.onSwStatus) {
          this.callbacks.onSwStatus('UNSUPPORTED', 'Service Workers not supported in this browser.');
        }
        return null;
      }

      try {
        const reg = await navigator.serviceWorker.register(swUrl, { scope: './' });
        this.registration = reg;

        if (reg.waiting) {
          this.waitingWorker = reg.waiting;
          if (this.callbacks.onUpdateAvailable) this.callbacks.onUpdateAvailable();
        }

        reg.addEventListener('updatefound', () => {
          const installing = reg.installing;
          if (!installing) return;
          installing.addEventListener('statechange', () => {
            if (installing.state === 'installed' && navigator.serviceWorker.controller) {
              this.waitingWorker = installing;
              if (this.callbacks.onUpdateAvailable) {
                this.callbacks.onUpdateAvailable();
              }
            }
          });
        });

        // Reload smoothly once the updated Service Worker takes control
        let refreshing = false;
        navigator.serviceWorker.addEventListener('controllerchange', () => {
          if (refreshing) return;
          refreshing = true;
          window.location.reload();
        });

        navigator.serviceWorker.addEventListener('message', (event) => {
          if (this.callbacks.onSwMessage) {
            this.callbacks.onSwMessage(event.data);
          }
        });

        if (this.callbacks.onSwStatus) {
          this.callbacks.onSwStatus('ACTIVE', 'Workbox Service Worker active (scope: ' + reg.scope + ')');
        }
        return reg;
      } catch (err) {
        if (this.callbacks.onSwStatus) {
          this.callbacks.onSwStatus('ERROR', 'SW registration failed: ' + String(err));
        }
        return null;
      }
    }

    async promptInstall() {
      if (!this.deferredInstallPrompt) {
        return {
          outcome: 'manual',
          message: 'Use your browser menu -> "Install App" or "Add to Home Screen".',
        };
      }
      this.deferredInstallPrompt.prompt();
      const choice = await this.deferredInstallPrompt.userChoice;
      this.deferredInstallPrompt = null;
      if (this.callbacks.onInstallAvailable) this.callbacks.onInstallAvailable(false);
      return { outcome: choice.outcome, message: 'Install prompt: ' + choice.outcome };
    }

    applyUpdate() {
      if (this.waitingWorker) {
        this.waitingWorker.postMessage({ type: 'SKIP_WAITING' });
        return true;
      }
      if (this.registration) {
        this.registration.update().catch(() => {});
      }
      return false;
    }

    async checkForUpdates() {
      if (!this.registration) return false;
      try {
        await this.registration.update();
        if (this.registration.waiting) {
          this.waitingWorker = this.registration.waiting;
          if (this.callbacks.onUpdateAvailable) this.callbacks.onUpdateAvailable();
          return true;
        }
      } catch {}
      return false;
    }

    async requestBackgroundSync() {
      if (this.registration && 'sync' in this.registration) {
        try {
          await this.registration.sync.register(GENERATION_SYNC_TAG);
          return 'sync-registered';
        } catch {}
      }
      if (navigator.serviceWorker && navigator.serviceWorker.controller) {
        navigator.serviceWorker.controller.postMessage({ type: 'FLUSH_GENERATION_QUEUE' });
        return 'message-flush';
      }
      return 'manual';
    }
  }

  root.TermuxDockPwaClient = {
    PwaLifecycleController,
  };
})(typeof globalThis !== 'undefined' ? globalThis : window);

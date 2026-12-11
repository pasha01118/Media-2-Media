/**
 * Runtime hardware, GPU, battery, memory, and network capability detector.
 * Zero dependencies — works safely across modern browsers, Android WebViews,
 * and non-DOM ESM runtimes.
 *
 * @module hardware
 */

import type {
  BatteryInfo,
  HardwareProfile,
  NetworkInfo,
  WebGLInfo,
  WebGPUInfo,
} from './types.js';

interface NavigatorBatteryLike {
  level: number;
  charging: boolean;
  chargingTime: number;
  dischargingTime: number;
}

interface NavigatorConnectionLike {
  effectiveType?: string;
  downlink?: number;
  rtt?: number;
  saveData?: boolean;
}

interface NavigatorGpuAdapterLike {
  info?: {
    vendor?: string;
    architecture?: string;
    description?: string;
  };
  limits?: {
    maxBufferSize?: number;
  };
}

interface NavigatorExtended extends Navigator {
  gpu?: {
    requestAdapter?: (options?: { powerPreference?: string }) => Promise<NavigatorGpuAdapterLike | null>;
  };
  deviceMemory?: number;
  getBattery?: () => Promise<NavigatorBatteryLike>;
  connection?: NavigatorConnectionLike;
  mozConnection?: NavigatorConnectionLike;
  webkitConnection?: NavigatorConnectionLike;
}

/**
 * Detects WebGPU adapter availability via `navigator.gpu`.
 *
 * @returns WebGPU support and adapter details.
 */
export async function detectWebGPU(): Promise<WebGPUInfo> {
  if (typeof navigator === 'undefined') {
    return { supported: false, adapterAvailable: false };
  }
  const nav = navigator as NavigatorExtended;
  if (!nav.gpu || typeof nav.gpu.requestAdapter !== 'function') {
    return { supported: false, adapterAvailable: false };
  }
  try {
    const adapter = await nav.gpu.requestAdapter({ powerPreference: 'high-performance' });
    if (!adapter) {
      return { supported: true, adapterAvailable: false };
    }
    return {
      supported: true,
      adapterAvailable: true,
      vendor: adapter.info?.vendor,
      architecture: adapter.info?.architecture,
      description: adapter.info?.description,
      maxBufferSize: adapter.limits?.maxBufferSize,
    };
  } catch {
    return { supported: true, adapterAvailable: false };
  }
}

/**
 * Detects WebGL 2 and WebGL 1 availability along with GPU renderer info.
 *
 * @returns WebGL capability details.
 */
export function detectWebGL(): WebGLInfo {
  const createCanvas = (): HTMLCanvasElement | OffscreenCanvas | null => {
    if (typeof OffscreenCanvas !== 'undefined') {
      try {
        return new OffscreenCanvas(1, 1);
      } catch {
        // Fall through to DOM canvas
      }
    }
    if (typeof document !== 'undefined') {
      return document.createElement('canvas');
    }
    return null;
  };

  const canvas = createCanvas();
  if (!canvas) {
    return { webgl2: false, webgl1: false };
  }

  let gl2: WebGL2RenderingContext | null = null;
  let gl1: WebGLRenderingContext | null = null;

  try {
    gl2 = canvas.getContext('webgl2') as WebGL2RenderingContext | null;
  } catch {
    gl2 = null;
  }

  const activeGl =
    gl2 ??
    (() => {
      try {
        gl1 =
          (canvas.getContext('webgl') as WebGLRenderingContext | null) ??
          (canvas.getContext('experimental-webgl') as WebGLRenderingContext | null);
        return gl1;
      } catch {
        return null;
      }
    })();

  if (!activeGl) {
    return { webgl2: false, webgl1: false };
  }

  let renderer: string | undefined;
  let vendor: string | undefined;
  let maxTextureSize: number | undefined;

  try {
    maxTextureSize = Number(activeGl.getParameter(activeGl.MAX_TEXTURE_SIZE)) || undefined;
    const debugExt = activeGl.getExtension('WEBGL_debug_renderer_info');
    if (debugExt) {
      renderer = String(activeGl.getParameter(debugExt.UNMASKED_RENDERER_WEBGL));
      vendor = String(activeGl.getParameter(debugExt.UNMASKED_VENDOR_WEBGL));
    } else {
      renderer = String(activeGl.getParameter(activeGl.RENDERER));
      vendor = String(activeGl.getParameter(activeGl.VENDOR));
    }
  } catch {
    // Ignore restricted WebGL debug info
  }

  return {
    webgl2: Boolean(gl2),
    webgl1: Boolean(gl2 || gl1),
    renderer,
    vendor,
    maxTextureSize,
  };
}

/**
 * Queries device battery status via `navigator.getBattery()`.
 *
 * @returns Battery charge level and charging state.
 */
export async function detectBattery(): Promise<BatteryInfo> {
  if (typeof navigator === 'undefined') {
    return {
      supported: false,
      level: null,
      charging: null,
      chargingTimeSec: null,
      dischargingTimeSec: null,
    };
  }
  const nav = navigator as NavigatorExtended;
  if (typeof nav.getBattery !== 'function') {
    return {
      supported: false,
      level: null,
      charging: null,
      chargingTimeSec: null,
      dischargingTimeSec: null,
    };
  }
  try {
    const battery = await nav.getBattery();
    return {
      supported: true,
      level: typeof battery.level === 'number' ? battery.level : null,
      charging: typeof battery.charging === 'boolean' ? battery.charging : null,
      chargingTimeSec: Number.isFinite(battery.chargingTime) ? battery.chargingTime : null,
      dischargingTimeSec: Number.isFinite(battery.dischargingTime) ? battery.dischargingTime : null,
    };
  } catch {
    return {
      supported: false,
      level: null,
      charging: null,
      chargingTimeSec: null,
      dischargingTimeSec: null,
    };
  }
}

/**
 * Inspects network conditions via `navigator.connection` and `navigator.onLine`.
 *
 * @returns Effective connection type, downlink estimate, RTT, and saveData flag.
 */
export function detectNetwork(): NetworkInfo {
  if (typeof navigator === 'undefined') {
    return {
      supported: false,
      online: true,
      effectiveType: 'unknown',
      downlinkMbps: null,
      rttMs: null,
      saveData: false,
    };
  }
  const nav = navigator as NavigatorExtended;
  const conn = nav.connection ?? nav.mozConnection ?? nav.webkitConnection;
  const online = typeof nav.onLine === 'boolean' ? nav.onLine : true;

  if (!conn) {
    return {
      supported: false,
      online,
      effectiveType: online ? 'unknown' : 'none',
      downlinkMbps: null,
      rttMs: null,
      saveData: false,
    };
  }

  return {
    supported: true,
    online,
    effectiveType: conn.effectiveType ?? 'unknown',
    downlinkMbps: typeof conn.downlink === 'number' ? conn.downlink : null,
    rttMs: typeof conn.rtt === 'number' ? conn.rtt : null,
    saveData: Boolean(conn.saveData),
  };
}

/**
 * Performs full runtime hardware and environment detection in parallel.
 *
 * @returns Snapshot of WebGPU, WebGL 2/1, WASM, CPU cores, deviceMemory,
 *          battery status, and network conditions.
 */
export async function detectHardware(): Promise<HardwareProfile> {
  const [webgpu, battery] = await Promise.all([detectWebGPU(), detectBattery()]);
  const webgl = detectWebGL();
  const network = detectNetwork();

  const nav = typeof navigator !== 'undefined' ? (navigator as NavigatorExtended) : undefined;
  const cpuCores =
    typeof nav?.hardwareConcurrency === 'number' && nav.hardwareConcurrency > 0
      ? nav.hardwareConcurrency
      : 1;
  const deviceMemoryGb =
    typeof nav?.deviceMemory === 'number' && nav.deviceMemory > 0 ? nav.deviceMemory : null;
  const wasmSupported =
    typeof WebAssembly === 'object' && typeof WebAssembly.instantiate === 'function';

  return {
    webgpu,
    webgl,
    wasmSupported,
    cpuCores,
    deviceMemoryGb,
    battery,
    network,
    detectedAt: Date.now(),
  };
}

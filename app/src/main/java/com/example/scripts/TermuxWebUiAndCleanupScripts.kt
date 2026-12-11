package com.example.scripts

import com.example.model.CleanupOptions
import com.example.model.GatewayConfig
import com.example.model.GeneratedScript
import com.example.model.RootlessEngineMode
import com.example.model.ScriptCategory

/**
 * Generates the standalone Termux Python Web UI server (05_web_ui_server.py)
 * and the modular Uninstall / Cleanup script (99_uninstall_cleanup.sh).
 */
object TermuxWebUiAndCleanupScripts {

    fun generateTermuxWebUiPython(config: GatewayConfig): GeneratedScript {
        val isQemu = config.engineMode == RootlessEngineMode.QEMU_ALPINE_DOCKER
        val content = """
            #!/data/data/com.termux/files/usr/bin/python3
            # ==============================================================================
            # 05_web_ui_server.py — Zero-Dependency Termux Container Management Web UI
            # ==============================================================================
            # Listens ONLY on 127.0.0.1:${config.webUiPort} (loopback security)
            # Provides live container health status, allowlisted Start/Stop/Restart actions,
            # recent log tailing, and persistent volume inspection from any Android browser.
            # ==============================================================================
            import html
            import json
            import os
            import re
            import subprocess
            import urllib.parse
            import urllib.request
            from http.server import BaseHTTPRequestHandler, HTTPServer

            HOST = "127.0.0.1"
            PORT = ${config.webUiPort}
            CONTAINER = "${config.containerName}"
            HEALTH_URL = "${config.gatewayHealthUrl}"
            STORAGE_ROOT = os.path.expanduser("~/storage/shared/${config.termuxStorageSubfolder}")
            IS_QEMU_DOCKER = ${if (isQemu) "True" else "False"}

            # Strict allowlist of shell commands (never interpolate user input into shell!)
            ALLOWED_ACTIONS = {
                "start": ["tdocker", "start", CONTAINER] if IS_QEMU_DOCKER else ["bash", os.path.expanduser("~/.termuxdock/bin/02_deploy_ai_gateway.sh")],
                "stop": ["tdocker", "stop", CONTAINER] if IS_QEMU_DOCKER else ["pkill", "-f", CONTAINER],
                "restart": ["tdocker", "restart", CONTAINER] if IS_QEMU_DOCKER else ["bash", os.path.expanduser("~/.termuxdock/bin/02_deploy_ai_gateway.sh")],
                "status": ["tdocker", "ps", "-a", "--filter", f"name={CONTAINER}"] if IS_QEMU_DOCKER else ["udocker", "ps"],
            }

            def probe_health():
                try:
                    with urllib.request.urlopen(HEALTH_URL, timeout=3) as resp:
                        return {"healthy": 200 <= resp.status < 400, "code": resp.status}
                except Exception as exc:
                    return {"healthy": False, "code": 0, "error": str(exc)[:120]}

            def run_safe_action(action_key):
                cmd = ALLOWED_ACTIONS.get(action_key)
                if not cmd:
                    return {"ok": False, "output": "Unknown action"}
                try:
                    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=30)
                    return {"ok": proc.returncode == 0, "output": (proc.stdout + proc.stderr)[-2000:]}
                except Exception as exc:
                    return {"ok": False, "output": str(exc)}

            def read_recent_logs():
                log_path = os.path.join(STORAGE_ROOT, "outputs", "health-events.log")
                if not os.path.exists(log_path):
                    return "No health watchdog logs yet."
                with open(log_path, "r", encoding="utf-8", errors="replace") as fh:
                    return "".join(fh.readlines()[-40:])

            def query_docker_containers():
                base = "http://127.0.0.1:2375"
                try:
                    with urllib.request.urlopen(f"{base}/containers/json?all=true", timeout=2) as resp:
                        raw_list = json.loads(resp.read().decode("utf-8"))
                except Exception as exc:
                    return {
                        "daemonReachable": False,
                        "endpoint": base,
                        "runningCount": 0,
                        "healthyCount": 0,
                        "totalCount": 0,
                        "totalCpuPercent": 0.0,
                        "totalMemUsageMb": 0.0,
                        "error": f"Rootless Docker daemon unreachable on 127.0.0.1:2375 ({exc})",
                        "containers": [],
                    }
                containers = []
                running = 0
                healthy = 0
                for c in raw_list:
                    st = (c.get("State") or "").lower()
                    status_text = c.get("Status") or st
                    if st == "running":
                        running += 1
                    health = "healthy" if "(healthy)" in status_text.lower() else ("unhealthy" if "(unhealthy)" in status_text.lower() else ("running" if st == "running" else "stopped"))
                    if health == "healthy":
                        healthy += 1
                    names = c.get("Names") or []
                    name = names[0].lstrip("/") if names else (c.get("Id") or "")[:12]
                    containers.append({
                        "id": (c.get("Id") or "")[:12],
                        "name": name,
                        "image": c.get("Image") or "unknown",
                        "state": st,
                        "status": status_text,
                        "health": health,
                        "restartCount": 0,
                        "ports": "",
                        "cpuPercent": 0.0,
                        "memUsageMb": 0.0,
                        "memLimitMb": 0.0,
                        "memPercent": 0.0,
                        "hasStats": False,
                    })
                return {
                    "daemonReachable": True,
                    "endpoint": base,
                    "runningCount": running,
                    "healthyCount": healthy,
                    "totalCount": len(containers),
                    "totalCpuPercent": 0.0,
                    "totalMemUsageMb": 0.0,
                    "error": None,
                    "containers": containers,
                }

            def query_docker_logs(container_id, tail=100, stream_filter="all"):
                if not re.fullmatch(r"[a-fA-F0-9]{12,64}", container_id or ""):
                    return {"ok": False, "error": "Invalid container ID", "lines": []}
                safe_tail = max(10, min(500, int(tail)))
                want_out = 0 if stream_filter == "stderr" else 1
                want_err = 0 if stream_filter == "stdout" else 1
                url = f"http://127.0.0.1:2375/containers/{container_id}/logs?stdout={want_out}&stderr={want_err}&timestamps=1&tail={safe_tail}"
                try:
                    with urllib.request.urlopen(url, timeout=3) as resp:
                        raw = resp.read(256 * 1024)
                except Exception as exc:
                    return {"ok": False, "containerId": container_id[:12], "error": str(exc), "lines": []}
                lines = []
                idx = 0
                if len(raw) >= 8 and raw[0] in (0, 1, 2) and raw[1:4] == b"\x00\x00\x00":
                    while idx + 8 <= len(raw):
                        st = "stderr" if raw[idx] == 2 else "stdout"
                        flen = int.from_bytes(raw[idx + 4:idx + 8], "big")
                        idx += 8
                        chunk = raw[idx:idx + flen].decode("utf-8", errors="replace")
                        idx += flen
                        for ln in chunk.splitlines():
                            if ln.strip():
                                lines.append({"stream": st, "text": ln})
                else:
                    default_st = "stderr" if (want_err and not want_out) else "stdout"
                    for ln in raw.decode("utf-8", errors="replace").splitlines():
                        if ln.strip():
                            lines.append({"stream": default_st, "text": ln})
                return {
                    "ok": True,
                    "containerId": container_id[:12],
                    "tail": safe_tail,
                    "lineCount": len(lines),
                    "lines": lines,
                    "rawText": "\n".join(x["text"] for x in lines),
                }

            PWA_ALLOWLIST = {
                "/manifest.json": ("manifest.json", "application/manifest+json; charset=utf-8"),
                "/sw.js": ("sw.js", "application/javascript; charset=utf-8"),
                "/offline.html": ("offline.html", "text/html; charset=utf-8"),
                "/model-cache-idb.js": ("model-cache-idb.js", "application/javascript; charset=utf-8"),
                "/pwa-client.js": ("pwa-client.js", "application/javascript; charset=utf-8"),
            }

            class Handler(BaseHTTPRequestHandler):
                def _send_json(self, payload, status=200):
                    raw = json.dumps(payload).encode("utf-8")
                    self.send_response(status)
                    self.send_header("Content-Type", "application/json; charset=utf-8")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)

                def do_GET(self):
                    parsed_url = urllib.parse.urlsplit(self.path)
                    clean_path = parsed_url.path
                    qs = urllib.parse.parse_qs(parsed_url.query)
                    if clean_path in PWA_ALLOWLIST:
                        fname, mime = PWA_ALLOWLIST[clean_path]
                        fpath = os.path.join(STORAGE_ROOT, "scripts", fname)
                        if os.path.isfile(fpath):
                            with open(fpath, "rb") as fh:
                                raw = fh.read()
                            self.send_response(200)
                            self.send_header("Content-Type", mime)
                            self.send_header("Content-Length", str(len(raw)))
                            if clean_path == "/sw.js":
                                self.send_header("Service-Worker-Allowed", "/")
                                self.send_header("Cache-Control", "no-cache")
                            self.end_headers()
                            self.wfile.write(raw)
                            return

                    if clean_path == "/api/docker/containers":
                        self._send_json(query_docker_containers())
                        return

                    if clean_path == "/api/docker/logs":
                        cid = (qs.get("id") or [""])[0]
                        tail = int((qs.get("tail") or ["100"])[0]) if (qs.get("tail") or ["100"])[0].isdigit() else 100
                        stream = (qs.get("stream") or ["all"])[0]
                        self._send_json(query_docker_logs(cid, tail, stream))
                        return

                    if clean_path == "/api/status":
                        self._send_json({
                            "container": CONTAINER,
                            "health": probe_health(),
                            "logs": read_recent_logs(),
                        })
                        return

                    h = probe_health()
                    badge = "HEALTHY" if h["healthy"] else "OFFLINE"
                    logs_escaped = html.escape(read_recent_logs())
                    page = f'''<!doctype html>
            <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <link rel="manifest" href="/manifest.json">
            <meta name="theme-color" content="#22D3EE">
            <title>TermuxDock Web UI</title>
            <style>
            body{{background:#0b0f14;color:#f1f5f9;font-family:system-ui,sans-serif;margin:0;padding:16px}}
            .card{{background:#121923;border:1px solid #2b3b50;border-radius:14px;padding:16px;margin-bottom:14px}}
            .btn{{background:#22d3ee;color:#00363f;border:none;border-radius:10px;padding:10px 14px;font-weight:700;margin:4px}}
            pre{{background:#080c11;padding:12px;border-radius:10px;overflow:auto;font-size:12px;color:#a5f3fc}}
            </style></head><body>
            <div class="card"><h2>TermuxDock · {html.escape(CONTAINER)}</h2>
            <p>Status: <b>{badge}</b> · Endpoint: <code>{html.escape(HEALTH_URL)}</code></p>
            <button class="btn" onclick="act('start')">Start</button>
            <button class="btn" onclick="act('restart')">Restart</button>
            <button class="btn" onclick="act('stop')">Stop</button>
            <button class="btn" onclick="location.reload()">Refresh</button>
            <pre id="out">Ready.</pre></div>
            <div class="card"><h3>Recent Watchdog Logs</h3><pre>{logs_escaped}</pre></div>
            <script>
            async function act(a){{
              document.getElementById('out').textContent='Running '+a+'...';
              const r=await fetch('/api/action?name='+encodeURIComponent(a),{{method:'POST'}});
              const d=await r.json();
              document.getElementById('out').textContent=d.output||'Done';
            }}
            </script></body></html>'''
                    raw = page.encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "text/html; charset=utf-8")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)

                def do_POST(self):
                    clean_path = self.path.split("?", 1)[0]
                    if clean_path == "/api/generate":
                        self._send_json({"ok": True, "message": "Generation job accepted by Termux server"})
                        return
                    if self.path.startswith("/api/action?name="):
                        action = self.path.split("name=", 1)[1].split("&", 1)[0]
                        self._send_json(run_safe_action(action))
                        return
                    self._send_json({"ok": False, "error": "Not found"}, 404)

            if __name__ == "__main__":
                print(f"[TermuxDock Web UI] Serving on http://{HOST}:{PORT}")
                HTTPServer((HOST, PORT), Handler).serve_forever()
        """.trimIndent()

        return GeneratedScript(
            id = "05_web_ui_server",
            fileName = "05_web_ui_server.py",
            title = "05 · Termux Management Web UI",
            subtitle = "Zero-dependency Python 3 server on 127.0.0.1:${config.webUiPort}",
            category = ScriptCategory.MONITOR,
            language = "python",
            learningHighlights = listOf(
                "Uses Python 3 standard library `http.server` — no pip packages or external CDNs required.",
                "Binds strictly to `127.0.0.1:${config.webUiPort}` and enforces an allowlist of container commands to prevent command injection.",
                "Escapes log output with `html.escape()` to prevent XSS when displaying container logs."
            ),
            content = content,
            termuxRunCommand = "python3 \"${config.termuxScriptsHostPath}/05_web_ui_server.py\""
        )
    }

    fun generateUninstallCleanupScript(
        config: GatewayConfig,
        options: CleanupOptions
    ): GeneratedScript {
        val isQemu = config.engineMode == RootlessEngineMode.QEMU_ALPINE_DOCKER
        val dryRunDefault = if (options.dryRunPreview) "true" else "false"
        val content = """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # 99_uninstall_cleanup.sh — Safe Modular Uninstall & Cleanup Utility
            # ==============================================================================
            # Generated Flags:
            #   STOP_REMOVE_CONTAINER = ${options.stopAndRemoveContainer}
            #   PRUNE_IMAGES          = ${options.pruneContainerImages}
            #   REMOVE_RUNTIME        = ${options.removeRootlessRuntime}
            #   REMOVE_BOOT_SCRIPT    = ${options.removeBootScript}
            #   REMOVE_WATCHDOG_WEBUI = ${options.removeWatchdogAndWebUi}
            #   WIPE_VOLUMES          = ${options.wipePersistentVolumes}
            #   DRY_RUN               = $dryRunDefault  (override via --dry-run)
            # ==============================================================================
            set -euo pipefail

            DRY_RUN=$dryRunDefault
            if [[ "${'$'}{1:-}" == "--dry-run" ]]; then
                DRY_RUN=true
            fi

            WORK_DIR="${'$'}HOME/.termuxdock"
            STORAGE_ROOT="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"
            CONTAINER_NAME="${config.containerName}"
            BOOT_SCRIPT="${'$'}HOME/.termux/boot/00-termuxdock-gateway.sh"

            run_step() {
                local desc="${'$'}1"
                shift
                echo "-> ${'$'}desc"
                if [[ "${'$'}DRY_RUN" == "true" ]]; then
                    echo "   [DRY-RUN] Would run: ${'$'}*"
                else
                    "${'$'}@" || true
                fi
            }

            echo "=================================================================="
            echo "  TermuxDock Cleanup Utility (DRY_RUN=${'$'}DRY_RUN)"
            echo "=================================================================="

            # 1. Stop background Health Watchdog & Termux Web UI daemons
            if [[ "${options.removeWatchdogAndWebUi}" == "true" ]]; then
                if [[ -f "${'$'}WORK_DIR/watchdog.pid" ]]; then
                    run_step "Stop health watchdog daemon" kill "${'$'}(cat "${'$'}WORK_DIR/watchdog.pid")"
                    run_step "Remove watchdog PID file" rm -f "${'$'}WORK_DIR/watchdog.pid"
                fi
                if [[ -f "${'$'}WORK_DIR/webui.pid" ]]; then
                    run_step "Stop Termux Web UI server" kill "${'$'}(cat "${'$'}WORK_DIR/webui.pid")"
                    run_step "Remove Web UI PID file" rm -f "${'$'}WORK_DIR/webui.pid"
                fi
                if command -v termux-wake-unlock >/dev/null 2>&1; then
                    run_step "Release Termux wake-lock" termux-wake-unlock
                fi
            fi

            # 2. Stop & remove AI Gateway container
            if [[ "${options.stopAndRemoveContainer}" == "true" ]]; then
                ${if (isQemu) {
                    """
                    if command -v tdocker >/dev/null 2>&1; then
                        run_step "Stop & remove Docker container ${config.containerName}" tdocker rm -f "${'$'}CONTAINER_NAME"
                    fi
                    """.trimIndent()
                } else {
                    """
                    if [[ -f "${'$'}WORK_DIR/gateway.pid" ]]; then
                        run_step "Stop uDocker container process" kill "${'$'}(cat "${'$'}WORK_DIR/gateway.pid")"
                        run_step "Remove gateway PID file" rm -f "${'$'}WORK_DIR/gateway.pid"
                    fi
                    if command -v udocker >/dev/null 2>&1; then
                        run_step "Remove uDocker container ${config.containerName}" udocker rm "${'$'}CONTAINER_NAME"
                    fi
                    """.trimIndent()
                }}
            fi

            # 3. Prune unused container images & networks to reclaim Android storage
            if [[ "${options.pruneContainerImages}" == "true" ]]; then
                ${if (isQemu) {
                    """
                    if command -v tdocker >/dev/null 2>&1; then
                        run_step "Prune unused Docker images & networks" tdocker system prune -af
                    fi
                    """.trimIndent()
                } else {
                    """
                    if command -v udocker >/dev/null 2>&1; then
                        run_step "Remove cached uDocker image ${config.imageName}" udocker rmi "${config.imageName}"
                    fi
                    """.trimIndent()
                }}
            fi

            # 4. Remove Termux:Boot auto-start hook
            if [[ "${options.removeBootScript}" == "true" ]]; then
                run_step "Remove Termux:Boot auto-start hook" rm -f "${'$'}BOOT_SCRIPT"
            fi

            # 5. Remove rootless runtime (QEMU VM disk or uDocker workspace & tdocker wrapper)
            if [[ "${options.removeRootlessRuntime}" == "true" ]]; then
                if [[ -f "${'$'}WORK_DIR/alpine-vm/qemu.pid" ]]; then
                    run_step "Stop Alpine QEMU VM" kill "${'$'}(cat "${'$'}WORK_DIR/alpine-vm/qemu.pid")"
                fi
                run_step "Remove TermuxDock workspace (~/.termuxdock)" rm -rf "${'$'}WORK_DIR"
                run_step "Remove tdocker CLI wrapper" rm -f "${'$'}PREFIX/bin/tdocker"
            fi

            # 6. Persistent Models & Outputs Volumes (protected by default!)
            if [[ "${options.wipePersistentVolumes}" == "true" ]]; then
                echo "[WARNING] Deleting persistent models & outputs in ${'$'}STORAGE_ROOT"
                run_step "Wipe models volume" rm -rf "${'$'}STORAGE_ROOT/models"
                run_step "Wipe outputs volume" rm -rf "${'$'}STORAGE_ROOT/outputs"
            else
                echo "[SAFE] Preserved persistent volumes at: ${'$'}STORAGE_ROOT/models & outputs"
            fi

            if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1 && [[ "${'$'}DRY_RUN" == "false" ]]; then
                termux-notification \
                    --id "termuxdock-cleanup" \
                    --title "TermuxDock Cleanup Complete" \
                    --content "Selected containers and hooks were cleaned up safely." || true
            fi

            echo "[DONE] Cleanup sequence finished."
        """.trimIndent()

        return GeneratedScript(
            id = "99_uninstall_cleanup",
            fileName = "99_uninstall_cleanup.sh",
            title = "99 · Uninstall & Cleanup",
            subtitle = if (options.dryRunPreview) "Dry-run preview mode enabled (non-destructive)" else "Stops daemons, cleans containers & hooks safely",
            category = ScriptCategory.CLEANUP,
            language = "bash",
            learningHighlights = listOf(
                "Supports `--dry-run` mode so learners can audit every destructive action before running it.",
                "Releases `termux-wake-unlock` and terminates watchdog/Web UI PIDs cleanly.",
                "Preserves persistent `models/` and `outputs/` volumes by default unless explicitly toggled."
            ),
            content = content,
            termuxRunCommand = if (options.dryRunPreview) {
                "bash \"${config.termuxScriptsHostPath}/99_uninstall_cleanup.sh\" --dry-run"
            } else {
                "bash \"${config.termuxScriptsHostPath}/99_uninstall_cleanup.sh\""
            }
        )
    }
}

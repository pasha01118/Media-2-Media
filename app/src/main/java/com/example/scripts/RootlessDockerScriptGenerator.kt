package com.example.scripts

import com.example.model.CleanupOptions
import com.example.model.GatewayConfig
import com.example.model.GeneratedScript
import com.example.model.RootlessEngineMode
import com.example.model.ScriptCategory

/**
 * Generates a complete, heavily commented educational Bash + Python + Compose suite
 * for running Rootless Docker and an ARM64 AI Gateway container inside Termux (Android 7+, no root).
 */
object RootlessDockerScriptGenerator {

    fun generateAllScripts(
        config: GatewayConfig,
        cleanupOptions: CleanupOptions
    ): List<GeneratedScript> {
        return listOf(
            generateMasterInstaller(config),
            generateRootlessDockerInstaller(config),
            generateAiGatewayDeployScript(config),
            generateTermuxBootScript(config),
            generateHealthWatchdogScript(config),
            TermuxWebUiAndCleanupScripts.generateTermuxWebUiPython(config),
            TermuxWebUiAndCleanupScripts.generateUninstallCleanupScript(config, cleanupOptions)
        )
    }

    fun generateReadmeMarkdown(config: GatewayConfig): String {
        return """
            # TermuxDock — Rootless ARM64 AI Gateway Suite

            Generated for **Android 7+ (API 24+)**, **No Root Required**, **ARM64 (`${config.targetPlatform}`)**.

            ## Configuration Summary
            - **Rootless Engine:** ${config.engineMode.displayName}
            - **Container Image:** `${config.imageName}`
            - **Container Name:** `${config.containerName}`
            - **Gateway Endpoint:** `${config.gatewayBaseUrl}`
            - **Health Check URL:** `${config.gatewayHealthUrl}` (every ${config.healthIntervalSec}s, auto-restart after ${config.maxFailedProbesBeforeRestart} failures)
            - **Management Web UI:** `${config.localWebUiUrl}`
            - **Persistent Volumes (Android Storage via SAF + Termux Storage):**
              - Models: `${config.termuxModelsHostPath}` -> `${config.modelsContainerPath}`
              - Outputs: `${config.termuxOutputsHostPath}` -> `${config.outputsContainerPath}`

            ## Quick Start inside Termux
            ```bash
            # 1. Grant Termux shared storage symlink once (bridges to your SAF folder)
            termux-setup-storage

            # 2. Run the master installer directly from your exported SAF scripts folder
            bash "${config.termuxScriptsHostPath}/install_all.sh"
            ```
        """.trimIndent()
    }

    private fun generateMasterInstaller(config: GatewayConfig): GeneratedScript {
        val scriptsDir = config.termuxScriptsHostPath
        val content = """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # TermuxDock — Master One-Shot Orchestrator (install_all.sh)
            # ==============================================================================
            # Target: Android 7+ (API 24+), Non-Rooted, ARM64 (${config.targetPlatform})
            # Engine: ${config.engineMode.displayName}
            #
            # LEARNING NOTE:
            # `set -euo pipefail` is a shell safety best practice:
            #   -e : Exit immediately if any command fails
            #   -u : Treat unset variables as an error
            #   -o pipefail : Catch failures inside piped commands
            # ==============================================================================
            set -euo pipefail

            SCRIPT_DIR="${'$'}(cd "${'$'}(dirname "${'$'}{BASH_SOURCE[0]}")" && pwd)"
            WORK_DIR="${'$'}HOME/.termuxdock"
            STORAGE_ROOT="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"

            # Helper: Send notification via Termux:API if installed (graceful fallback)
            notify_termux() {
                local title="${'$'}1"
                local body="${'$'}2"
                echo "[TermuxDock] ${'$'}title — ${'$'}body"
                if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1; then
                    termux-notification \
                        --id "termuxdock-setup" \
                        --title "${'$'}title" \
                        --content "${'$'}body" \
                        --priority high || true
                fi
            }

            echo "=================================================================="
            echo "  TermuxDock Rootless Docker + ARM64 AI Gateway Installer"
            echo "=================================================================="

            # STEP 0: Verify we are running inside Termux WITHOUT root
            if [[ -z "${'$'}{PREFIX:-}" ]] || [[ ! -d "${'$'}PREFIX/bin" ]]; then
                echo "[ERROR] Please execute this script inside the Termux app on Android."
                exit 1
            fi
            if [[ "${'$'}(id -u)" -eq 0 ]]; then
                echo "[WARN] Running as root is NOT required or recommended. Continue as normal Termux user."
            fi

            # Check CPU architecture (ARM64 / aarch64 verification)
            ARCH="${'$'}(uname -m)"
            echo "[INFO] Detected CPU Architecture: ${'$'}ARCH"
            if [[ "${'$'}ARCH" != "aarch64" && "${'$'}ARCH" != "arm64" ]]; then
                echo "[WARN] Non-ARM64 host (${'$'}ARCH). Multi-arch image pull will use ${config.targetPlatform}."
            fi

            # STEP 1: Verify Termux shared storage bridge (links Android SAF folder to ~/storage/shared)
            if [[ ! -d "${'$'}HOME/storage/shared" ]]; then
                echo "[INFO] Initializing Termux shared storage symlink..."
                termux-setup-storage
                sleep 2
            fi
            mkdir -p "${'$'}WORK_DIR" "${'$'}STORAGE_ROOT/models" "${'$'}STORAGE_ROOT/outputs" "${'$'}STORAGE_ROOT/config"

            # Copy suite scripts into Termux executable workspace (~/.termuxdock/bin)
            # WHY: Android shared storage (/sdcard) is mounted `noexec`, so copying scripts
            # into ~/.termuxdock/bin lets us `chmod +x` and run them cleanly.
            mkdir -p "${'$'}WORK_DIR/bin"
            cp "${'$'}SCRIPT_DIR"/*.sh "${'$'}SCRIPT_DIR"/*.py "${'$'}WORK_DIR/bin/" 2>/dev/null || true
            chmod +x "${'$'}WORK_DIR/bin"/*.sh "${'$'}WORK_DIR/bin"/*.py 2>/dev/null || true

            notify_termux "TermuxDock Setup Started" "Installing rootless container engine..."

            # STEP 2: Install Rootless Docker runtime
            bash "${'$'}WORK_DIR/bin/01_install_rootless_docker.sh"

            # STEP 3: Pull & launch ARM64 AI Gateway container with persistent volumes
            bash "${'$'}WORK_DIR/bin/02_deploy_ai_gateway.sh"

            # STEP 4: Configure Termux:Boot auto-start (if enabled)
            if [[ "${config.enableTermuxBoot}" == "true" ]]; then
                bash "${'$'}WORK_DIR/bin/03_setup_termux_boot.sh"
            fi

            # STEP 5: Start background Health Check Watchdog & Termux Web UI
            nohup bash "${'$'}WORK_DIR/bin/04_health_watchdog.sh" > "${'$'}STORAGE_ROOT/outputs/watchdog.log" 2>&1 &
            echo "${'$'}!" > "${'$'}WORK_DIR/watchdog.pid"

            nohup python3 "${'$'}WORK_DIR/bin/05_web_ui_server.py" > "${'$'}STORAGE_ROOT/outputs/webui.log" 2>&1 &
            echo "${'$'}!" > "${'$'}WORK_DIR/webui.pid"

            notify_termux "AI Gateway Ready" "Gateway: ${config.gatewayBaseUrl} | Web UI: ${config.localWebUiUrl}"
            echo ""
            echo "[DONE] Installation complete!"
            echo "  AI Gateway : ${config.gatewayBaseUrl}"
            echo "  Health URL : ${config.gatewayHealthUrl}"
            echo "  Web UI     : ${config.localWebUiUrl}"
            echo "  Models Dir : ${'$'}STORAGE_ROOT/models"
            echo "  Outputs Dir: ${'$'}STORAGE_ROOT/outputs"
        """.trimIndent()

        return GeneratedScript(
            id = "install_all",
            fileName = "install_all.sh",
            title = "Master Installer (All-in-One)",
            subtitle = "Runs rootless Docker setup, ARM64 gateway deploy, Termux:Boot, watchdog & Web UI",
            category = ScriptCategory.DOCKER,
            language = "bash",
            learningHighlights = listOf(
                "Copies scripts from Android's noexec shared storage into ~/.termuxdock/bin so chmod +x works.",
                "Verifies ARM64 (aarch64) architecture and non-root execution before installing packages.",
                "Dispatches progress notifications through Termux:API with graceful fallback."
            ),
            content = content,
            termuxRunCommand = "bash \"$scriptsDir/install_all.sh\""
        )
    }

    private fun generateRootlessDockerInstaller(config: GatewayConfig): GeneratedScript {
        val content = when (config.engineMode) {
            RootlessEngineMode.QEMU_ALPINE_DOCKER -> generateQemuAlpineDockerScript(config)
            RootlessEngineMode.UDOCKER_PROOT -> generateUdockerProotScript(config)
        }

        val highlights = when (config.engineMode) {
            RootlessEngineMode.QEMU_ALPINE_DOCKER -> listOf(
                "Unrooted Android kernels restrict Linux namespaces & cgroups; QEMU Alpine ARM64 provides a full Linux kernel inside Termux userspace without root.",
                "Hostfwd TCP rules expose container ports safely on 127.0.0.1:${config.gatewayPort} (loopback only).",
                "Installs a convenient `tdocker` CLI wrapper so standard `docker` commands run seamlessly from Termux."
            )
            RootlessEngineMode.UDOCKER_PROOT -> listOf(
                "uDocker pulls standard multi-arch Docker Hub / GHCR OCI layers and unpacks them in Termux userspace.",
                "PRoot intercepts chroot/mount syscalls via ptrace so no root privileges or VM overhead are required.",
                "Ideal for Android 7+ devices with 2–4 GB RAM running lightweight ARM64 AI gateway workloads."
            )
        }

        return GeneratedScript(
            id = "01_install_rootless_docker",
            fileName = "01_install_rootless_docker.sh",
            title = "01 · Install Rootless Docker",
            subtitle = config.engineMode.displayName,
            category = ScriptCategory.DOCKER,
            language = "bash",
            learningHighlights = highlights,
            content = content,
            termuxRunCommand = "bash \"${config.termuxScriptsHostPath}/01_install_rootless_docker.sh\""
        )
    }

    private fun generateQemuAlpineDockerScript(config: GatewayConfig): String {
        val ramMb = config.memoryLimitMb.coerceAtLeast(1024)
        val cpus = config.cpuCoresLimit.coerceAtLeast(1)
        return """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # 01_install_rootless_docker.sh — Full Rootless Docker via Alpine ARM64 QEMU
            # ==============================================================================
            # WHY QEMU + ALPINE ON UNROOTED ANDROID 7+?
            # Standard Linux Docker Engine (`dockerd`) relies on kernel features (cgroups,
            # overlayfs, network namespaces, iptables) that Android's stock kernel blocks
            # for unprivileged apps. By running a tiny headless Alpine Linux ARM64 VM
            # inside Termux with QEMU user-mode networking (`-netdev user`), we get 100%
            # real `docker` & `docker compose` compatibility with ZERO root access!
            # ==============================================================================
            set -euo pipefail

            VM_DIR="${'$'}HOME/.termuxdock/alpine-vm"
            STORAGE_ROOT="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"
            ALPINE_VER="3.20"
            ALPINE_ISO="alpine-virt-${'$'}{ALPINE_VER}.3-aarch64.iso"
            ALPINE_URL="https://dl-cdn.alpinelinux.org/alpine/v${'$'}{ALPINE_VER}/releases/aarch64/${'$'}{ALPINE_ISO}"
            SSH_PORT=2222
            GATEWAY_PORT=${config.gatewayPort}

            echo "[1/5] Updating Termux packages (Android 7+ compatible)..."
            pkg update -y
            pkg install -y \
                qemu-utils \
                qemu-system-aarch64-headless \
                openssh \
                curl \
                jq \
                python \
                termux-api

            mkdir -p "${'$'}VM_DIR" "${'$'}STORAGE_ROOT/models" "${'$'}STORAGE_ROOT/outputs"

            echo "[2/5] Preparing ARM64 UEFI firmware & Alpine Linux Virt image..."
            # Copy QEMU ARM64 EFI firmware for clean aarch64 boot
            if [[ ! -f "${'$'}VM_DIR/edk2-aarch64-code.fd" ]]; then
                cp "${'$'}PREFIX/share/qemu/edk2-aarch64-code.fd" "${'$'}VM_DIR/edk2-aarch64-code.fd"
            fi

            if [[ ! -f "${'$'}VM_DIR/${'$'}ALPINE_ISO" ]]; then
                curl -fL "${'$'}ALPINE_URL" -o "${'$'}VM_DIR/${'$'}ALPINE_ISO"
            fi

            # Create a sparse 12GB QCOW2 virtual disk (grows only as images are pulled)
            if [[ ! -f "${'$'}VM_DIR/docker-disk.qcow2" ]]; then
                qemu-img create -f qcow2 "${'$'}VM_DIR/docker-disk.qcow2" 12G
            fi

            echo "[3/5] Generating SSH keypair for passwordless Termux -> Docker VM control..."
            if [[ ! -f "${'$'}VM_DIR/id_ed25519" ]]; then
                ssh-keygen -t ed25519 -N "" -f "${'$'}VM_DIR/id_ed25519" -C "termuxdock@android"
            fi

            echo "[4/5] Writing VM launcher with loopback port forwarding & 9p storage share..."
            # LEARNING NOTE:
            # - `hostfwd=tcp:127.0.0.1:${'$'}GATEWAY_PORT-:${'$'}GATEWAY_PORT` binds ONLY to localhost
            #   for security, making the AI Gateway reachable by Android apps & local Web UI.
            # - `-virtfs` exposes your SAF-backed Android models/outputs folder into the VM!
            cat > "${'$'}VM_DIR/start-vm.sh" <<'EOF'
            #!/data/data/com.termux/files/usr/bin/bash
            set -euo pipefail
            VM_DIR="${'$'}HOME/.termuxdock/alpine-vm"
            STORAGE_ROOT="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"

            if [[ -f "${'$'}VM_DIR/qemu.pid" ]] && kill -0 "${'$'}(cat "${'$'}VM_DIR/qemu.pid")" 2>/dev/null; then
                echo "[TermuxDock] Alpine Docker VM is already running (PID ${'$'}(cat "${'$'}VM_DIR/qemu.pid"))."
                exit 0
            fi

            nohup qemu-system-aarch64 \
                -machine virt \
                -cpu cortex-a53 \
                -smp ${cpus} \
                -m ${ramMb} \
                -nographic \
                -drive if=pflash,format=raw,readonly=on,file="${'$'}VM_DIR/edk2-aarch64-code.fd" \
                -drive if=virtio,file="${'$'}VM_DIR/docker-disk.qcow2",format=qcow2 \
                -cdrom "${'$'}VM_DIR/alpine-virt-3.20.3-aarch64.iso" \
                -virtfs local,path="${'$'}STORAGE_ROOT",mount_tag=android_storage,security_model=none,id=storage0 \
                -netdev user,id=net0,hostfwd=tcp:127.0.0.1:2222-:22,hostfwd=tcp:127.0.0.1:${config.gatewayPort}-:${config.gatewayPort} \
                -device virtio-net-pci,netdev=net0 \
                > "${'$'}VM_DIR/qemu-console.log" 2>&1 &

            echo "${'$'}!" > "${'$'}VM_DIR/qemu.pid"
            echo "[TermuxDock] Started Alpine ARM64 Docker VM (PID ${'$'}(cat "${'$'}VM_DIR/qemu.pid"))."
            EOF
            chmod +x "${'$'}VM_DIR/start-vm.sh"

            echo "[5/5] Installing `tdocker` CLI wrapper into Termux PATH..."
            cat > "${'$'}PREFIX/bin/tdocker" <<'EOF'
            #!/data/data/com.termux/files/usr/bin/bash
            # Transparently forwards Docker commands from Termux to the rootless Alpine VM
            VM_DIR="${'$'}HOME/.termuxdock/alpine-vm"
            exec ssh -i "${'$'}VM_DIR/id_ed25519" \
                -o StrictHostKeyChecking=no \
                -o UserKnownHostsFile=/dev/null \
                -p 2222 root@127.0.0.1 "docker ${'$'}*"
            EOF
            chmod +x "${'$'}PREFIX/bin/tdocker"

            # Provisioning helper to run inside Alpine on first boot:
            cat > "${'$'}VM_DIR/bootstrap_alpine_docker.sh" <<'EOF'
            #!/bin/sh
            # Run once inside Alpine VM to install Docker Engine + mount Android storage
            apk update && apk add docker docker-cli-compose curl
            rc-update add docker boot
            service docker start
            mkdir -p /mnt/android_storage
            mount -t 9p -o trans=virtio,version=9p2000.L android_storage /mnt/android_storage
            grep -q "android_storage" /etc/fstab || \
              echo "android_storage /mnt/android_storage 9p trans=virtio,version=9p2000.L 0 0" >> /etc/fstab
            EOF
            chmod +x "${'$'}VM_DIR/bootstrap_alpine_docker.sh"

            "${'$'}VM_DIR/start-vm.sh"
            echo "[OK] Rootless Alpine ARM64 Docker runtime prepared in ${'$'}VM_DIR"
        """.trimIndent()
    }

    private fun generateUdockerProotScript(config: GatewayConfig): String {
        return """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # 01_install_rootless_docker.sh — Lightweight Rootless OCI via uDocker + PRoot
            # ==============================================================================
            # WHY uDOCKER + PROOT ON ANDROID 7+?
            # uDocker is a Python-based OCI container tool designed for non-root HPC and
            # Android Termux environments. It pulls standard multi-arch images from Docker
            # Hub / GHCR and executes them with `proot` (ptrace filesystem virtualization)
            # — zero root, zero VM memory overhead, direct access to Android storage!
            # ==============================================================================
            set -euo pipefail

            WORK_DIR="${'$'}HOME/.termuxdock"
            export UDOCKER_DIR="${'$'}WORK_DIR/udocker"

            echo "[1/4] Updating Termux repositories and installing rootless OCI dependencies..."
            pkg update -y
            pkg install -y \
                proot \
                python \
                python-pip \
                curl \
                tar \
                jq \
                termux-api

            mkdir -p "${'$'}UDOCKER_DIR"

            echo "[2/4] Installing uDocker in Termux user environment..."
            pip install --upgrade udocker

            echo "[3/4] Configuring uDocker to use Termux's native ARM64 PRoot engine..."
            # LEARNING NOTE:
            # By default, uDocker downloads x86 binaries for PRoot. On Android ARM64 we
            # explicitly point uDocker at Termux's native `${'$'}PREFIX/bin/proot` binary.
            export UDOCKER_USE_PROOT_EXECUTABLE="${'$'}PREFIX/bin/proot"
            udocker --allow-root install || udocker install

            echo "[4/4] Creating `tdocker` helper wrapper for consistent CLI commands..."
            cat > "${'$'}PREFIX/bin/tdocker" <<EOF
            #!/data/data/com.termux/files/usr/bin/bash
            export UDOCKER_DIR="${'$'}HOME/.termuxdock/udocker"
            export UDOCKER_USE_PROOT_EXECUTABLE="${'$'}PREFIX/bin/proot"
            exec udocker "${'$'}@"
            EOF
            chmod +x "${'$'}PREFIX/bin/tdocker"

            echo "[OK] Rootless uDocker + PRoot runtime ready for ARM64 containers!"
            udocker version || true
        """.trimIndent()
    }

    private fun generateAiGatewayDeployScript(config: GatewayConfig): GeneratedScript {
        val isQemu = config.engineMode == RootlessEngineMode.QEMU_ALPINE_DOCKER
        val content = if (isQemu) {
            """
                #!/data/data/com.termux/files/usr/bin/bash
                # ==============================================================================
                # 02_deploy_ai_gateway.sh — Pull & Run Multi-Arch ARM64 AI Gateway Container
                # ==============================================================================
                # Container Image : ${config.imageName}
                # Target Platform : ${config.targetPlatform}
                # Persistent Data : Android Storage (SAF) -> Termux shared storage -> Container
                # Auto-Restart    : --restart unless-stopped + Docker native HEALTHCHECK
                # ==============================================================================
                set -euo pipefail

                CONTAINER_NAME="${config.containerName}"
                IMAGE="${config.imageName}"
                PLATFORM="${config.targetPlatform}"
                PORT="${config.gatewayPort}"
                HEALTH_PATH="${config.healthEndpointPath}"
                MEM_LIMIT="${config.memoryLimitMb}m"
                CPU_LIMIT="${config.cpuCoresLimit}"

                # Persistent Android Storage folders bridged via `termux-setup-storage` & 9p
                HOST_STORAGE="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"
                VM_MODELS_DIR="/mnt/android_storage/models"
                VM_OUTPUTS_DIR="/mnt/android_storage/outputs"

                mkdir -p "${'$'}HOST_STORAGE/models" "${'$'}HOST_STORAGE/outputs" "${'$'}HOST_STORAGE/config"

                # Write an educational docker-compose.yml snapshot for reference & portability
                cat > "${'$'}HOST_STORAGE/config/docker-compose.yml" <<YAML
                # Auto-generated by TermuxDock (ARM64 Rootless AI Gateway)
                services:
                  ${config.containerName}:
                    image: ${config.imageName}
                    container_name: ${config.containerName}
                    platform: ${config.targetPlatform}
                    restart: unless-stopped
                    ports:
                      - "127.0.0.1:${config.gatewayPort}:${config.gatewayPort}"
                    volumes:
                      - /mnt/android_storage/models:${config.modelsContainerPath}:rw
                      - /mnt/android_storage/outputs:${config.outputsContainerPath}:rw
                    deploy:
                      resources:
                        limits:
                          cpus: "${config.cpuCoresLimit}"
                          memory: ${config.memoryLimitMb}M
                    healthcheck:
                      test: ["CMD", "curl", "-fsS", "http://127.0.0.1:${config.gatewayPort}${config.healthEndpointPath}"]
                      interval: ${config.healthIntervalSec}s
                      timeout: 5s
                      retries: ${config.maxFailedProbesBeforeRestart}
                YAML

                echo "[1/4] Pulling multi-architecture image (${'$'}PLATFORM): ${'$'}IMAGE"
                tdocker pull --platform "${'$'}PLATFORM" "${'$'}IMAGE"

                echo "[2/4] Removing any previous instance of '${'$'}CONTAINER_NAME'..."
                tdocker rm -f "${'$'}CONTAINER_NAME" 2>/dev/null || true

                echo "[3/4] Starting AI Gateway container with persistent volumes & health check..."
                # LEARNING NOTE:
                # - `--restart unless-stopped` ensures Docker automatically restarts the gateway
                #   if it crashes or when the VM reboots via Termux:Boot.
                # - Binding to `127.0.0.1:${'$'}PORT` keeps your AI gateway private to this device.
                tdocker run -d \
                    --name "${'$'}CONTAINER_NAME" \
                    --platform "${'$'}PLATFORM" \
                    --restart unless-stopped \
                    --memory "${'$'}MEM_LIMIT" \
                    --cpus "${'$'}CPU_LIMIT" \
                    -p "127.0.0.1:${'$'}PORT:${'$'}PORT" \
                    -v "${'$'}VM_MODELS_DIR:${config.modelsContainerPath}:rw" \
                    -v "${'$'}VM_OUTPUTS_DIR:${config.outputsContainerPath}:rw" \
                    -e PORT="${'$'}PORT" \
                    -e TZ="UTC" \
                    --health-cmd="curl -fsS http://127.0.0.1:${'$'}PORT${'$'}HEALTH_PATH || exit 1" \
                    --health-interval="${config.healthIntervalSec}s" \
                    --health-retries="${config.maxFailedProbesBeforeRestart}" \
                    "${'$'}IMAGE"

                echo "[4/4] Verifying container status..."
                tdocker ps --filter "name=${'$'}CONTAINER_NAME"

                if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1; then
                    termux-notification \
                        --id "termuxdock-gateway" \
                        --title "AI Gateway Deployed" \
                        --content "${'$'}CONTAINER_NAME listening on 127.0.0.1:${'$'}PORT" || true
                fi
            """.trimIndent()
        } else {
            """
                #!/data/data/com.termux/files/usr/bin/bash
                # ==============================================================================
                # 02_deploy_ai_gateway.sh — Pull & Run ARM64 AI Gateway via uDocker (PRoot)
                # ==============================================================================
                # Container Image : ${config.imageName}
                # Target Platform : ${config.targetPlatform}
                # Persistent Data : Android SAF Folder -> ~/storage/shared/${config.termuxStorageSubfolder}
                # ==============================================================================
                set -euo pipefail

                export UDOCKER_DIR="${'$'}HOME/.termuxdock/udocker"
                export UDOCKER_USE_PROOT_EXECUTABLE="${'$'}PREFIX/bin/proot"

                CONTAINER_NAME="${config.containerName}"
                IMAGE="${config.imageName}"
                PORT="${config.gatewayPort}"
                HOST_STORAGE="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"
                MODELS_DIR="${'$'}HOST_STORAGE/models"
                OUTPUTS_DIR="${'$'}HOST_STORAGE/outputs"

                mkdir -p "${'$'}MODELS_DIR" "${'$'}OUTPUTS_DIR" "${'$'}HOST_STORAGE/config"

                echo "[1/4] Pulling ARM64 multi-arch OCI image: ${'$'}IMAGE"
                udocker pull --platform="${config.targetPlatform}" "${'$'}IMAGE"

                echo "[2/4] Recreating rootless container '${'$'}CONTAINER_NAME'..."
                udocker rm "${'$'}CONTAINER_NAME" 2>/dev/null || true
                udocker create --name="${'$'}CONTAINER_NAME" "${'$'}IMAGE"

                echo "[3/4] Setting PRoot execution mode (P1 = fastest rootless syscall translation)..."
                udocker setup --execmode=P1 "${'$'}CONTAINER_NAME"

                echo "[4/4] Launching AI Gateway container with persistent Android volumes..."
                # LEARNING NOTE:
                # uDocker mounts Android shared storage directories via `-v HOST:CONTAINER`
                # and shares the Termux network namespace, so port ${'$'}PORT is immediately
                # reachable on 127.0.0.1:${'$'}PORT!
                nohup udocker run \
                    -v "${'$'}MODELS_DIR:${config.modelsContainerPath}" \
                    -v "${'$'}OUTPUTS_DIR:${config.outputsContainerPath}" \
                    -e PORT="${'$'}PORT" \
                    "${'$'}CONTAINER_NAME" \
                    > "${'$'}OUTPUTS_DIR/gateway-container.log" 2>&1 &

                echo "${'$'}!" > "${'$'}HOME/.termuxdock/gateway.pid"
                echo "[OK] Launched ${'$'}CONTAINER_NAME (PID ${'$'}(cat "${'$'}HOME/.termuxdock/gateway.pid")) on 127.0.0.1:${'$'}PORT"

                if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1; then
                    termux-notification \
                        --id "termuxdock-gateway" \
                        --title "AI Gateway Running (uDocker)" \
                        --content "Listening on 127.0.0.1:${'$'}PORT" || true
                fi
            """.trimIndent()
        }

        return GeneratedScript(
            id = "02_deploy_ai_gateway",
            fileName = "02_deploy_ai_gateway.sh",
            title = "02 · Deploy ARM64 AI Gateway",
            subtitle = "Pulls ${config.imageName} (${config.targetPlatform}) & mounts SAF volumes",
            category = ScriptCategory.GATEWAY,
            language = "bash",
            learningHighlights = listOf(
                "Explicitly pins `--platform ${config.targetPlatform}` so multi-arch registries deliver native ARM64 binaries.",
                "Mounts persistent Android storage folders (`models/` & `outputs/`) so model weights survive container updates.",
                "Binds ports strictly to `127.0.0.1:${config.gatewayPort}` so the gateway is never exposed on public Wi-Fi."
            ),
            content = content,
            termuxRunCommand = "bash \"${config.termuxScriptsHostPath}/02_deploy_ai_gateway.sh\""
        )
    }

    private fun generateTermuxBootScript(config: GatewayConfig): GeneratedScript {
        val wakeLockBlock = if (config.enableWakeLock) {
            """
                # Acquire partial wake-lock so Android Doze mode does not freeze the container
                if command -v termux-wake-lock >/dev/null 2>&1; then
                    termux-wake-lock
                fi
            """.trimIndent()
        } else {
            "# Wake-lock disabled in configuration (Android Doze may pause background containers)."
        }

        val content = """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # 03_setup_termux_boot.sh — Auto-Start AI Gateway on Device Boot (Termux:Boot)
            # ==============================================================================
            # HOW TERMUX:BOOT WORKS:
            # 1. Install the Termux:Boot add-on app (F-Droid, signed with same key as Termux).
            # 2. Open Termux:Boot ONCE manually to register its Android BOOT_COMPLETED receiver.
            # 3. Every executable script inside ~/.termux/boot/ runs automatically at boot!
            # ==============================================================================
            set -euo pipefail

            BOOT_DIR="${'$'}HOME/.termux/boot"
            BOOT_SCRIPT="${'$'}BOOT_DIR/00-termuxdock-gateway.sh"
            mkdir -p "${'$'}BOOT_DIR"

            cat > "${'$'}BOOT_SCRIPT" <<'EOF'
            #!/data/data/com.termux/files/usr/bin/bash
            # Executed automatically by Termux:Boot after Android finishes booting
            set -euo pipefail

            WORK_DIR="${'$'}HOME/.termuxdock"
            STORAGE_ROOT="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}"
            LOG_FILE="${'$'}STORAGE_ROOT/outputs/boot.log"
            mkdir -p "${'$'}STORAGE_ROOT/outputs"

            exec >> "${'$'}LOG_FILE" 2>&1
            echo "=== [Termux:Boot] Startup triggered at ${'$'}(date -Iseconds) ==="

            $wakeLockBlock

            # Wait up to 45 seconds for network interface readiness after Android boot
            for i in ${'$'}(seq 1 15); do
                if ping -c 1 -W 2 1.1.1.1 >/dev/null 2>&1 || ip route | grep -q default; then
                    break
                fi
                sleep 3
            done

            # Start rootless container engine & AI Gateway container
            if [[ -x "${'$'}WORK_DIR/alpine-vm/start-vm.sh" ]]; then
                "${'$'}WORK_DIR/alpine-vm/start-vm.sh"
                sleep 12
                tdocker start "${config.containerName}" || true
            elif [[ -x "${'$'}WORK_DIR/bin/02_deploy_ai_gateway.sh" ]]; then
                bash "${'$'}WORK_DIR/bin/02_deploy_ai_gateway.sh"
            fi

            # Relaunch health watchdog and local Termux management Web UI
            if [[ -x "${'$'}WORK_DIR/bin/04_health_watchdog.sh" ]]; then
                nohup bash "${'$'}WORK_DIR/bin/04_health_watchdog.sh" >> "${'$'}STORAGE_ROOT/outputs/watchdog.log" 2>&1 &
                echo "${'$'}!" > "${'$'}WORK_DIR/watchdog.pid"
            fi

            if [[ -x "${'$'}WORK_DIR/bin/05_web_ui_server.py" ]]; then
                nohup python3 "${'$'}WORK_DIR/bin/05_web_ui_server.py" >> "${'$'}STORAGE_ROOT/outputs/webui.log" 2>&1 &
                echo "${'$'}!" > "${'$'}WORK_DIR/webui.pid"
            fi

            if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1; then
                termux-notification \
                    --id "termuxdock-boot" \
                    --title "TermuxDock Boot Complete" \
                    --content "AI Gateway (${config.containerName}) auto-started on port ${config.gatewayPort}." || true
            fi
            EOF

            chmod +x "${'$'}BOOT_SCRIPT"
            echo "[OK] Installed Termux:Boot startup script at: ${'$'}BOOT_SCRIPT"
            echo "[TIP] Remember to open the Termux:Boot app once and disable Android battery optimization for Termux."
        """.trimIndent()

        return GeneratedScript(
            id = "03_setup_termux_boot",
            fileName = "03_setup_termux_boot.sh",
            title = "03 · Termux:Boot Auto-Start",
            subtitle = "Creates ~/.termux/boot hook with wake-lock & network readiness wait",
            category = ScriptCategory.BOOT,
            language = "bash",
            learningHighlights = listOf(
                "Installs an executable script into ~/.termux/boot/ triggered automatically on Android BOOT_COMPLETED.",
                "Uses `termux-wake-lock` to prevent Android Doze from killing the background container runtime.",
                "Waits for network readiness before starting Docker/uDocker, watchdog, and Web UI."
            ),
            content = content,
            termuxRunCommand = "bash \"${config.termuxScriptsHostPath}/03_setup_termux_boot.sh\""
        )
    }

    private fun generateHealthWatchdogScript(config: GatewayConfig): GeneratedScript {
        val isQemu = config.engineMode == RootlessEngineMode.QEMU_ALPINE_DOCKER
        val restartCmd = if (isQemu) {
            """tdocker restart "${config.containerName}" || bash "${'$'}HOME/.termuxdock/bin/02_deploy_ai_gateway.sh""""
        } else {
            """
                if [[ -f "${'$'}HOME/.termuxdock/gateway.pid" ]]; then
                    kill "${'$'}(cat "${'$'}HOME/.termuxdock/gateway.pid")" 2>/dev/null || true
                fi
                bash "${'$'}HOME/.termuxdock/bin/02_deploy_ai_gateway.sh"
            """.trimIndent()
        }

        val content = """
            #!/data/data/com.termux/files/usr/bin/bash
            # ==============================================================================
            # 04_health_watchdog.sh — Container Health Check & Auto-Restart Daemon
            # ==============================================================================
            # Probe URL        : ${config.gatewayHealthUrl}
            # Check Interval   : ${config.healthIntervalSec} seconds
            # Failure Threshold: ${config.maxFailedProbesBeforeRestart} consecutive failures -> Auto-Restart
            # Notifications    : Termux:API (`termux-notification`)
            # ==============================================================================
            set -euo pipefail

            HEALTH_URL="${config.gatewayHealthUrl}"
            INTERVAL=${config.healthIntervalSec}
            MAX_FAILURES=${config.maxFailedProbesBeforeRestart}
            CONTAINER_NAME="${config.containerName}"
            LOG_DIR="${'$'}HOME/storage/shared/${config.termuxStorageSubfolder}/outputs"
            LOG_FILE="${'$'}LOG_DIR/health-events.log"
            mkdir -p "${'$'}LOG_DIR"

            FAIL_COUNT=0
            RESTART_COUNT=0
            LAST_STATE="UNKNOWN"

            log_event() {
                echo "[${'$'}(date '+%Y-%m-%d %H:%M:%S')] ${'$'}1" | tee -a "${'$'}LOG_FILE"
                # Keep log file compact (rotate if > 2000 lines)
                if [[ -f "${'$'}LOG_FILE" ]] && [[ "${'$'}(wc -l < "${'$'}LOG_FILE")" -gt 2000 ]]; then
                    tail -n 500 "${'$'}LOG_FILE" > "${'$'}LOG_FILE.tmp" && mv "${'$'}LOG_FILE.tmp" "${'$'}LOG_FILE"
                fi
            }

            notify_status() {
                local title="${'$'}1"
                local body="${'$'}2"
                if [[ "${config.enableTermuxApiNotifications}" == "true" ]] && command -v termux-notification >/dev/null 2>&1; then
                    termux-notification \
                        --id "termuxdock-health" \
                        --title "${'$'}title" \
                        --content "${'$'}body" || true
                fi
            }

            log_event "Health watchdog started for ${'$'}CONTAINER_NAME -> ${'$'}HEALTH_URL (every ${'$'}{INTERVAL}s)"

            while true; do
                HTTP_CODE="${'$'}(curl -sS -o /dev/null -w '%{http_code}' --max-time 5 "${'$'}HEALTH_URL" || echo "000")"

                if [[ "${'$'}HTTP_CODE" -ge 200 && "${'$'}HTTP_CODE" -lt 400 ]]; then
                    if [[ "${'$'}LAST_STATE" != "HEALTHY" ]]; then
                        log_event "[HEALTHY] HTTP ${'$'}HTTP_CODE from ${'$'}HEALTH_URL"
                        notify_status "AI Gateway Healthy" "${'$'}CONTAINER_NAME responding (HTTP ${'$'}HTTP_CODE)."
                    fi
                    FAIL_COUNT=0
                    LAST_STATE="HEALTHY"
                else
                    FAIL_COUNT=${'$'}((FAIL_COUNT + 1))
                    LAST_STATE="UNHEALTHY"
                    log_event "[WARN] Health check failed (${'$'}FAIL_COUNT/${'$'}MAX_FAILURES) — HTTP ${'$'}HTTP_CODE"

                    if [[ "${'$'}FAIL_COUNT" -ge "${'$'}MAX_FAILURES" ]]; then
                        RESTART_COUNT=${'$'}((RESTART_COUNT + 1))
                        log_event "[RECOVERY] Threshold reached! Auto-restarting ${'$'}CONTAINER_NAME (restart #${'$'}RESTART_COUNT)..."
                        notify_status "Auto-Restarting Gateway" "${'$'}CONTAINER_NAME failed ${'$'}MAX_FAILURES checks. Restart #${'$'}RESTART_COUNT triggered."

                        $restartCmd

                        FAIL_COUNT=0
                        # Exponential backoff pause (max 90s) to avoid tight crash loops
                        BACKOFF=${'$'}((RESTART_COUNT * 15))
                        if [[ "${'$'}BACKOFF" -gt 90 ]]; then BACKOFF=90; fi
                        sleep "${'$'}BACKOFF"
                    fi
                fi

                sleep "${'$'}INTERVAL"
            done
        """.trimIndent()

        return GeneratedScript(
            id = "04_health_watchdog",
            fileName = "04_health_watchdog.sh",
            title = "04 · Health Watchdog & Auto-Restart",
            subtitle = "Polls ${config.gatewayHealthUrl} every ${config.healthIntervalSec}s with Termux:API alerts",
            category = ScriptCategory.MONITOR,
            language = "bash",
            learningHighlights = listOf(
                "Uses `curl --max-time 5` to probe HTTP 2xx/3xx health codes without hanging.",
                "Implements consecutive failure thresholds and capped exponential backoff to prevent battery-draining crash loops.",
                "Automatically rotates logs inside persistent Android storage (`outputs/health-events.log`)."
            ),
            content = content,
            termuxRunCommand = "bash \"${config.termuxScriptsHostPath}/04_health_watchdog.sh\""
        )
    }
}

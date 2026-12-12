#!/usr/bin/env bash
set -euo pipefail
sudo apt update
sudo apt install -y adb pipx git curl python3
pipx install aider-chat
install -Dm755 "$(dirname "$0")/genesis-developer" "$HOME/.local/bin/genesis-developer"
echo "Listo. Ejecuta ~/.local/bin/genesis-developer /ruta/al/proyecto"

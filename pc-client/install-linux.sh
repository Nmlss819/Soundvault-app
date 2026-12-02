#!/usr/bin/env bash
set -euo pipefail

PHONE_IP="${1:-192.168.1.100}"
HTTP_PORT="${2:-8767}"
PCM_PORT="${3:-8766}"

INSTALL_DIR="$HOME/.local/share/soundvault-pc"
BIN_DIR="$HOME/.local/bin"
DESKTOP_DIR="$HOME/.local/share/applications"

echo "==> Installing SoundVault PC Edition for Linux (PipeWire / PulseAudio)..."

if command -v apt-get >/dev/null 2>&1; then
  sudo apt-get update -qq
  sudo apt-get install -y python3 python3-venv python3-tk libportaudio2 pulseaudio-utils curl
elif command -v dnf >/dev/null 2>&1; then
  sudo dnf install -y python3 python3-tkinter portaudio pulseaudio-utils curl
elif command -v pacman >/dev/null 2>&1; then
  sudo pacman -Sy --noconfirm python python-tk portaudio libpulse curl
fi

mkdir -p "$INSTALL_DIR" "$BIN_DIR" "$DESKTOP_DIR"

if curl -fsSL "http://${PHONE_IP}:${HTTP_PORT}/pc-receiver.py" -o "$INSTALL_DIR/soundvault_pc.py" 2>/dev/null; then
  echo "==> Downloaded pre-configured receiver from phone ($PHONE_IP)."
elif [ -f "./soundvault_pc.py" ]; then
  cp "./soundvault_pc.py" "$INSTALL_DIR/soundvault_pc.py"
else
  echo "Could not reach http://${PHONE_IP}:${HTTP_PORT}/pc-receiver.py."
  echo "Pass your phone IP as the first argument: bash install-linux.sh <PHONE_IP>"
  exit 1
fi

python3 -m venv "$INSTALL_DIR/venv"
"$INSTALL_DIR/venv/bin/pip" install --quiet --upgrade pip sounddevice

cat > "$BIN_DIR/soundvault-pc" <<EOF
#!/usr/bin/env bash
exec "$INSTALL_DIR/venv/bin/python" "$INSTALL_DIR/soundvault_pc.py" --host "$PHONE_IP" --pcm-port "$PCM_PORT" --http-port "$HTTP_PORT" "\$@"
EOF
chmod +x "$BIN_DIR/soundvault-pc"

cat > "$DESKTOP_DIR/soundvault-pc.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=SoundVault PC Edition
Comment=Wi-Fi Phone Mic & Soundboard for Linux Game Voice Chat
Exec=$BIN_DIR/soundvault-pc
Terminal=false
Categories=AudioVideo;Audio;
EOF

echo ""
echo "Installation complete!"
echo "  1. Run: soundvault-pc  (or launch 'SoundVault PC Edition' from your app menu)"
echo "  2. In Discord / Steam / Game VC, set Microphone = 'SoundVault_Phone_Mic'"

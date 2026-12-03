# SoundVault PC Edition v2.1 (Linux / Zorin OS, Windows, macOS)

Stream your Android **Phone Microphone** + **4,100+ Soundboard Effects** over Wi-Fi directly into **PC Game Voice Chat** (Discord, Steam, CS2, Valorant, Overwatch, Proton/Wine games, OBS).

## What's Fixed in v2.1
- **Zorin OS / Linux Virtual Mic Fix:** `SoundVault_Sink` & `SoundVault_Phone_Mic` are now created *before* PortAudio initializes so the virtual device shows up immediately on first launch.
- **Auto-Reconnect + Ping Diagnostics:** Automatic Wi-Fi drop recovery (`1.5s`), non-blocking frame queue on Android, soft clipping protection, **Test Wi-Fi Ping**, and **Refresh Devices** buttons.

## Sleek Installer Website
Open `pc-client/index.html` locally OR connect to `http://<phone-ip>:8767` while **PC Link** is active in SoundVault on your phone.

## Linux (PipeWire & PulseAudio — Zorin OS, Ubuntu, Fedora, Arch, SteamOS)
1. Start **PC Link** in SoundVault on your Android phone.
2. Install the `.deb` package (`SoundVault-PC-ZorinOS.deb` v2.1.0) or run:
   ```bash
   curl -fsSL http://<phone-ip>:8767/install-linux.sh | bash
   ```
3. Launch `soundvault-pc` from terminal or your application menu — it automatically creates a **`SoundVault_Phone_Mic`** virtual microphone via `pactl` (PipeWire/PulseAudio).
4. In Discord, Steam Voice, or your game's audio settings, set **Microphone = `SoundVault_Phone_Mic`**.

## Windows / macOS
1. Install [VB-Audio Virtual Cable](https://vb-audio.com/Cable/) (Windows) or [BlackHole](https://existential.audio/blackhole/) (macOS).
2. Run:
   ```bash
   pip install sounddevice
   python soundvault_pc.py --host <phone-ip>
   ```
   Or download a pre-configured script directly from `http://<phone-ip>:8767/pc-receiver.py`.
3. Pick **CABLE Input** in SoundVault PC, and set **CABLE Output** as your Microphone in game voice chat.

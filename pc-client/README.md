# SoundVault PC Edition v2.2 (Linux / Zorin OS, Windows, macOS)

Stream your Android **Phone Microphone** + **4,100+ Viral Myinstants Soundboard Effects** over Wi-Fi directly into **PC Game Voice Chat** (Discord, Steam, CS2, Valorant, Overwatch, Proton/Wine games, OBS).

## What's New in v2.2
- **Mobile-Matched PC Studio UI:** Same 4 menus (`Soundboard` + folders, `Viral Library` + categories, `Games FX`, `PC Mic & VC`) plus the synced bottom Floating Playback Bar (`Pause`, `Repeat`, `Mute + Volume`, `Stop All`).
- **Mobile-Only Isolated Mic Routing:** On Linux, streams PCM straight into `SoundVault_Sink` via `pacat` so zero PC desktop/speaker audio ever leaks into `SoundVault_Phone_Mic`.
- **Fixed Soundboard Pad Positions:** Playing any soundboard pad highlights it in place without reordering boxes.
- **Virality Order + Auto-Refresh:** Ranked by Myinstants viral charts with continuous background refresh.

## Sleek Installer Website
Open `pc-client/index.html` locally OR connect to `http://<phone-ip>:8767` while **PC Link** is active in SoundVault on your phone.

## Linux (PipeWire & PulseAudio — Zorin OS, Ubuntu, Fedora, Arch, SteamOS)
1. Start **PC Link** in SoundVault on your Android phone.
2. Install `SoundVault-PC-ZorinOS.deb` (v2.2.0) or run:
   ```bash
   curl -fsSL http://<phone-ip>:8767/install-linux.sh | bash
   ```
3. Launch `soundvault-pc` from terminal or your application menu — it automatically creates an isolated **`SoundVault_Phone_Mic`** virtual microphone via `pactl` + `pacat`.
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

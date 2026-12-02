# SoundVault PC Edition (Linux, Windows, macOS)

Stream your Android **Phone Microphone** + **Main-Menu Soundboard Effects** over Wi-Fi directly into **PC Game Voice Chat** (Discord, Steam, CS2, Valorant, Overwatch, Proton/Wine games, OBS).

## Sleek Installer Website
Open `pc-client/index.html` locally OR connect to `http://<phone-ip>:8767` while **PC Link** is active in SoundVault on your phone.

## Linux (PipeWire & PulseAudio — Ubuntu, Fedora, Arch, SteamOS)
1. Start **PC Link** in SoundVault on your Android phone.
2. Run the 1-line Linux installer from your phone's Wi-Fi server:
   ```bash
   curl -fsSL http://<phone-ip>:8767/install-linux.sh | bash
   ```
   *(Or run `./install-linux.sh <phone-ip>` from `pc-client/`.)*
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

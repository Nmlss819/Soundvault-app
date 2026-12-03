#!/usr/bin/env python3
"""
SoundVault PC Edition v2.2 — Mobile-Synced Studio, Viral Myinstants Feed & Wi-Fi Phone Mic
Supports Linux (PipeWire / PulseAudio isolated virtual mic via pacat), Windows (VB-Cable), and macOS.

Key fixes in v2.2:
- UI matches the mobile SoundVault Studio: 4-tab Navigation Rail (Soundboard, Viral Library, Games FX,
  PC Mic & VC) + synced bottom Floating Playback Bar (Pause/Resume, Repeat, Mute + Volume, Stop).
- Mobile-only mic isolation: on Linux, streams PCM directly into 'SoundVault_Sink' via pacat so zero
  PC speaker/desktop audio can ever loop or leak into 'SoundVault_Phone_Mic'.
- Fixed soundboard box positions: playing a sound highlights it cleanly without reordering boxes.
- Continuous YouTube-style Myinstants viral feed auto-refresh + manual Refresh Viral Feed.
"""

import argparse
import json
import os
import platform
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request

VERSION = "2.2.0"
SAMPLE_RATE = 44100
CHANNELS = 1
FRAME_BYTES = 1764  # 20ms at 44.1 kHz, 16-bit mono
IS_LINUX = platform.system() == "Linux"
IS_WINDOWS = platform.system() == "Windows"

LINUX_DIRECT_DEVICE = "__LINUX_PACAT_SOUNDVAULT_SINK__"

PAD_ACCENTS = [
    "#FF6337",
    "#00C4DC",
    "#F59E0B",
    "#10B981",
    "#A855F7",
    "#EC4899",
    "#3B82F6",
    "#84CC16",
]

CATEGORIES = [
    "All",
    "Trending & Viral",
    "Memes",
    "Sound Effects",
    "Games",
    "Reactions",
    "Anime & Manga",
    "Movies & TV",
    "Pranks",
    "Music",
    "TikTok Trends",
    "Sports",
]


def setup_linux_virtual_mic():
    """
    Creates a dedicated PulseAudio/PipeWire null sink ('SoundVault_Sink') and remapped virtual mic
    ('SoundVault_Virtual_Mic' / 'SoundVault_Phone_Mic'). Never sets SoundVault_Sink as the PC default
    speaker so desktop audio never leaks into your microphone.
    """
    if not IS_LINUX or not shutil.which("pactl"):
        return False
    try:
        existing_sinks = subprocess.check_output(["pactl", "list", "short", "sinks"], text=True)
        if "SoundVault_Sink" not in existing_sinks:
            subprocess.check_call(
                [
                    "pactl",
                    "load-module",
                    "module-null-sink",
                    "sink_name=SoundVault_Sink",
                    "rate=44100",
                    "channels=1",
                    'sink_properties=device.description="SoundVault_Mobile_Feed"',
                ],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        existing_sources = subprocess.check_output(["pactl", "list", "short", "sources"], text=True)
        if "SoundVault_Virtual_Mic" not in existing_sources:
            subprocess.check_call(
                [
                    "pactl",
                    "load-module",
                    "module-remap-source",
                    "master=SoundVault_Sink.monitor",
                    "source_name=SoundVault_Virtual_Mic",
                    'source_properties=device.description="SoundVault_Phone_Mic"',
                ],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        # Ensure SoundVault_Sink itself is unmuted and at 100% so phone audio reaches SoundVault_Phone_Mic
        subprocess.run(["pactl", "set-sink-mute", "SoundVault_Sink", "0"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        subprocess.run(["pactl", "set-sink-volume", "SoundVault_Sink", "100%"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return True
    except Exception:
        return False


# Initialize Linux virtual mic BEFORE PortAudio (sounddevice) caches device list
if IS_LINUX:
    setup_linux_virtual_mic()

try:
    import sounddevice as sd
except ImportError:
    sd = None


def reinit_audio_devices():
    """Re-creates Linux virtual mic if needed and scans available output targets."""
    if IS_LINUX:
        setup_linux_virtual_mic()
    if sd is not None:
        try:
            sd._terminate()
            sd._initialize()
        except Exception:
            pass
    return list_output_devices()


def list_output_devices():
    outputs = []
    if IS_LINUX and shutil.which("pacat"):
        outputs.append((LINUX_DIRECT_DEVICE, "SoundVault_Sink -> SoundVault_Phone_Mic (Direct Isolated Mic)"))
    if sd is not None:
        try:
            devices = sd.query_devices()
            for idx, dev in enumerate(devices):
                if dev["max_output_channels"] > 0:
                    outputs.append((idx, dev["name"]))
        except Exception:
            pass
    return outputs


def pick_default_virtual_device(outputs):
    for dev_id, _name in outputs:
        if dev_id == LINUX_DIRECT_DEVICE:
            return dev_id
    preferred_tokens = ["cable input", "soundvault_sink", "blackhole", "pulse", "pipewire"]
    for token in preferred_tokens:
        for dev_id, name in outputs:
            if token in name.lower():
                return dev_id
    return outputs[0][0] if outputs else None


def test_phone_connection(host, http_port):
    """Checks /ping and /status on the Android phone and returns (ok, summary_text)."""
    start = time.perf_counter()
    try:
        with urllib.request.urlopen(f"http://{host}:{http_port}/ping", timeout=3) as resp:
            ping_data = resp.read().decode("utf-8", errors="ignore").strip()
        latency_ms = int((time.perf_counter() - start) * 1000)
        mic_info = ""
        try:
            with urllib.request.urlopen(f"http://{host}:{http_port}/state", timeout=3) as sresp:
                st = json.loads(sresp.read().decode("utf-8"))
                mic_state = "LIVE" if st.get("isMicActive") else "STANDBY"
                muted = " (MUTED)" if st.get("isMicMuted") else ""
                clients = st.get("connectedClients", 0)
                mic_info = f" | Phone Mic: {mic_state}{muted} | Clients: {clients}"
        except Exception:
            pass
        return True, f"PING OK ({latency_ms}ms) {mic_info or ping_data}"
    except Exception as exc:
        return False, f"Ping failed ({exc}) — check phone Wi-Fi IP & Start PC Wi-Fi Link"


def _stream_pacat_loop(host, pcm_port, stop_event, on_status):
    setup_linux_virtual_mic()
    sock = socket.create_connection((host, pcm_port), timeout=5)
    sock.settimeout(4.0)
    sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)

    proc = subprocess.Popen(
        [
            "pacat",
            "-p",
            "--device=SoundVault_Sink",
            "--format=s16le",
            f"--rate={SAMPLE_RATE}",
            f"--channels={CHANNELS}",
            "--latency-msec=20",
            "--client-name=SoundVault_Mobile_Mic",
        ],
        stdin=subprocess.PIPE,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    on_status(f"LIVE (Mobile-Only) -> SoundVault_Phone_Mic via {host}:{pcm_port}")
    try:
        while not stop_event.is_set():
            if proc.poll() is not None:
                raise ConnectionError("pacat output stopped")
            data = sock.recv(FRAME_BYTES)
            if not data:
                raise ConnectionError("Phone closed Wi-Fi audio stream.")
            proc.stdin.write(data)
            proc.stdin.flush()
    finally:
        try:
            sock.close()
        except Exception:
            pass
        try:
            proc.terminate()
            proc.wait(timeout=1.5)
        except Exception:
            try:
                proc.kill()
            except Exception:
                pass


def _stream_sounddevice_loop(host, pcm_port, device_idx, stop_event, on_status):
    if sd is None:
        raise RuntimeError("Missing 'sounddevice'. Run: pip install sounddevice")
    sock = socket.create_connection((host, pcm_port), timeout=5)
    sock.settimeout(4.0)
    sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)

    on_status(f"LIVE (Mobile-Only) -> Audio Device #{device_idx} via {host}:{pcm_port}")
    try:
        with sd.RawOutputStream(
            samplerate=SAMPLE_RATE,
            channels=CHANNELS,
            dtype="int16",
            device=device_idx,
            blocksize=882,
            latency="low",
        ) as out_stream:
            while not stop_event.is_set():
                buf = bytearray()
                while len(buf) < FRAME_BYTES and not stop_event.is_set():
                    chunk = sock.recv(FRAME_BYTES - len(buf))
                    if not chunk:
                        raise ConnectionError("Phone closed Wi-Fi audio stream.")
                    buf.extend(chunk)
                if buf and not stop_event.is_set():
                    out_stream.write(bytes(buf))
    finally:
        try:
            sock.close()
        except Exception:
            pass


def stream_audio_worker(host, pcm_port, device_target, stop_event, on_status):
    attempt = 0
    while not stop_event.is_set():
        attempt += 1
        try:
            prefix = "Connecting" if attempt == 1 else f"Reconnecting (#{attempt})"
            on_status(f"{prefix} to {host}:{pcm_port}...")
            if device_target == LINUX_DIRECT_DEVICE:
                _stream_pacat_loop(host, pcm_port, stop_event, on_status)
            else:
                _stream_sounddevice_loop(host, pcm_port, device_target, stop_event, on_status)
            attempt = 0
        except Exception as exc:
            if stop_event.is_set():
                break
            on_status(f"Wi-Fi interrupted ({exc}) — auto-reconnecting in 1.5s...")
            for _ in range(15):
                if stop_event.is_set():
                    break
                time.sleep(0.1)


def http_get_json(host, port, path_and_query, timeout=4):
    url = f"http://{host}:{port}{path_and_query}"
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def run_gui(default_host, default_pcm_port, default_http_port):
    import tkinter as tk
    from tkinter import ttk

    if IS_LINUX:
        setup_linux_virtual_mic()

    BG_DARK = "#0E1017"
    BG_RAIL = "#141824"
    SURFACE_CARD = "#161924"
    SURFACE_TILE = "#1C2130"
    SURFACE_ELEV = "#222738"
    CORAL = "#FF6337"
    CYAN = "#00E5FF"
    GREEN = "#3DDC97"
    TEXT_PRI = "#F4F6FA"
    TEXT_SEC = "#9EA8C2"

    root = tk.Tk()
    root.title(f"SoundVault Studio v{VERSION} — PC Edition")
    root.geometry("1080x760")
    root.minsize(840, 620)
    root.configure(bg=BG_DARK)

    outputs = reinit_audio_devices()

    host_var = tk.StringVar(value=default_host)
    pcm_port_var = tk.StringVar(value=str(default_pcm_port))
    http_port_var = tk.StringVar(value=str(default_http_port))
    device_var = tk.StringVar()
    search_var = tk.StringVar(value="")

    status_var = tk.StringVar(value="Enter Phone Wi-Fi IP from SoundVault PC Mic tab and click Connect.")
    live_badge_var = tk.StringVar(value="STANDBY")
    diag_var = tk.StringVar(value="Phone Mic waiting for connection (Mobile Audio -> PC Mic only)")
    float_title_var = tk.StringVar(value="Ready — click any sound pad")
    vol_pct_var = tk.StringVar(value="100%")

    state = {
        "tab": "soundboard",
        "folder_id": "__ALL__",
        "category": "All",
        "folders": [],
        "sounds": [],
        "sound_ids_sig": None,
        "active_playing_ids": set(),
        "is_paused": False,
        "loop_mode": False,
        "volume": 1.0,
        "last_pre_mute_vol": 1.0,
        "pitch_rate": 1.0,
        "overlap_mode": True,
        "monitor_phone": False,
        "mic_muted": False,
        "mix_sfx": True,
        "mic_gain": 1.35,
        "sfx_gain": 0.90,
        "connected_to_phone": False,
        "last_viral_auto_refresh": time.time(),
    }

    device_map = {}
    stop_event = threading.Event()
    worker_thread = None
    pad_widgets = {}  # sound_id -> (frame, badge_lbl)
    nav_buttons = {}
    folder_btn_refs = {}
    cat_btn_refs = {}
    suppress_slider_send = False

    def set_status(msg):
        root.after(0, lambda m=msg: status_var.set(m))

    def send_control(key, val):
        def _bg():
            try:
                q = urllib.parse.urlencode({"key": key, "val": str(val)})
                http_get_json(host_var.get().strip(), http_port_var.get().strip(), f"/control?{q}", timeout=2)
            except Exception:
                pass
        threading.Thread(target=_bg, daemon=True).start()

    def trigger_pad(sound_id):
        def _bg():
            try:
                q = urllib.parse.urlencode({"id": sound_id})
                http_get_json(host_var.get().strip(), http_port_var.get().strip(), f"/play?{q}", timeout=2)
            except Exception as exc:
                set_status(f"Play failed: {exc}")
        threading.Thread(target=_bg, daemon=True).start()

    def toggle_favorite(sound_id, btn_widget):
        def _bg():
            try:
                q = urllib.parse.urlencode({"id": sound_id})
                res = http_get_json(host_var.get().strip(), http_port_var.get().strip(), f"/toggle-favorite?{q}", timeout=3)
                is_fav = bool(res.get("isFavorite"))
                root.after(0, lambda: btn_widget.config(text="♥" if is_fav else "♡", fg=CORAL if is_fav else TEXT_SEC))
            except Exception:
                pass
        threading.Thread(target=_bg, daemon=True).start()

    def stop_all_remote():
        def _bg():
            try:
                http_get_json(host_var.get().strip(), http_port_var.get().strip(), "/stop", timeout=2)
            except Exception:
                pass
        threading.Thread(target=_bg, daemon=True).start()

    def refresh_viral_feed(show_status=True):
        if show_status:
            set_status("Refreshing Myinstants viral charts on phone...")

        def _bg():
            try:
                http_get_json(host_var.get().strip(), http_port_var.get().strip(), "/refresh-viral", timeout=5)
                time.sleep(1.1)
                if state["tab"] == "library":
                    load_current_tab_sounds(force=True)
                if show_status:
                    set_status("Viral feed refreshed from Myinstants!")
            except Exception as exc:
                if show_status:
                    set_status(f"Viral refresh pending ({exc})")

        threading.Thread(target=_bg, daemon=True).start()

    # ==================== LAYOUT SKELETON ====================
    shell = tk.Frame(root, bg=BG_DARK)
    shell.pack(fill="both", expand=True)

    # Left Navigation Rail (matching mobile app 4 destinations)
    rail = tk.Frame(shell, bg=BG_RAIL, width=148, padx=10, pady=14)
    rail.pack(side="left", fill="y")
    rail.pack_propagate(False)

    logo_box = tk.Frame(rail, bg=CORAL, padx=10, pady=8)
    logo_box.pack(fill="x", pady=(0, 14))
    tk.Label(logo_box, text="SoundVault", fg="#FFFFFF", bg=CORAL, font=("Segoe UI", 12, "bold")).pack(anchor="w")
    tk.Label(logo_box, text=f"Studio v{VERSION}", fg="#FFE6DF", bg=CORAL, font=("Segoe UI", 9)).pack(anchor="w")

    # Right side container: Top Header + Tab Content + Docked Floating Bar
    content_col = tk.Frame(shell, bg=BG_DARK)
    content_col.pack(side="left", fill="both", expand=True)

    # Top studio header bar
    header = tk.Frame(content_col, bg=SURFACE_CARD, padx=16, pady=10)
    header.pack(fill="x", padx=12, pady=(10, 6))

    header_title_lbl = tk.Label(header, text="Soundboard", fg=TEXT_PRI, bg=SURFACE_CARD, font=("Segoe UI", 16, "bold"))
    header_title_lbl.pack(side="left")

    live_pill = tk.Label(
        header,
        textvariable=live_badge_var,
        fg="#081410",
        bg=TEXT_SEC,
        font=("Consolas", 9, "bold"),
        padx=10,
        pady=4,
    )
    live_pill.pack(side="right", padx=(8, 0))

    header_connect_btn = tk.Button(
        header,
        text="Connect Phone Mic",
        bg=CYAN,
        fg="#061419",
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=5,
        relief="flat",
        cursor="hand2",
    )
    header_connect_btn.pack(side="right")

    # Body container for active tab panels + shared pad grid
    tab_area = tk.Frame(content_col, bg=BG_DARK)
    tab_area.pack(fill="both", expand=True, padx=12, pady=(2, 6))

    # ==================== TAB SUB-HEADERS ====================
    # 1. Soundboard subheader (Folders + Refresh)
    sb_bar = tk.Frame(tab_area, bg=SURFACE_CARD, padx=12, pady=10)
    sb_top = tk.Frame(sb_bar, bg=SURFACE_CARD)
    sb_top.pack(fill="x", pady=(0, 6))
    tk.Label(sb_top, text="FOLDERS", fg=TEXT_SEC, bg=SURFACE_CARD, font=("Consolas", 9, "bold")).pack(side="left")
    tk.Button(
        sb_top,
        text="↻ Pull / Refresh Pads",
        bg=SURFACE_ELEV,
        fg=CYAN,
        font=("Segoe UI", 9, "bold"),
        padx=10,
        pady=3,
        relief="flat",
        cursor="hand2",
        command=lambda: refresh_all_data(),
    ).pack(side="right")
    folder_chips_frame = tk.Frame(sb_bar, bg=SURFACE_CARD)
    folder_chips_frame.pack(fill="x")

    # 2. Viral Library subheader (Search + Myinstants Categories + Refresh Viral Feed)
    lib_bar = tk.Frame(tab_area, bg=SURFACE_CARD, padx=12, pady=10)
    lib_search_row = tk.Frame(lib_bar, bg=SURFACE_CARD)
    lib_search_row.pack(fill="x", pady=(0, 8))
    tk.Label(lib_search_row, text="Myinstants Viral:", fg=TEXT_SEC, bg=SURFACE_CARD, font=("Segoe UI", 9, "bold")).pack(side="left")
    lib_search_entry = tk.Entry(
        lib_search_row,
        textvariable=search_var,
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        insertbackground=TEXT_PRI,
        relief="flat",
        font=("Segoe UI", 10),
    )
    lib_search_entry.pack(side="left", fill="x", expand=True, padx=8, ipady=4)
    tk.Button(
        lib_search_row,
        text="Search",
        bg=CORAL,
        fg="#FFFFFF",
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=lambda: load_current_tab_sounds(force=True),
    ).pack(side="left", padx=(0, 6))
    tk.Button(
        lib_search_row,
        text="↻ Refresh Viral Feed",
        bg=CYAN,
        fg="#061419",
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=lambda: refresh_viral_feed(show_status=True),
    ).pack(side="left")
    cat_chips_frame1 = tk.Frame(lib_bar, bg=SURFACE_CARD)
    cat_chips_frame1.pack(fill="x", pady=(0, 4))
    cat_chips_frame2 = tk.Frame(lib_bar, bg=SURFACE_CARD)
    cat_chips_frame2.pack(fill="x")

    # 3. Games FX subheader
    games_bar = tk.Frame(tab_area, bg=SURFACE_CARD, padx=14, pady=12)
    tk.Label(games_bar, text="Game VC & Audio FX", fg=TEXT_PRI, bg=SURFACE_CARD, font=("Segoe UI", 11, "bold")).pack(anchor="w")
    tk.Label(
        games_bar,
        text="Adjust live sound pitch, poly/solo layering, and phone speaker monitoring. Tap any pad below to fire into VC.",
        fg=TEXT_SEC,
        bg=SURFACE_CARD,
        font=("Segoe UI", 9),
    ).pack(anchor="w", pady=(2, 8))
    games_ctrl_row = tk.Frame(games_bar, bg=SURFACE_CARD)
    games_ctrl_row.pack(fill="x")

    def make_ctrl_btn(parent, text, cmd, bg=SURFACE_ELEV, fg=TEXT_PRI):
        b = tk.Button(parent, text=text, bg=bg, fg=fg, font=("Segoe UI", 9, "bold"), padx=11, pady=5, relief="flat", cursor="hand2", command=cmd)
        b.pack(side="left", padx=(0, 8))
        return b

    pitch_075_btn = make_ctrl_btn(games_ctrl_row, "Pitch 0.75x", lambda: send_control("pitch", "0.75"))
    pitch_100_btn = make_ctrl_btn(games_ctrl_row, "Pitch 1.0x", lambda: send_control("pitch", "1.0"))
    pitch_125_btn = make_ctrl_btn(games_ctrl_row, "Pitch 1.25x", lambda: send_control("pitch", "1.25"))
    overlap_btn = make_ctrl_btn(games_ctrl_row, "Poly Layering: ON", lambda: send_control("overlap", "toggle"))
    monitor_btn = make_ctrl_btn(games_ctrl_row, "Phone Speaker: OFF", lambda: send_control("monitorPhone", "toggle"))

    # 4. PC Mic & VC panel
    mic_panel = tk.Frame(tab_area, bg=SURFACE_CARD, padx=16, pady=14)

    dir_banner = tk.Frame(mic_panel, bg="#132520", padx=12, pady=8)
    dir_banner.pack(fill="x", pady=(0, 12))
    tk.Label(
        dir_banner,
        text="MOBILE-ONLY MIC ROUTING: Phone Mic + Soundboard  --->  PC Virtual Mic (Zero PC desktop audio pulled)",
        fg=GREEN,
        bg="#132520",
        font=("Consolas", 9, "bold"),
    ).pack(anchor="w")

    net_row = tk.Frame(mic_panel, bg=SURFACE_CARD)
    net_row.pack(fill="x", pady=4)
    tk.Label(net_row, text="Phone Wi-Fi IP:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    tk.Entry(net_row, textvariable=host_var, width=16, bg=SURFACE_ELEV, fg=TEXT_PRI, insertbackground=TEXT_PRI, relief="flat").pack(side="left", padx=8, ipady=4)
    tk.Label(net_row, text="PCM Port:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    tk.Entry(net_row, textvariable=pcm_port_var, width=6, bg=SURFACE_ELEV, fg=TEXT_PRI, insertbackground=TEXT_PRI, relief="flat").pack(side="left", padx=6, ipady=4)
    tk.Label(net_row, text="Web Port:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    tk.Entry(net_row, textvariable=http_port_var, width=6, bg=SURFACE_ELEV, fg=TEXT_PRI, insertbackground=TEXT_PRI, relief="flat").pack(side="left", padx=6, ipady=4)

    dev_row = tk.Frame(mic_panel, bg=SURFACE_CARD)
    dev_row.pack(fill="x", pady=8)
    tk.Label(dev_row, text="PC Virtual Mic Output:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    combo = ttk.Combobox(dev_row, textvariable=device_var, values=[], state="readonly", width=48)
    combo.pack(side="left", padx=8)

    def apply_device_list(devs):
        nonlocal device_map
        device_map = {}
        labels = []
        for dev_id, name in devs:
            tag = "[Linux Direct]" if dev_id == LINUX_DIRECT_DEVICE else f"[{dev_id}]"
            lbl = f"{tag} {name}"
            device_map[lbl] = dev_id
            labels.append(lbl)
        combo["values"] = labels
        best = pick_default_virtual_device(devs)
        if best is not None:
            for lbl, dev_id in device_map.items():
                if dev_id == best:
                    device_var.set(lbl)
                    return
        if labels:
            device_var.set(labels[0])

    apply_device_list(outputs)

    def handle_refresh_devices():
        new_devs = reinit_audio_devices()
        apply_device_list(new_devs)
        set_status(f"Rescanned virtual mic outputs ({len(new_devs)} available).")

    tk.Button(
        dev_row,
        text="Refresh Devices",
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        padx=10,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=handle_refresh_devices,
    ).pack(side="left")

    action_row = tk.Frame(mic_panel, bg=SURFACE_CARD)
    action_row.pack(fill="x", pady=(4, 10))
    mic_connect_btn = tk.Button(
        action_row,
        text="Connect Phone Mic & VC",
        bg=CYAN,
        fg="#061419",
        font=("Segoe UI", 10, "bold"),
        padx=14,
        pady=6,
        relief="flat",
        cursor="hand2",
    )
    mic_connect_btn.pack(side="left")

    def handle_test_ping():
        host = host_var.get().strip()
        port = http_port_var.get().strip()
        set_status(f"Pinging {host}:{port}...")

        def _ping():
            _ok, summary = test_phone_connection(host, port)
            set_status(summary)

        threading.Thread(target=_ping, daemon=True).start()

    tk.Button(
        action_row,
        text="Test Wi-Fi Ping",
        bg=SURFACE_ELEV,
        fg=CYAN,
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=6,
        relief="flat",
        cursor="hand2",
        command=handle_test_ping,
    ).pack(side="left", padx=8)

    mic_mute_btn = tk.Button(
        action_row,
        text="Mute Phone Mic: OFF",
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=6,
        relief="flat",
        cursor="hand2",
        command=lambda: send_control("micMute", "toggle"),
    )
    mic_mute_btn.pack(side="left", padx=(0, 8))

    mix_sfx_btn = tk.Button(
        action_row,
        text="Soundboard -> PC: ON",
        bg=SURFACE_ELEV,
        fg=GREEN,
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=6,
        relief="flat",
        cursor="hand2",
        command=lambda: send_control("mixSfx", "toggle"),
    )
    mix_sfx_btn.pack(side="left")

    # VU Meter + Gains
    tk.Label(mic_panel, text="Live Phone Mic Input Level (from Mobile Mic)", fg=TEXT_SEC, bg=SURFACE_CARD, font=("Segoe UI", 9)).pack(anchor="w")
    vu_canvas = tk.Canvas(mic_panel, height=14, bg="#090B10", highlightthickness=1, highlightbackground="#282E44")
    vu_canvas.pack(fill="x", pady=(4, 6))
    vu_bar = vu_canvas.create_rectangle(0, 0, 0, 14, fill=GREEN, width=0)

    tk.Label(mic_panel, textvariable=diag_var, fg=CYAN, bg=SURFACE_CARD, font=("Consolas", 9)).pack(anchor="w", pady=(0, 10))

    gain_row = tk.Frame(mic_panel, bg=SURFACE_CARD)
    gain_row.pack(fill="x")
    tk.Label(gain_row, text="Phone Mic Gain:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    mic_gain_scale = tk.Scale(
        gain_row,
        from_=25,
        to=250,
        orient="horizontal",
        bg=SURFACE_CARD,
        fg=TEXT_PRI,
        highlightthickness=0,
        troughcolor=SURFACE_ELEV,
        activebackground=CYAN,
        command=lambda v: None if suppress_slider_send else send_control("micGain", f"{float(v)/100.0:.2f}"),
    )
    mic_gain_scale.set(135)
    mic_gain_scale.pack(side="left", fill="x", expand=True, padx=(8, 16))

    tk.Label(gain_row, text="Soundboard Gain:", fg=TEXT_PRI, bg=SURFACE_CARD).pack(side="left")
    sfx_gain_scale = tk.Scale(
        gain_row,
        from_=25,
        to=200,
        orient="horizontal",
        bg=SURFACE_CARD,
        fg=TEXT_PRI,
        highlightthickness=0,
        troughcolor=SURFACE_ELEV,
        activebackground=CORAL,
        command=lambda v: None if suppress_slider_send else send_control("sfxGain", f"{float(v)/100.0:.2f}"),
    )
    sfx_gain_scale.set(90)
    sfx_gain_scale.pack(side="left", fill="x", expand=True, padx=8)

    tk.Label(mic_panel, textvariable=status_var, fg=TEXT_SEC, bg=SURFACE_CARD, font=("Consolas", 9)).pack(anchor="w", pady=(10, 0))

    # ==================== SHARED SCROLLABLE PAD GRID ====================
    grid_container = tk.Frame(tab_area, bg=BG_DARK)
    canvas = tk.Canvas(grid_container, bg=BG_DARK, highlightthickness=0)
    scrollbar = ttk.Scrollbar(grid_container, orient="vertical", command=canvas.yview)
    pads_frame = tk.Frame(canvas, bg=BG_DARK)
    pads_window = canvas.create_window((0, 0), window=pads_frame, anchor="nw")
    canvas.configure(yscrollcommand=scrollbar.set)
    canvas.pack(side="left", fill="both", expand=True)
    scrollbar.pack(side="right", fill="y")

    pads_frame.bind("<Configure>", lambda _e: canvas.configure(scrollregion=canvas.bbox("all")))
    canvas.bind("<Configure>", lambda e: canvas.itemconfig(pads_window, width=e.width))

    def _on_mousewheel(event):
        if event.num == 4:
            canvas.yview_scroll(-3, "units")
        elif event.num == 5:
            canvas.yview_scroll(3, "units")
        elif event.delta:
            canvas.yview_scroll(int(-1 * (event.delta / 120)), "units")

    canvas.bind_all("<MouseWheel>", _on_mousewheel)
    canvas.bind_all("<Button-4>", _on_mousewheel)
    canvas.bind_all("<Button-5>", _on_mousewheel)

    # ==================== DOCKED FLOATING PLAYBACK BAR ====================
    float_bar = tk.Frame(content_col, bg="#181C2A", highlightbackground=CORAL, highlightthickness=1, padx=14, pady=9)
    float_bar.pack(fill="x", padx=16, pady=(0, 12))

    float_top = tk.Frame(float_bar, bg="#181C2A")
    float_top.pack(fill="x", pady=(0, 6))
    tk.Label(float_top, textvariable=float_title_var, fg=CYAN, bg="#181C2A", font=("Consolas", 9, "bold")).pack(side="left")
    tk.Label(float_top, textvariable=status_var, fg=TEXT_SEC, bg="#181C2A", font=("Segoe UI", 8)).pack(side="right")

    float_row = tk.Frame(float_bar, bg="#181C2A")
    float_row.pack(fill="x")

    pause_btn = tk.Button(
        float_row,
        text="❚❚ Pause",
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        font=("Segoe UI", 9, "bold"),
        padx=10,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=lambda: send_control("pause", "toggle"),
    )
    pause_btn.pack(side="left", padx=(0, 6))

    repeat_btn = tk.Button(
        float_row,
        text="↻ Repeat",
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        font=("Segoe UI", 9, "bold"),
        padx=10,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=lambda: send_control("repeat", "toggle"),
    )
    repeat_btn.pack(side="left", padx=(0, 10))

    def toggle_mute_vol():
        if state["volume"] > 0.01:
            state["last_pre_mute_vol"] = state["volume"]
            send_control("volume", "0.0")
        else:
            send_control("volume", f"{max(0.5, state['last_pre_mute_vol']):.2f}")

    mute_vol_btn = tk.Button(
        float_row,
        text="🔊",
        bg=SURFACE_ELEV,
        fg=TEXT_PRI,
        font=("Segoe UI", 10),
        padx=8,
        pady=3,
        relief="flat",
        cursor="hand2",
        command=toggle_mute_vol,
    )
    mute_vol_btn.pack(side="left")

    vol_scale = tk.Scale(
        float_row,
        from_=0,
        to=100,
        orient="horizontal",
        showvalue=False,
        bg="#181C2A",
        fg=TEXT_PRI,
        highlightthickness=0,
        troughcolor=SURFACE_ELEV,
        activebackground=CORAL,
        command=lambda v: None if suppress_slider_send else send_control("volume", f"{float(v)/100.0:.2f}"),
    )
    vol_scale.set(100)
    vol_scale.pack(side="left", fill="x", expand=True, padx=8)

    tk.Label(float_row, textvariable=vol_pct_var, fg=TEXT_PRI, bg="#181C2A", font=("Consolas", 9, "bold"), width=5).pack(side="left", padx=(0, 8))

    tk.Button(
        float_row,
        text="■ Stop All",
        bg=CORAL,
        fg="#FFFFFF",
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=4,
        relief="flat",
        cursor="hand2",
        command=stop_all_remote,
    ).pack(side="right")

    # ==================== RENDERING & SYNC ====================
    def render_folder_chips():
        for child in folder_chips_frame.winfo_children():
            child.destroy()
        folder_btn_refs.clear()
        items = [("__ALL__", "All")] + [(f["id"], f["name"]) for f in state["folders"]] + [("__UNSORTED__", "Unsorted")]
        for fid, label in items:
            active = state["folder_id"] == fid
            b = tk.Button(
                folder_chips_frame,
                text=label,
                bg=CORAL if active else SURFACE_ELEV,
                fg="#FFFFFF" if active else TEXT_SEC,
                font=("Segoe UI", 9, "bold" if active else "normal"),
                padx=10,
                pady=3,
                relief="flat",
                cursor="hand2",
                command=lambda target_id=fid: select_folder(target_id),
            )
            b.pack(side="left", padx=(0, 6))
            folder_btn_refs[fid] = b

    def render_category_chips():
        for f in (cat_chips_frame1, cat_chips_frame2):
            for child in f.winfo_children():
                child.destroy()
        cat_btn_refs.clear()
        for idx, cat in enumerate(CATEGORIES):
            parent = cat_chips_frame1 if idx < 6 else cat_chips_frame2
            active = state["category"] == cat
            b = tk.Button(
                parent,
                text=cat,
                bg=CORAL if active else SURFACE_ELEV,
                fg="#FFFFFF" if active else TEXT_SEC,
                font=("Segoe UI", 8, "bold" if active else "normal"),
                padx=9,
                pady=2,
                relief="flat",
                cursor="hand2",
                command=lambda c=cat: select_category(c),
            )
            b.pack(side="left", padx=(0, 6))
            cat_btn_refs[cat] = b

    def select_folder(fid):
        state["folder_id"] = fid
        render_folder_chips()
        load_current_tab_sounds(force=True)

    def select_category(cat):
        state["category"] = cat
        render_category_chips()
        load_current_tab_sounds(force=True)

    def update_playing_highlights():
        playing = state["active_playing_ids"]
        for sid, (card, badge_lbl) in pad_widgets.items():
            is_playing = sid in playing
            card.config(highlightbackground=CYAN if is_playing else "#2D334A", highlightthickness=2 if is_playing else 1)
            badge_lbl.config(text="PLAYING" if is_playing else "▶", fg=CYAN if is_playing else "#FFFFFF")

    def render_pads(sounds, show_fav_toggle=False, error_msg=None):
        sig = (state["tab"], show_fav_toggle, [s["id"] for s in sounds], error_msg)
        if sig == state["sound_ids_sig"]:
            update_playing_highlights()
            return
        state["sound_ids_sig"] = sig

        for child in pads_frame.winfo_children():
            child.destroy()
        pad_widgets.clear()

        if error_msg is not None:
            tk.Label(
                pads_frame,
                text=f"Connect to your Android phone Wi-Fi HTTP server to sync sounds ({error_msg}).",
                fg=TEXT_SEC,
                bg=BG_DARK,
                font=("Segoe UI", 10),
            ).pack(pady=36)
            return

        if not sounds:
            tk.Label(
                pads_frame,
                text="No sounds here yet. Try All folders or search the 4,100+ Viral Library!",
                fg=TEXT_SEC,
                bg=BG_DARK,
                font=("Segoe UI", 10),
            ).pack(pady=36)
            return

        cols = 5
        for i, s in enumerate(sounds):
            sid = s["id"]
            accent = PAD_ACCENTS[int(s.get("colorIndex", i)) % len(PAD_ACCENTS)]
            is_playing = sid in state["active_playing_ids"]

            card = tk.Frame(
                pads_frame,
                bg=SURFACE_TILE,
                highlightbackground=CYAN if is_playing else "#2D334A",
                highlightthickness=2 if is_playing else 1,
                padx=8,
                pady=8,
                cursor="hand2",
            )
            card.grid(row=i // cols, column=i % cols, sticky="nsew", padx=5, pady=5)

            top_meta = tk.Frame(card, bg=SURFACE_TILE)
            top_meta.pack(fill="x")
            cat_lbl = tk.Label(
                top_meta,
                text=str(s.get("category", "SFX"))[:14].upper(),
                fg=TEXT_SEC,
                bg=SURFACE_TILE,
                font=("Consolas", 7, "bold"),
            )
            cat_lbl.pack(side="left")

            if show_fav_toggle:
                is_fav = bool(s.get("isFavorite"))
                fav_btn = tk.Button(
                    top_meta,
                    text="♥" if is_fav else "♡",
                    fg=CORAL if is_fav else TEXT_SEC,
                    bg=SURFACE_TILE,
                    activebackground=SURFACE_ELEV,
                    relief="flat",
                    borderwidth=0,
                    font=("Segoe UI", 10),
                    cursor="hand2",
                )
                fav_btn.config(command=lambda _id=sid, _b=fav_btn: toggle_favorite(_id, _b))
                fav_btn.pack(side="right")

            dot_lbl = tk.Label(
                card,
                text="PLAYING" if is_playing else "▶",
                bg=accent,
                fg="#FFFFFF" if accent != "#84CC16" else "#111111",
                font=("Segoe UI", 9, "bold"),
                width=7,
                pady=4,
            )
            dot_lbl.pack(pady=(8, 6))

            title_lbl = tk.Label(
                card,
                text=s.get("title", "Sound"),
                fg=TEXT_PRI,
                bg=SURFACE_TILE,
                wraplength=135,
                justify="center",
                font=("Segoe UI", 9, "bold"),
                height=2,
            )
            title_lbl.pack(fill="x")

            for widget in (card, top_meta, cat_lbl, dot_lbl, title_lbl):
                widget.bind("<Button-1>", lambda _e, _id=sid: trigger_pad(_id))

            pad_widgets[sid] = (card, dot_lbl)

        for c in range(cols):
            pads_frame.grid_columnconfigure(c, weight=1, uniform="padcol")

    def load_folders_async():
        def _bg():
            try:
                folders = http_get_json(host_var.get().strip(), http_port_var.get().strip(), "/folders", timeout=3)
                state["folders"] = folders if isinstance(folders, list) else []
                root.after(0, render_folder_chips)
            except Exception:
                pass
        threading.Thread(target=_bg, daemon=True).start()

    def load_current_tab_sounds(force=False):
        tab = state["tab"]
        if tab == "pclink":
            return

        def _bg():
            try:
                host = host_var.get().strip()
                port = http_port_var.get().strip()
                if tab == "library":
                    q = search_var.get().strip()
                    params = urllib.parse.urlencode(
                        {
                            "scope": "viral",
                            "category": state["category"],
                            "q": q,
                            "limit": 160,
                        }
                    )
                    sounds = http_get_json(host, port, f"/sounds?{params}", timeout=4)
                    show_fav = True
                elif tab == "games":
                    sounds = http_get_json(host, port, "/sounds?scope=favorites&limit=80", timeout=4)
                    show_fav = False
                else:
                    params = urllib.parse.urlencode(
                        {
                            "scope": "favorites",
                            "folderId": state["folder_id"],
                            "limit": 200,
                        }
                    )
                    sounds = http_get_json(host, port, f"/sounds?{params}", timeout=4)
                    show_fav = False
                if force:
                    state["sound_ids_sig"] = None
                root.after(0, lambda data=sounds, sf=show_fav: render_pads(data, show_fav_toggle=sf))
            except Exception as exc:
                root.after(0, lambda err=str(exc): render_pads([], False, error_msg=err))

        threading.Thread(target=_bg, daemon=True).start()

    def refresh_all_data():
        load_folders_async()
        load_current_tab_sounds(force=True)

    def switch_tab(tab_id):
        state["tab"] = tab_id
        titles = {
            "soundboard": "Soundboard",
            "library": "Viral Myinstants Library",
            "games": "Games FX & Voice Chat",
            "pclink": "PC Mic & Wi-Fi Link",
        }
        header_title_lbl.config(text=titles.get(tab_id, "SoundVault"))

        for key, btn in nav_buttons.items():
            active = key == tab_id
            btn.config(bg=CORAL if active else BG_RAIL, fg="#FFFFFF" if active else TEXT_SEC)

        for widget in (sb_bar, lib_bar, games_bar, mic_panel, grid_container):
            widget.pack_forget()

        if tab_id == "soundboard":
            sb_bar.pack(fill="x", pady=(0, 8))
            grid_container.pack(fill="both", expand=True)
            render_folder_chips()
            load_current_tab_sounds(force=True)
        elif tab_id == "library":
            lib_bar.pack(fill="x", pady=(0, 8))
            grid_container.pack(fill="both", expand=True)
            render_category_chips()
            load_current_tab_sounds(force=True)
        elif tab_id == "games":
            games_bar.pack(fill="x", pady=(0, 8))
            grid_container.pack(fill="both", expand=True)
            load_current_tab_sounds(force=True)
        elif tab_id == "pclink":
            mic_panel.pack(fill="both", expand=True)

    nav_items = [
        ("soundboard", "▣  Soundboard"),
        ("library", "★  Viral Library"),
        ("games", "◈  Games FX"),
        ("pclink", "🎙  PC Mic & VC"),
    ]
    for tid, label in nav_items:
        b = tk.Button(
            rail,
            text=label,
            anchor="w",
            bg=BG_RAIL,
            fg=TEXT_SEC,
            font=("Segoe UI", 10, "bold"),
            padx=12,
            pady=10,
            relief="flat",
            cursor="hand2",
            command=lambda k=tid: switch_tab(k),
        )
        b.pack(fill="x", pady=3)
        nav_buttons[tid] = b

    def toggle_connect():
        nonlocal worker_thread
        if worker_thread and worker_thread.is_alive():
            stop_event.set()
            header_connect_btn.config(text="Connect Phone Mic", bg=CYAN, fg="#061419")
            mic_connect_btn.config(text="Connect Phone Mic & VC", bg=CYAN, fg="#061419")
            live_badge_var.set("STANDBY")
            live_pill.config(bg=TEXT_SEC, fg="#081410")
            set_status("Disconnected.")
        else:
            stop_event.clear()
            dev_target = device_map.get(device_var.get())
            host = host_var.get().strip()
            try:
                port = int(pcm_port_var.get().strip())
            except ValueError:
                set_status("Invalid PCM port number.")
                return
            header_connect_btn.config(text="Disconnect Mic", bg="#FF4D6D", fg="#FFFFFF")
            mic_connect_btn.config(text="Disconnect", bg="#FF4D6D", fg="#FFFFFF")
            live_badge_var.set("PC VC LIVE")
            live_pill.config(bg=GREEN, fg="#061A11")
            worker_thread = threading.Thread(
                target=stream_audio_worker,
                args=(host, port, dev_target, stop_event, set_status),
                daemon=True,
            )
            worker_thread.start()
            refresh_all_data()

    header_connect_btn.config(command=toggle_connect)
    mic_connect_btn.config(command=toggle_connect)

    lib_search_entry.bind("<Return>", lambda _e: load_current_tab_sounds(force=True))

    # ==================== LIVE /state POLLING + AUTO VIRAL REFRESH ====================
    def apply_remote_state(st):
        nonlocal suppress_slider_send
        state["connected_to_phone"] = True
        state["active_playing_ids"] = set(st.get("activePlayingIds") or [])
        state["is_paused"] = bool(st.get("isPaused"))
        state["loop_mode"] = bool(st.get("loopMode"))
        state["volume"] = float(st.get("masterVolume", 1.0))
        state["overlap_mode"] = bool(st.get("overlapMode", True))
        state["monitor_phone"] = bool(st.get("monitorSfxLocallyOnPhone", False))
        state["mic_muted"] = bool(st.get("isMicMuted", False))
        state["mix_sfx"] = bool(st.get("mixMainMenuSfxToPc", True))
        state["pitch_rate"] = float(st.get("pitchRate", 1.0))

        mic_diag = st.get("micDiagnostics", "Standby")
        clients = st.get("connectedClients", 0)
        diag_var.set(f"{mic_diag} | Connected PC clients: {clients}")

        # VU bar update
        w = max(1, vu_canvas.winfo_width())
        fill_w = int(w * min(1.0, max(0.0, float(st.get("micLevel", 0.0)))))
        vu_canvas.coords(vu_bar, 0, 0, fill_w, 14)

        # Sync floating playback bar
        active_title = st.get("activeSoundTitle") or ""
        if state["active_playing_ids"] and active_title:
            prefix = "PAUSED" if state["is_paused"] else "PLAYING"
            float_title_var.set(f"{prefix} • {active_title}")
        else:
            float_title_var.set("Ready — click any pad to play into PC Game VC")

        pause_btn.config(text="▶ Resume" if state["is_paused"] else "❚❚ Pause")
        repeat_btn.config(bg=CYAN if state["loop_mode"] else SURFACE_ELEV, fg="#061419" if state["loop_mode"] else TEXT_PRI)
        pct = int(round(state["volume"] * 100))
        vol_pct_var.set(f"{pct}%")
        mute_vol_btn.config(text="🔇" if pct == 0 else "🔊")

        # Sync games & mic toggles
        pitch_075_btn.config(bg=CORAL if abs(state["pitch_rate"] - 0.75) < 0.05 else SURFACE_ELEV)
        pitch_100_btn.config(bg=CORAL if abs(state["pitch_rate"] - 1.0) < 0.05 else SURFACE_ELEV)
        pitch_125_btn.config(bg=CORAL if abs(state["pitch_rate"] - 1.25) < 0.05 else SURFACE_ELEV)
        overlap_btn.config(text=f"Poly Layering: {'ON' if state['overlap_mode'] else 'OFF'}")
        monitor_btn.config(text=f"Phone Speaker: {'ON' if state['monitor_phone'] else 'OFF'}")
        mic_mute_btn.config(
            text=f"Mute Phone Mic: {'MUTED' if state['mic_muted'] else 'LIVE'}",
            bg="#FF4D6D" if state["mic_muted"] else SURFACE_ELEV,
        )
        mix_sfx_btn.config(
            text=f"Soundboard -> PC: {'ON' if state['mix_sfx'] else 'OFF'}",
            fg=GREEN if state["mix_sfx"] else TEXT_SEC,
        )

        suppress_slider_send = True
        try:
            if abs(vol_scale.get() - pct) >= 2:
                vol_scale.set(pct)
            mg = int(round(float(st.get("micGain", 1.35)) * 100))
            if abs(mic_gain_scale.get() - mg) >= 3:
                mic_gain_scale.set(mg)
            sg = int(round(float(st.get("sfxGain", 0.90)) * 100))
            if abs(sfx_gain_scale.get() - sg) >= 3:
                sfx_gain_scale.set(sg)
        finally:
            suppress_slider_send = False

        update_playing_highlights()

    def state_poll_loop():
        while True:
            try:
                st = http_get_json(host_var.get().strip(), http_port_var.get().strip(), "/state", timeout=2)
                root.after(0, lambda data=st: apply_remote_state(data))
                if not state["folders"]:
                    load_folders_async()
                now = time.time()
                if state["tab"] == "library" and (now - state["last_viral_auto_refresh"]) >= 60.0:
                    state["last_viral_auto_refresh"] = now
                    load_current_tab_sounds(force=False)
            except Exception:
                pass
            time.sleep(0.45)

    switch_tab("soundboard")
    refresh_all_data()
    threading.Thread(target=state_poll_loop, daemon=True).start()
    root.mainloop()


def main():
    parser = argparse.ArgumentParser(description=f"SoundVault PC v{VERSION} Wi-Fi Mic & Studio Companion")
    parser.add_argument("--host", default="192.168.1.100", help="Phone Wi-Fi IP address")
    parser.add_argument("--pcm-port", type=int, default=8766, help="Phone TCP PCM stream port")
    parser.add_argument("--http-port", type=int, default=8767, help="Phone HTTP control port")
    parser.add_argument("--cli", action="store_true", help="Run in terminal mode without GUI")
    args = parser.parse_args()

    if IS_LINUX:
        setup_linux_virtual_mic()

    if not args.cli:
        try:
            run_gui(args.host, args.pcm_port, args.http_port)
            return
        except Exception:
            pass

    outputs = reinit_audio_devices()
    print("\nAvailable PC Virtual Mic Output Targets:")
    for i, (dev_id, name) in enumerate(outputs):
        print(f"  [{i}] ({dev_id}) {name}")
    default_dev = pick_default_virtual_device(outputs)
    raw = input(f"Select index [auto={default_dev}]: ").strip()
    device_target = outputs[int(raw)][0] if raw else default_dev

    stop_event = threading.Event()
    try:
        stream_audio_worker(args.host, args.pcm_port, device_target, stop_event, print)
    except KeyboardInterrupt:
        stop_event.set()


if __name__ == "__main__":
    main()

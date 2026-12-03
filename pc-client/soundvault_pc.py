#!/usr/bin/env python3
"""
SoundVault PC Edition v2.1 — Wi-Fi Virtual Microphone & 4,100+ Soundboard Companion
Supports Linux (PipeWire / PulseAudio auto virtual mic), Windows (VB-Cable), and macOS.

Fixes in v2.1:
- Initializes PulseAudio / PipeWire virtual mic ('SoundVault_Phone_Mic') BEFORE importing PortAudio/sounddevice
  so the virtual sink appears immediately on first Zorin OS / Linux launch.
- Adds Refresh Devices (PortAudio re-init), Wi-Fi Ping & Mic Health Check (/ping & /status),
  and automatic Wi-Fi reconnect with TCP_NODELAY + SO_KEEPALIVE + low-latency stream buffering.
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

VERSION = "2.1.0"
SAMPLE_RATE = 44100
CHANNELS = 1
FRAME_BYTES = 1764  # 20ms at 44.1 kHz, 16-bit mono
IS_LINUX = platform.system() == "Linux"


def setup_linux_virtual_mic():
    """
    Creates a real PulseAudio/PipeWire virtual sink + remapped virtual microphone
    named 'SoundVault_Phone_Mic' using pactl (works on Zorin OS, Ubuntu, Fedora, Arch, SteamOS).
    """
    if not IS_LINUX or not shutil.which("pactl"):
        return None, None
    try:
        existing_sinks = subprocess.check_output(["pactl", "list", "short", "sinks"], text=True)
        sink_mod = None
        src_mod = None
        if "SoundVault_Sink" not in existing_sinks:
            sink_mod = subprocess.check_output(
                [
                    "pactl",
                    "load-module",
                    "module-null-sink",
                    "sink_name=SoundVault_Sink",
                    'sink_properties=device.description="SoundVault_Virtual_Speaker"',
                ],
                text=True,
            ).strip()
        existing_sources = subprocess.check_output(["pactl", "list", "short", "sources"], text=True)
        if "SoundVault_Virtual_Mic" not in existing_sources:
            src_mod = subprocess.check_output(
                [
                    "pactl",
                    "load-module",
                    "module-remap-source",
                    "master=SoundVault_Sink.monitor",
                    "source_name=SoundVault_Virtual_Mic",
                    'source_properties=device.description="SoundVault_Phone_Mic"',
                ],
                text=True,
            ).strip()
        os.environ["PULSE_SINK"] = "SoundVault_Sink"
        return sink_mod, src_mod
    except Exception:
        return None, None


# CRITICAL v2.1 fix: create virtual mic BEFORE PortAudio (sounddevice) caches device list!
if IS_LINUX:
    setup_linux_virtual_mic()

try:
    import sounddevice as sd
except ImportError:
    print("Missing dependency 'sounddevice'. Run: pip install sounddevice")
    sys.exit(1)


def reinit_audio_devices():
    """Re-creates Linux virtual mic if needed and forces PortAudio to rescan audio devices."""
    if IS_LINUX:
        setup_linux_virtual_mic()
    try:
        sd._terminate()
        sd._initialize()
    except Exception:
        pass
    return list_output_devices()


def list_output_devices():
    devices = sd.query_devices()
    outputs = []
    for idx, dev in enumerate(devices):
        if dev["max_output_channels"] > 0:
            outputs.append((idx, dev["name"]))
    return outputs


def pick_default_virtual_device(outputs):
    preferred_tokens = ["soundvault_sink", "cable input", "pulse", "pipewire", "blackhole"]
    for token in preferred_tokens:
        for idx, name in outputs:
            if token in name.lower():
                return idx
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
            with urllib.request.urlopen(f"http://{host}:{http_port}/status", timeout=3) as sresp:
                status_json = json.loads(sresp.read().decode("utf-8"))
                mic_state = "LIVE" if status_json.get("micActive") else "STANDBY"
                muted = " (MUTED)" if status_json.get("micMuted") else ""
                clients = status_json.get("clients", 0)
                mic_info = f" | Phone Mic: {mic_state}{muted} | Clients: {clients}"
        except Exception:
            pass
        return True, f"PING OK ({latency_ms}ms) [{ping_data}]{mic_info}"
    except Exception as exc:
        return False, f"Ping failed ({exc}) — check phone Wi-Fi IP & Start PC Wi-Fi Link"


def stream_audio_worker(host, pcm_port, device_idx, stop_event, on_status):
    if IS_LINUX:
        setup_linux_virtual_mic()

    attempt = 0
    while not stop_event.is_set():
        sock = None
        attempt += 1
        try:
            prefix = "Connecting" if attempt == 1 else f"Reconnecting (#{attempt})"
            on_status(f"{prefix} to {host}:{pcm_port}...")
            sock = socket.create_connection((host, pcm_port), timeout=5)
            sock.settimeout(4.0)
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)

            attempt = 0
            mic_tip = " | Linux Mic: SoundVault_Phone_Mic" if IS_LINUX else ""
            on_status(f"CONNECTED over Wi-Fi -> {host}:{pcm_port}{mic_tip}")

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
        except Exception as exc:
            if stop_event.is_set():
                break
            on_status(f"Wi-Fi interrupted ({exc}) — auto-reconnecting in 1.5s...")
            for _ in range(15):
                if stop_event.is_set():
                    break
                time.sleep(0.1)
        finally:
            if sock is not None:
                try:
                    sock.close()
                except Exception:
                    pass


def run_gui(default_host, default_pcm_port, default_http_port):
    import tkinter as tk
    from tkinter import ttk

    if IS_LINUX:
        setup_linux_virtual_mic()

    root = tk.Tk()
    root.title(f"SoundVault PC v{VERSION} — 4,100+ Sounds & Virtual Mic")
    root.geometry("820x680")
    root.minsize(680, 540)
    root.configure(bg="#0E1017")

    outputs = reinit_audio_devices()
    default_dev = pick_default_virtual_device(outputs)

    host_var = tk.StringVar(value=default_host)
    pcm_port_var = tk.StringVar(value=str(default_pcm_port))
    http_port_var = tk.StringVar(value=str(default_http_port))
    search_var = tk.StringVar(value="")
    scope_var = tk.StringVar(value="favorites")
    subtitle = (
        f"v{VERSION} • Linux Virtual Mic 'SoundVault_Phone_Mic' + 4,100+ Myinstants Sounds"
        if IS_LINUX
        else f"v{VERSION} • Route Phone Mic + 4,100+ Myinstants Sounds into CABLE Input for VC"
    )
    status_var = tk.StringVar(value="Enter your phone Wi-Fi IP from SoundVault PC Link, then click Connect.")
    pad_info_var = tk.StringVar(value="Connect to load your Soundboard & 4,100+ Myinstants library")
    device_var = tk.StringVar()

    device_map = {}

    def apply_device_list(devs):
        nonlocal device_map
        device_map = {f"[{idx}] {name}": idx for idx, name in devs}
        labels = list(device_map.keys())
        combo["values"] = labels
        best_idx = pick_default_virtual_device(devs)
        if best_idx is not None:
            for lbl, idx in device_map.items():
                if idx == best_idx:
                    device_var.set(lbl)
                    return
        if labels:
            device_var.set(labels[0])

    stop_event = threading.Event()
    worker_thread = None

    top = tk.Frame(root, bg="#161924", padx=16, pady=14)
    top.pack(fill="x", padx=14, pady=(12, 8))

    tk.Label(
        top,
        text=f"SoundVault PC Edition v{VERSION}",
        fg="#FFFFFF",
        bg="#161924",
        font=("Segoe UI", 16, "bold"),
    ).pack(anchor="w")
    tk.Label(
        top,
        text=subtitle,
        fg="#9CA6C2",
        bg="#161924",
        font=("Segoe UI", 10),
    ).pack(anchor="w", pady=(2, 10))

    row1 = tk.Frame(top, bg="#161924")
    row1.pack(fill="x", pady=4)
    tk.Label(row1, text="Phone Wi-Fi IP:", fg="#D5DCEB", bg="#161924").pack(side="left")
    tk.Entry(row1, textvariable=host_var, width=18, bg="#222738", fg="#FFFFFF", insertbackground="#FFFFFF").pack(side="left", padx=8)
    tk.Label(row1, text="PCM Port:", fg="#D5DCEB", bg="#161924").pack(side="left")
    tk.Entry(row1, textvariable=pcm_port_var, width=7, bg="#222738", fg="#FFFFFF", insertbackground="#FFFFFF").pack(side="left", padx=6)
    tk.Label(row1, text="Web Port:", fg="#D5DCEB", bg="#161924").pack(side="left")
    tk.Entry(row1, textvariable=http_port_var, width=7, bg="#222738", fg="#FFFFFF", insertbackground="#FFFFFF").pack(side="left", padx=6)

    row2 = tk.Frame(top, bg="#161924")
    row2.pack(fill="x", pady=8)
    tk.Label(row2, text="PC Virtual Mic Output:", fg="#D5DCEB", bg="#161924").pack(side="left")
    combo = ttk.Combobox(row2, textvariable=device_var, values=[], state="readonly", width=44)
    combo.pack(side="left", padx=8)

    apply_device_list(outputs)

    def handle_refresh_devices():
        new_devs = reinit_audio_devices()
        apply_device_list(new_devs)
        set_status(f"Rescanned audio devices ({len(new_devs)} outputs found).")

    tk.Button(
        row2,
        text="Refresh Devices",
        bg="#262B3E",
        fg="#FFFFFF",
        padx=10,
        pady=3,
        relief="flat",
        command=handle_refresh_devices,
    ).pack(side="left")

    btn_row = tk.Frame(top, bg="#161924")
    btn_row.pack(fill="x", pady=(4, 2))

    # Search + Scope Bar
    search_bar = tk.Frame(root, bg="#161924", padx=14, pady=10)
    search_bar.pack(fill="x", padx=14, pady=(0, 8))

    tk.Label(search_bar, text="Search 4,100+ Sounds:", fg="#D5DCEB", bg="#161924").pack(side="left")
    search_entry = tk.Entry(
        search_bar,
        textvariable=search_var,
        width=28,
        bg="#222738",
        fg="#FFFFFF",
        insertbackground="#FFFFFF",
    )
    search_entry.pack(side="left", padx=8)

    # Scrollable canvas area for soundboard grid
    grid_container = tk.Frame(root, bg="#0E1017")
    grid_container.pack(fill="both", expand=True, padx=14, pady=(0, 12))

    canvas = tk.Canvas(grid_container, bg="#0E1017", highlightthickness=0)
    scrollbar = ttk.Scrollbar(grid_container, orient="vertical", command=canvas.yview)
    pads_frame = tk.Frame(canvas, bg="#0E1017")

    pads_window = canvas.create_window((0, 0), window=pads_frame, anchor="nw")
    canvas.configure(yscrollcommand=scrollbar.set)

    canvas.pack(side="left", fill="both", expand=True)
    scrollbar.pack(side="right", fill="y")

    def on_frame_configure(_event):
        canvas.configure(scrollregion=canvas.bbox("all"))

    def on_canvas_configure(event):
        canvas.itemconfig(pads_window, width=event.width)

    pads_frame.bind("<Configure>", on_frame_configure)
    canvas.bind("<Configure>", on_canvas_configure)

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

    def set_status(msg):
        root.after(0, lambda: status_var.set(msg))

    def handle_test_ping():
        host = host_var.get().strip()
        port = http_port_var.get().strip()
        set_status(f"Pinging {host}:{port}...")

        def _ping():
            _ok, summary = test_phone_connection(host, port)
            set_status(summary)

        threading.Thread(target=_ping, daemon=True).start()

    def render_pads(sounds, error_msg=None):
        for child in pads_frame.winfo_children():
            child.destroy()

        if error_msg is not None:
            pad_info_var.set("Not connected to phone Wi-Fi HTTP server")
            tk.Label(
                pads_frame,
                text=f"Connect to phone Wi-Fi to load soundboard pads ({error_msg})",
                fg="#8C96B0",
                bg="#0E1017",
            ).pack(pady=24)
            return

        if not sounds:
            pad_info_var.set("No matching sounds found")
            tk.Label(
                pads_frame,
                text="No sounds matched that search. Clear search or switch between Favorites / All 4,100+ Sounds.",
                fg="#8C96B0",
                bg="#0E1017",
            ).pack(pady=24)
            return

        pad_info_var.set(f"Showing {len(sounds)} sounds — click any pad to blast into PC Game VC")
        cols = 4
        for i, s in enumerate(sounds):
            cat = s.get("category", "SFX")
            title = s.get("title", "Sound")
            btn = tk.Button(
                pads_frame,
                text=f"{title}\n[{cat}]",
                wraplength=145,
                bg="#1E2232",
                fg="#FFFFFF",
                activebackground="#FF6337",
                activeforeground="#FFFFFF",
                relief="flat",
                height=3,
                command=lambda sid=s["id"]: trigger_remote_pad(sid),
            )
            btn.grid(row=i // cols, column=i % cols, sticky="nsew", padx=4, pady=4)
        for c in range(cols):
            pads_frame.grid_columnconfigure(c, weight=1)

    def load_remote_pads():
        try:
            q = search_var.get().strip()
            scope = "all" if q or scope_var.get() == "all" else "favorites"
            params = urllib.parse.urlencode({"scope": scope, "q": q, "limit": 160})
            url = f"http://{host_var.get().strip()}:{http_port_var.get().strip()}/sounds?{params}"
            with urllib.request.urlopen(url, timeout=4) as resp:
                sounds = json.loads(resp.read().decode("utf-8"))
            root.after(0, lambda data=sounds: render_pads(data))
            root.after(0, lambda: canvas.yview_moveto(0))
        except Exception as exc:
            root.after(0, lambda err=str(exc): render_pads([], err))

    def trigger_load_pads(*_args):
        threading.Thread(target=load_remote_pads, daemon=True).start()

    def toggle_scope():
        if scope_var.get() == "favorites":
            scope_var.set("all")
            scope_btn.config(text="All 4,100+ Sounds", bg="#FF6337")
        else:
            scope_var.set("favorites")
            scope_btn.config(text="Favorites Only", bg="#262B3E")
        trigger_load_pads()

    def trigger_remote_pad(sound_id):
        def _send():
            try:
                encoded = urllib.parse.quote(sound_id, safe="")
                url = f"http://{host_var.get().strip()}:{http_port_var.get().strip()}/play?id={encoded}"
                urllib.request.urlopen(url, timeout=2).read()
            except Exception:
                pass
        threading.Thread(target=_send, daemon=True).start()

    def stop_all_remote():
        def _send():
            try:
                url = f"http://{host_var.get().strip()}:{http_port_var.get().strip()}/stop"
                urllib.request.urlopen(url, timeout=2).read()
            except Exception:
                pass
        threading.Thread(target=_send, daemon=True).start()

    def toggle_connect():
        nonlocal worker_thread
        if worker_thread and worker_thread.is_alive():
            stop_event.set()
            connect_btn.config(text="Connect Phone Mic & VC", bg="#00C4DC")
            set_status("Disconnected.")
        else:
            stop_event.clear()
            dev_idx = device_map.get(device_var.get())
            host = host_var.get().strip()
            try:
                port = int(pcm_port_var.get().strip())
            except ValueError:
                set_status("Invalid PCM port number.")
                return
            connect_btn.config(text="Disconnect", bg="#FF4D6D")
            worker_thread = threading.Thread(
                target=stream_audio_worker,
                args=(host, port, dev_idx, stop_event, set_status),
                daemon=True,
            )
            worker_thread.start()
            trigger_load_pads()

    connect_btn = tk.Button(
        btn_row,
        text="Connect Phone Mic & VC",
        bg="#00C4DC",
        fg="#061419",
        font=("Segoe UI", 10, "bold"),
        padx=14,
        pady=6,
        relief="flat",
        command=toggle_connect,
    )
    connect_btn.pack(side="left")

    tk.Button(
        btn_row,
        text="Test Wi-Fi Ping",
        bg="#262B3E",
        fg="#00E5FF",
        padx=12,
        pady=6,
        relief="flat",
        command=handle_test_ping,
    ).pack(side="left", padx=(8, 0))

    tk.Button(
        btn_row,
        text="Refresh Pads",
        bg="#262B3E",
        fg="#FFFFFF",
        padx=12,
        pady=6,
        relief="flat",
        command=trigger_load_pads,
    ).pack(side="left", padx=8)

    tk.Button(
        btn_row,
        text="Stop All Audio",
        bg="#FF6337",
        fg="#FFFFFF",
        font=("Segoe UI", 10, "bold"),
        padx=12,
        pady=6,
        relief="flat",
        command=stop_all_remote,
    ).pack(side="left")

    tk.Button(
        search_bar,
        text="Search",
        bg="#00C4DC",
        fg="#061419",
        font=("Segoe UI", 9, "bold"),
        padx=12,
        pady=4,
        relief="flat",
        command=trigger_load_pads,
    ).pack(side="left")

    scope_btn = tk.Button(
        search_bar,
        text="Favorites Only",
        bg="#262B3E",
        fg="#FFFFFF",
        padx=12,
        pady=4,
        relief="flat",
        command=toggle_scope,
    )
    scope_btn.pack(side="left", padx=8)

    search_entry.bind("<Return>", trigger_load_pads)

    tk.Label(search_bar, textvariable=pad_info_var, fg="#8C96B0", bg="#161924", font=("Segoe UI", 9)).pack(side="right")
    tk.Label(top, textvariable=status_var, fg="#00E5FF", bg="#161924", font=("Consolas", 9)).pack(anchor="w", pady=(8, 0))
    root.mainloop()


def main():
    parser = argparse.ArgumentParser(description=f"SoundVault PC v{VERSION} Wi-Fi Mic & Game VC Receiver")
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
    print("\nAvailable PC Audio Output Devices:")
    for idx, name in outputs:
        print(f"  [{idx}] {name}")
    default_dev = pick_default_virtual_device(outputs)
    raw = input(f"Select output index [{default_dev}]: ").strip()
    device_idx = int(raw) if raw else default_dev

    stop_event = threading.Event()
    try:
        stream_audio_worker(args.host, args.pcm_port, device_idx, stop_event, print)
    except KeyboardInterrupt:
        stop_event.set()


if __name__ == "__main__":
    main()

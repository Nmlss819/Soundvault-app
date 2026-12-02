#!/usr/bin/env python3
"""
SoundVault PC Edition — Wi-Fi Virtual Microphone & Soundboard Companion
Supports Linux (PipeWire / PulseAudio auto virtual mic), Windows (VB-Cable), and macOS.

Connects to SoundVault on your Android phone over Wi-Fi, receives your live
Phone Microphone + Main-Menu Soundboard effects mix, and routes it directly into
a virtual microphone so Discord, Steam, CS2, Valorant, Proton games, and OBS hear it.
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
import urllib.request

try:
    import sounddevice as sd
except ImportError:
    print("Missing dependency 'sounddevice'. Run: pip install sounddevice")
    sys.exit(1)

SAMPLE_RATE = 44100
CHANNELS = 1
FRAME_BYTES = 1764  # 20ms at 44.1 kHz, 16-bit mono
IS_LINUX = platform.system() == "Linux"


def setup_linux_virtual_mic():
    """
    Creates a real PulseAudio/PipeWire virtual sink + remapped virtual microphone
    named 'SoundVault_Phone_Mic' using pactl (works on Ubuntu, Fedora, Arch, SteamOS).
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
        return sink_mod, src_mod
    except Exception:
        return None, None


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


def stream_audio_worker(host, pcm_port, device_idx, stop_event, on_status):
    try:
        if IS_LINUX:
            setup_linux_virtual_mic()
            os.environ.setdefault("PULSE_SINK", "SoundVault_Sink")

        on_status(f"Connecting to {host}:{pcm_port}...")
        sock = socket.create_connection((host, pcm_port), timeout=10)
        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        mic_tip = " | Linux Mic: SoundVault_Phone_Mic" if IS_LINUX else ""
        on_status(f"CONNECTED over Wi-Fi -> {host}:{pcm_port}{mic_tip}")

        with sd.RawOutputStream(
            samplerate=SAMPLE_RATE,
            channels=CHANNELS,
            dtype="int16",
            device=device_idx,
            blocksize=882,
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
        sock.close()
    except Exception as exc:
        on_status(f"Disconnected: {exc}")


def run_gui(default_host, default_pcm_port, default_http_port):
    import tkinter as tk
    from tkinter import ttk

    if IS_LINUX:
        setup_linux_virtual_mic()
        os.environ.setdefault("PULSE_SINK", "SoundVault_Sink")

    root = tk.Tk()
    root.title("SoundVault PC Edition — Linux / Windows / macOS")
    root.geometry("700x580")
    root.configure(bg="#0E1017")

    outputs = list_output_devices()
    default_dev = pick_default_virtual_device(outputs)

    host_var = tk.StringVar(value=default_host)
    pcm_port_var = tk.StringVar(value=str(default_pcm_port))
    http_port_var = tk.StringVar(value=str(default_http_port))
    subtitle = (
        "Linux Virtual Mic 'SoundVault_Phone_Mic' auto-created via PipeWire/PulseAudio"
        if IS_LINUX
        else "Route Phone Mic + Main-Menu Soundboard into CABLE Input for PC Game VC"
    )
    status_var = tk.StringVar(value="Enter your phone Wi-Fi IP from the SoundVault PC Link tab.")
    device_var = tk.StringVar()

    device_map = {f"[{idx}] {name}": idx for idx, name in outputs}
    device_labels = list(device_map.keys())
    if default_dev is not None:
        for lbl, idx in device_map.items():
            if idx == default_dev:
                device_var.set(lbl)
                break
    elif device_labels:
        device_var.set(device_labels[0])

    stop_event = threading.Event()
    worker_thread = None

    top = tk.Frame(root, bg="#161924", padx=16, pady=14)
    top.pack(fill="x", padx=14, pady=12)

    tk.Label(
        top,
        text="SoundVault PC Edition",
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
    combo = ttk.Combobox(row2, textvariable=device_var, values=device_labels, state="readonly", width=46)
    combo.pack(side="left", padx=8)

    pads_frame = tk.Frame(root, bg="#0E1017")
    pads_frame.pack(fill="both", expand=True, padx=14, pady=(0, 12))

    def set_status(msg):
        root.after(0, lambda: status_var.set(msg))

    def load_remote_pads():
        for child in pads_frame.winfo_children():
            child.destroy()
        try:
            url = f"http://{host_var.get().strip()}:{http_port_var.get().strip()}/sounds"
            with urllib.request.urlopen(url, timeout=3) as resp:
                sounds = json.loads(resp.read().decode("utf-8"))
            cols = 4
            for i, s in enumerate(sounds[:24]):
                btn = tk.Button(
                    pads_frame,
                    text=s["title"],
                    wraplength=120,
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
        except Exception as exc:
            tk.Label(
                pads_frame,
                text=f"Connect to phone Wi-Fi to load soundboard pads ({exc})",
                fg="#8C96B0",
                bg="#0E1017",
            ).pack(pady=24)

    def trigger_remote_pad(sound_id):
        def _send():
            try:
                url = f"http://{host_var.get().strip()}:{http_port_var.get().strip()}/play?id={sound_id}"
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
            port = int(pcm_port_var.get().strip())
            connect_btn.config(text="Disconnect", bg="#FF4D6D")
            worker_thread = threading.Thread(
                target=stream_audio_worker,
                args=(host, port, dev_idx, stop_event, set_status),
                daemon=True,
            )
            worker_thread.start()
            threading.Thread(target=load_remote_pads, daemon=True).start()

    btn_row = tk.Frame(top, bg="#161924")
    btn_row.pack(fill="x", pady=(6, 2))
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
        text="Refresh Pads",
        bg="#262B3E",
        fg="#FFFFFF",
        padx=12,
        pady=6,
        relief="flat",
        command=lambda: threading.Thread(target=load_remote_pads, daemon=True).start(),
    ).pack(side="left", padx=8)

    tk.Label(top, textvariable=status_var, fg="#00E5FF", bg="#161924", font=("Consolas", 9)).pack(anchor="w", pady=(8, 0))
    root.mainloop()


def main():
    parser = argparse.ArgumentParser(description="SoundVault PC Wi-Fi Mic & Game VC Receiver (Linux/Windows/macOS)")
    parser.add_argument("--host", default="192.168.1.100", help="Phone Wi-Fi IP address")
    parser.add_argument("--pcm-port", type=int, default=8766, help="Phone TCP PCM stream port")
    parser.add_argument("--http-port", type=int, default=8767, help="Phone HTTP control port")
    parser.add_argument("--cli", action="store_true", help="Run in terminal mode without GUI")
    args = parser.parse_args()

    if IS_LINUX:
        setup_linux_virtual_mic()
        os.environ.setdefault("PULSE_SINK", "SoundVault_Sink")

    if not args.cli:
        try:
            run_gui(args.host, args.pcm_port, args.http_port)
            return
        except Exception:
            pass

    outputs = list_output_devices()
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

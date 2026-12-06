"""Qixin's dialog for importing local audio into a note."""
from __future__ import annotations

import tkinter as tk
from pathlib import Path
from queue import Empty, SimpleQueue
from threading import Event, Thread
from tkinter import filedialog, ttk

from .transcription import Transcription, TranscriptionCancelled, is_installed, transcribe

LANGUAGES = {"自动检测": "auto", "中文": "zh", "英语": "en", "日语": "ja", "韩语": "ko"}
DEVICES = {"自动（优先 CUDA）": "auto", "CUDA": "cuda", "CPU": "cpu"}


class TranscriptionDialog:
    def __init__(self, editor) -> None:
        self.editor = editor
        self.window = tk.Toplevel(editor.window)
        self.window.title("音频转写")
        self.window.transient(editor.window)
        self.window.minsize(450, 360)
        self.window.geometry("610x455")
        self.window.bind("<Destroy>", self._destroyed)
        self.window.bind("<Escape>", lambda _event: self.window.destroy())

        self.cancel = Event()
        self.results = SimpleQueue()
        self.running = False
        self.audio: Path | None = None
        body = ttk.Frame(self.window, padding=20)
        body.pack(fill="both", expand=True)
        ttk.Label(body, text="将本机音频转成文字", font=("Microsoft YaHei UI", 13, "bold")).pack(anchor="w")
        source = ttk.Frame(body)
        source.pack(fill="x", pady=(10, 8))
        self.choose_button = ttk.Button(source, text="选择音频", command=self.choose)
        self.choose_button.pack(side="left")
        self.file_label = ttk.Label(source, text="尚未选择文件", width=36)
        self.file_label.pack(side="left", padx=8)

        controls = ttk.Frame(body)
        controls.pack(fill="x", pady=(0, 8))
        ttk.Label(controls, text="语言").pack(side="left")
        self.language = ttk.Combobox(controls, values=tuple(LANGUAGES), state="readonly", width=10)
        self.language.current(0)
        self.language.pack(side="left", padx=(5, 12))
        ttk.Label(controls, text="加速").pack(side="left")
        self.device = ttk.Combobox(controls, values=tuple(DEVICES), state="readonly", width=18)
        self.device.current(0)
        self.device.pack(side="left", padx=5)

        self.status = tk.StringVar(self.window, "Whisper large-v3-turbo Q5 · 本机运行"
                                   if is_installed() else "本地 Whisper 包未安装。")
        ttk.Label(body, textvariable=self.status, wraplength=520).pack(fill="x", pady=(0, 8))
        preview = ttk.Frame(body)
        preview.pack(fill="both", expand=True)
        self.result_text = tk.Text(preview, height=7, wrap="word", undo=True)
        scroll = ttk.Scrollbar(preview, orient="vertical", command=self.result_text.yview)
        self.result_text.configure(yscrollcommand=scroll.set)
        self.result_text.pack(side="left", fill="both", expand=True)
        scroll.pack(side="right", fill="y")

        actions = ttk.Frame(body)
        actions.pack(fill="x", pady=(12, 0))
        self.start_button = ttk.Button(actions, text="开始转写", command=self.start, state="disabled")
        self.start_button.pack(side="left")
        self.cancel_button = ttk.Button(actions, text="取消转写", command=self.cancel_job, state="disabled")
        self.cancel_button.pack(side="left", padx=6)
        self.insert_button = ttk.Button(actions, text="插入随笔", command=self.insert, state="disabled")
        self.insert_button.pack(side="right")

    def choose(self) -> None:
        selected = filedialog.askopenfilename(
            parent=self.window, title="选择本机音频",
            filetypes=[("音频和视频", "*.wav *.mp3 *.m4a *.aac *.flac *.ogg *.opus *.mp4 *.webm *.wma"),
                       ("所有文件", "*.*")],
        )
        if selected:
            self.audio = Path(selected)
            self.file_label.configure(text=self.audio.name)
            self.start_button.configure(state="normal" if is_installed() else "disabled")

    def _set_running(self, running: bool) -> None:
        self.running = running
        self.choose_button.configure(state="disabled" if running else "normal")
        self.language.configure(state="disabled" if running else "readonly")
        self.device.configure(state="disabled" if running else "readonly")
        self.cancel_button.configure(state="normal" if running else "disabled")
        self.start_button.configure(state="disabled" if running else "normal")

    def start(self) -> None:
        if self.running or not self.audio:
            return
        audio, device, language = self.audio, DEVICES[self.device.get()], LANGUAGES[self.language.get()]
        self.cancel.clear()
        self._set_running(True)
        self.insert_button.configure(state="disabled")
        self.status.set("正在加载模型并转写，随笔可继续编辑。")
        self.result_text.delete("1.0", "end")

        def worker():
            try:
                self.results.put(transcribe(audio, device=device, language=language, cancel=self.cancel))
            except Exception as exc:
                self.results.put(exc)

        Thread(target=worker, daemon=True).start()
        self.window.after(160, self.poll)

    def poll(self) -> None:
        try:
            result = self.results.get_nowait()
        except Empty:
            self.window.after(160, self.poll)
            return
        self._set_running(False)
        if isinstance(result, TranscriptionCancelled):
            self.status.set("转写已取消。")
        elif isinstance(result, Exception):
            self.status.set(str(result))
        elif isinstance(result, Transcription):
            if not result.text:
                self.status.set("未识别到可转写的语音。")
                return
            self.result_text.insert("1.0", result.text)
            hardware = f"CUDA · {result.hardware}" if result.device == "cuda" else "CPU"
            if result.cpu_fallback:
                hardware += "（CUDA 执行失败后已切换）"
            self.status.set(f"{hardware} · {result.elapsed_seconds:.1f} 秒")
            self.insert_button.configure(state="normal")

    def cancel_job(self) -> None:
        self.cancel.set()
        self.cancel_button.configure(state="disabled")
        self.status.set("正在停止转写……")

    def _destroyed(self, event) -> None:
        if event.widget is self.window:
            self.cancel.set()

    def insert(self) -> None:
        text = self.result_text.get("1.0", "end-1c").strip()
        if text and self.editor.window.winfo_exists():
            self.editor.text.insert("insert", text)
            self.editor.text.focus_set()
        self.window.destroy()

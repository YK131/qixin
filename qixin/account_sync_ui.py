"""Settings dialog for the Qixin account and desktop synchronization."""
from __future__ import annotations

import os
import tkinter as tk
from tkinter import messagebox, ttk

from .account_sync import DesktopSync, SyncApi, SyncHttpError


def open_account_sync(app) -> None:
    if app.store.demo:
        messagebox.showinfo("账号同步", "请打开正式版栖心。演示档案不会上传。", parent=app.root)
        return
    if not hasattr(app, "account_sync_panel"):
        app.account_sync_panel = AccountPanel(app)
    app.account_sync_panel.open()


class AccountPanel:
    def __init__(self, app) -> None:
        self.app = app
        self.client = None
        self.dialog = None
        self.timer = None
        self.busy = False
        self.conflicts = 0
        self.status = tk.StringVar(app.root, "登录后同步待办、日程、心情和随笔。")

    def open(self) -> None:
        if self.dialog is not None and self.dialog.winfo_exists():
            self.dialog.lift()
            return
        box = self.dialog = tk.Toplevel(self.app.root)
        box.title("栖心账号同步")
        box.transient(self.app.root)
        box.minsize(430, 290)
        body = ttk.Frame(box, padding=22)
        body.pack(fill="both", expand=True)
        ttk.Label(body, textvariable=self.status, wraplength=415).pack(anchor="w", pady=(0, 12))
        self.fields = {}
        for key, label, value in (
            ("origin", "同步服务器", os.getenv("QIXIN_SYNC_URL", "")),
            ("username", "用户名", self.client.session["username"] if self.client else ""),
            ("password", "密码", ""),
            ("invite", "邀请码（仅注册）", ""),
        ):
            row = ttk.Frame(body)
            row.pack(fill="x", pady=3)
            ttk.Label(row, text=label, width=18).pack(side="left")
            field = ttk.Entry(row, show="*" if key in {"password", "invite"} else "")
            field.insert(0, value)
            field.pack(side="left", fill="x", expand=True)
            self.fields[key] = field
        buttons = ttk.Frame(body)
        buttons.pack(fill="x", pady=(14, 6))
        self.signin_button = ttk.Button(buttons, text="登录", command=lambda: self.sign_in(False))
        self.register_button = ttk.Button(buttons, text="注册", command=lambda: self.sign_in(True))
        self.sync_button = ttk.Button(buttons, text="立即同步", command=self.sync)
        self.signout_button = ttk.Button(buttons, text="退出账号", command=self.sign_out)
        for button in (self.signin_button, self.register_button, self.sync_button, self.signout_button):
            button.pack(side="left", padx=(0, 6))
        self.resolve_button = ttk.Button(body, text="处理同步冲突", command=self.resolve)
        self.resolve_button.pack(anchor="w")
        self.refresh_controls()

    def refresh_controls(self) -> None:
        if self.dialog is None or not self.dialog.winfo_exists():
            return
        for control in (*self.fields.values(), self.signin_button, self.register_button):
            control.configure(state="disabled" if self.busy or self.client else "normal")
        for control in (self.sync_button, self.signout_button):
            control.configure(state="normal" if self.client and not self.busy else "disabled")
        self.resolve_button.configure(state="normal" if self.conflicts and not self.busy else "disabled")

    def run(self, status, work, ready, failed=None) -> None:
        self.busy = True
        self.status.set(status)
        self.refresh_controls()

        def done(value):
            self.busy = False
            ready(value)
            self.refresh_controls()

        def error(message):
            self.busy = False
            self.status.set(str(message))
            if failed is not None:
                failed()
            self.refresh_controls()

        self.app._run_background(work, done, error)

    def sign_in(self, register: bool) -> None:
        if self.busy or self.client:
            return
        values = {key: field.get() for key, field in self.fields.items()}
        if not messagebox.askyesno(
            "开启同步", "登录后将把本机档案中的待办、日程、心情和随笔同步到这个账号。继续吗？",
            parent=self.dialog,
        ):
            return
        self.fields["password"].delete(0, "end")
        self.fields["invite"].delete(0, "end")

        def authenticate():
            origin = values.pop("origin")
            api = SyncApi(origin)
            session = api.post("/v1/register" if register else "/v1/login", values)
            return DesktopSync(self.app.store.path, api, session)

        def connected(client):
            self.client = client
            self.sync()

        self.run("正在连接账号…", authenticate, connected)

    def queue_sync(self) -> None:
        if self.client and self.timer is None:
            self.timer = self.app._schedule_ui(30_000, self.tick)

    def tick(self) -> None:
        self.timer = None
        if self.busy:
            self.queue_sync()
        elif self.client:
            self.sync()

    def pause_for_editor(self) -> None:
        if self.client:
            self.client.set_editing(True)

    def editor_open(self) -> bool:
        editors = (self.app._note_editor, self.app._schedule_dialog)
        return any(editor is not None and editor.window.winfo_exists() for editor in editors)

    def sync(self) -> None:
        client = self.client
        if not client or self.busy:
            return
        if self.editor_open():
            self.status.set("编辑结束后会自动同步。")
            self.queue_sync()
            return
        client.set_editing(False)

        def work():
            try:
                return client.synchronize()
            except SyncHttpError as error:
                if error.status == 401:
                    return None
                raise

        def synced(result):
            if result is None:
                self.client = None
                self.conflicts = 0
                self.status.set("登录已失效，请重新登录。")
                return
            if self.editor_open():
                self.status.set("编辑结束后会自动同步。")
                self.queue_sync()
                return
            changed, self.conflicts = result
            status = f"{client.session['username']} · 已同步"
            if self.conflicts:
                status += f"，有 {self.conflicts} 条冲突待处理"
            self.status.set(status)
            if changed:
                self.app.render()
            self.queue_sync()

        self.run("正在同步…", work, synced, self.queue_sync)

    def resolve(self) -> None:
        client = self.client
        if not client or self.busy:
            return
        if self.editor_open():
            self.status.set("请先结束编辑，再处理同步冲突。")
            return
        prefer_local = messagebox.askyesnocancel(
            "处理冲突", "有记录在两台设备上同时修改。选「是」保留本机版本，选「否」使用云端版本。"
            "该选择应用于当前所有冲突，选「取消」稍后处理。", parent=self.dialog,
        )
        if prefer_local is None:
            return

        def resolved(_):
            self.conflicts = 0
            self.app.render()
            self.sync()

        self.run("正在处理冲突…", lambda: client.resolve_conflicts(prefer_local), resolved)

    def sign_out(self) -> None:
        client = self.client
        if not client or self.busy:
            return

        def logout():
            try:
                client.api.post("/v1/logout", {}, client.session["token"])
            except SyncHttpError as error:
                if error.status != 401:
                    raise

        def signed_out(_):
            self.client = None
            self.conflicts = 0
            self.status.set("已退出账号。已同步的记录仍保留在当前桌面档案。")

        self.run("正在退出…", logout, signed_out)

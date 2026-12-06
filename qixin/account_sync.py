"""Desktop adapter for the optional Qixin account sync service."""
from __future__ import annotations

import json
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from threading import Lock
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener
from uuid import uuid4

from .content import task_wisdom
from .notes import NOTES_SCHEMA

TABLES = {
    "task": ("tasks", ("created_at", "local_date", "title", "quote_id", "done", "completed_at")),
    "schedule": ("schedule_events", ("created_at", "local_date", "title", "start_time", "note")),
    "mood": ("mood_entries", ("created_at", "local_date", "mood", "activity", "weather", "temperature", "note")),
    "note": ("notes", ("created_at", "updated_at", "local_date", "title", "body_json")),
}
SCHEMA = """
CREATE TABLE IF NOT EXISTS sync_identity (
    singleton INTEGER PRIMARY KEY CHECK(singleton=1), server TEXT NOT NULL,
    account TEXT NOT NULL, cursor INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS sync_links (
    id TEXT PRIMARY KEY, kind TEXT NOT NULL, local_id INTEGER,
    revision INTEGER NOT NULL DEFAULT 0, baseline TEXT, conflict TEXT,
    UNIQUE(kind, local_id)
);
"""


class SyncHttpError(Exception):
    def __init__(self, status: int, message: str) -> None:
        super().__init__(message)
        self.status = status


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def pack(data):
    return None if data is None else json.dumps(data, ensure_ascii=False, sort_keys=True,
                                                 separators=(",", ":"), allow_nan=False)


class SyncApi:
    def __init__(self, origin: str) -> None:
        self.origin = origin.strip().rstrip("/")
        parsed = urlsplit(self.origin)
        local = parsed.hostname in {"localhost", "127.0.0.1", "::1"}
        if (not parsed.hostname or parsed.username is not None or parsed.path or parsed.query or parsed.fragment
                or (parsed.scheme != "https" and not (local and parsed.scheme == "http"))):
            raise ValueError("同步服务需要 HTTPS 根地址")
        self.opener = build_opener(NoRedirect())

    def post(self, path: str, body: dict, token: str = "") -> dict:
        headers = {"Content-Type": "application/json", "User-Agent": "Qixin-Desktop/1"}
        if token:
            headers["Authorization"] = "Bearer " + token
        request = Request(self.origin + path, data=pack(body).encode("utf-8"), headers=headers)
        try:
            with self.opener.open(request, timeout=20) as response:
                result = json.loads(response.read(5 * 1024 * 1024))
        except HTTPError as error:
            try:
                message = json.loads(error.read(8192)).get("error")
            except (AttributeError, ValueError):
                message = None
            raise SyncHttpError(error.code, message or f"云端暂时不可用（HTTP {error.code}）") from error
        if not isinstance(result, dict):
            raise ValueError("云端响应格式有误")
        return result


class DesktopSync:
    def __init__(self, path: Path, api: SyncApi, session: dict) -> None:
        self.path = path
        self.api = api
        self.session = session
        self._apply_lock = Lock()
        self._editing = False
        with self._connect() as conn:
            conn.executescript(SCHEMA + NOTES_SCHEMA)
            conn.execute("BEGIN IMMEDIATE")
            identity = conn.execute("SELECT server, account FROM sync_identity WHERE singleton=1").fetchone()
            expected = (api.origin, session["account_id"])
            if identity is None:
                conn.execute("INSERT INTO sync_identity(singleton, server, account) VALUES(1, ?, ?)", expected)
            elif identity["account"] != session["account_id"]:
                raise ValueError("这个本地档案已绑定其他账号。请切换登录账号，或使用独立的本地档案。")
            elif identity["server"] != api.origin:
                conn.execute("UPDATE sync_identity SET server=? WHERE singleton=1", (api.origin,))

    @contextmanager
    def _connect(self):
        conn = sqlite3.connect(self.path, timeout=8)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys=ON")
        try:
            with conn:
                yield conn
        finally:
            conn.close()

    @staticmethod
    def _local(conn, kind: str, local_id: int | None):
        table, keys = TABLES[kind]
        row = conn.execute(f"SELECT {', '.join(keys)} FROM {table} WHERE id=?", (local_id,)).fetchone()
        return dict(row) if row else None

    def _prepare(self):
        with self._connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            for kind, (table, _) in TABLES.items():
                new = conn.execute(f"""SELECT data.id FROM {table} AS data WHERE NOT EXISTS (
                    SELECT 1 FROM sync_links WHERE kind=? AND local_id=data.id)""", (kind,)).fetchall()
                conn.executemany("INSERT INTO sync_links(id, kind, local_id) VALUES(?,?,?)",
                                 [(uuid4().hex, kind, item[0]) for item in new])
            cursor = conn.execute("SELECT cursor FROM sync_identity WHERE singleton=1").fetchone()[0]
            changes = []
            for row in conn.execute("SELECT * FROM sync_links WHERE conflict IS NULL"):
                data = self._local(conn, row["kind"], row["local_id"])
                if pack(data) == row["baseline"] and (row["revision"] or data is None):
                    continue
                changes.append({"id": row["id"], "kind": row["kind"],
                                "revision": row["revision"], "data": data})
                if len(changes) == 12:
                    break
            return cursor, changes

    @staticmethod
    def _replace_local(conn, link, row):
        kind, data = row["kind"], row["data"]
        table, keys = TABLES[kind]
        local_id = link["local_id"] if link else None
        if data is None:
            conn.execute(f"DELETE FROM {table} WHERE id=?", (local_id,))
            return None
        values = [data[key] for key in keys]
        if kind == "task" and not data["quote_id"]:
            values[keys.index("quote_id")] = task_wisdom(data["title"])["id"]
        if local_id is not None and DesktopSync._local(conn, kind, local_id) is not None:
            conn.execute(f"UPDATE {table} SET {', '.join(key + '=?' for key in keys)} WHERE id=?",
                         (*values, local_id))
            return local_id
        inserted = conn.execute(f"INSERT INTO {table} ({', '.join(keys)}) VALUES({', '.join('?' for _ in keys)})",
                                values)
        return inserted.lastrowid

    def _accept(self, conn, row, link):
        local_id = self._replace_local(conn, link, row)
        local = self._local(conn, row["kind"], local_id)
        conn.execute("""INSERT INTO sync_links(id,kind,local_id,revision,baseline,conflict)
                     VALUES(?,?,?,?,?,NULL) ON CONFLICT(id) DO UPDATE SET local_id=excluded.local_id,
                     revision=excluded.revision, baseline=excluded.baseline, conflict=NULL""",
                     (row["id"], row["kind"], local_id, row["revision"], pack(local)))

    def _reconcile(self, conn, row) -> int:
        link = conn.execute("SELECT * FROM sync_links WHERE id=?", (row["id"],)).fetchone()
        if link and row["revision"] <= link["revision"]:
            return 0
        local = self._local(conn, link["kind"], link["local_id"]) if link else None
        if link and pack(local) != link["baseline"] and local != row["data"]:
            conn.execute("UPDATE sync_links SET conflict=? WHERE id=?", (pack(row), row["id"]))
            return 0
        self._accept(conn, row, link)
        return int(local != row["data"])

    def resolve_conflicts(self, prefer_local: bool) -> None:
        with self._connect() as conn:
            conn.execute("BEGIN IMMEDIATE")
            for link in conn.execute("SELECT * FROM sync_links WHERE conflict IS NOT NULL").fetchall():
                row = json.loads(link["conflict"])
                if prefer_local:
                    conn.execute("UPDATE sync_links SET revision=?, baseline=?, conflict=NULL WHERE id=?",
                                 (row["revision"], pack(row["data"]), row["id"]))
                else:
                    self._accept(conn, row, link)

    def set_editing(self, editing: bool) -> None:
        with self._apply_lock:
            self._editing = editing

    def synchronize(self) -> tuple[int, int]:
        received = conflicts = 0
        for _ in range(12):
            cursor, changes = self._prepare()
            result = self.api.post("/v1/sync", {"after": cursor, "changes": changes}, self.session["token"])
            with self._apply_lock, self._connect() as conn:
                if self._editing:
                    break
                conn.execute("BEGIN IMMEDIATE")
                for outcome in result["results"]:
                    row = outcome["row"]
                    if outcome["applied"]:
                        conn.execute("UPDATE sync_links SET revision=?, baseline=?, conflict=NULL WHERE id=?",
                                     (row["revision"], pack(row["data"]), row["id"]))
                    else:
                        conn.execute("UPDATE sync_links SET conflict=? WHERE id=?", (pack(row), row["id"]))
                for row in result["rows"]:
                    received += self._reconcile(conn, row)
                conn.execute("UPDATE sync_identity SET cursor=? WHERE singleton=1", (result["after"],))
                conflicts = conn.execute("SELECT COUNT(*) FROM sync_links WHERE conflict IS NOT NULL").fetchone()[0]
            if not result["more"] and len(changes) < 12:
                break
        return received, conflicts

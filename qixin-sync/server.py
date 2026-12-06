"""Account and revision-based synchronization for Qixin's desktop and Android clients."""
from __future__ import annotations

import hashlib
import hmac
import json
import math
import os
import re
import secrets
import sqlite3
import time
from contextlib import contextmanager
from datetime import date, datetime
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

MAX_REQUEST = 2 * 1024 * 1024
MAX_RECORD = 96 * 1024
SESSION_AGE = 30 * 86400
USER_NAME = re.compile(r"[a-z0-9][a-z0-9_.-]{2,31}")
RECORD_ID = re.compile(r"[a-f0-9]{32}")
TOKEN = re.compile(r"[A-Za-z0-9_-]{43}")

FIELDS = {
    "task": ("created_at", "local_date", "title", "quote_id", "done", "completed_at"),
    "schedule": ("created_at", "local_date", "title", "start_time", "note"),
    "mood": ("created_at", "local_date", "mood", "activity", "weather", "temperature", "note"),
    "note": ("created_at", "updated_at", "local_date", "title", "body_json"),
}

SCHEMA = (
    """CREATE TABLE IF NOT EXISTS accounts (
       id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, salt TEXT NOT NULL,
       password_hash TEXT NOT NULL, head BIGINT NOT NULL DEFAULT 0)""",
    """CREATE TABLE IF NOT EXISTS sessions (
       digest TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id),
       expires BIGINT NOT NULL)""",
    """CREATE TABLE IF NOT EXISTS records (
       account_id TEXT NOT NULL REFERENCES accounts(id), id TEXT NOT NULL,
       kind TEXT NOT NULL, revision BIGINT NOT NULL, data TEXT,
       PRIMARY KEY (account_id, id))""",
    "CREATE UNIQUE INDEX IF NOT EXISTS records_revision ON records(account_id, revision)",
    """CREATE TABLE IF NOT EXISTS auth_limits (
       name TEXT PRIMARY KEY, window BIGINT NOT NULL, count INTEGER NOT NULL)""",
)


class ApiError(Exception):
    def __init__(self, status: int, message: str) -> None:
        super().__init__(message)
        self.status = status


def encode(value) -> str:
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False)


def digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def hash_password(password: str, salt: str) -> str:
    return hashlib.scrypt(password.encode("utf-8"), salt=bytes.fromhex(salt),
                          n=32768, r=8, p=1, maxmem=64 * 1024 * 1024).hex()


def text_field(value, limit: int, *, required=False) -> bool:
    return type(value) is str and "\x00" not in value and len(value) <= limit and (not required or bool(value.strip()))


def validate_data(kind: str, data):
    if data is None:
        return
    try:
        valid = type(data) is dict and set(data) == set(FIELDS[kind])
        if not valid or len(encode(data).encode("utf-8")) > MAX_RECORD:
            raise ValueError
        if date.fromisoformat(data["local_date"]).isoformat() != data["local_date"]:
            raise ValueError
        for key in ("created_at", "updated_at", "completed_at"):
            if key in data and not (key == "completed_at" and data[key] is None):
                if not text_field(data[key], 40, required=True):
                    raise ValueError
                datetime.fromisoformat(data[key])
        for key, limit in (("title", 500), ("quote_id", 100), ("mood", 100),
                           ("activity", 500), ("weather", 100), ("note", 12000)):
            if key in data and not text_field(data[key], limit, required=key == "mood" or key == "title" and kind != "note"):
                raise ValueError
        if kind == "task" and (type(data["done"]) is not int or data["done"] not in (0, 1)):
            raise ValueError
        if kind == "schedule" and (type(data["start_time"]) is not str or (
                data["start_time"] and not re.fullmatch(r"(?:[01]\d|2[0-3]):[0-5]\d", data["start_time"]))):
            raise ValueError
        if kind == "mood" and data["temperature"] is not None:
            if type(data["temperature"]) not in (int, float) or not math.isfinite(data["temperature"]):
                raise ValueError
        if kind == "note":
            runs = json.loads(data["body_json"])
            if type(runs) is not list or any(
                type(run) is not dict or not text_field(run.get("text"), 80000) for run in runs
            ):
                raise ValueError
    except (ValueError, KeyError, TypeError, OverflowError, RecursionError) as exc:
        raise ApiError(400, "记录格式有误或内容超过同步上限") from exc


class Database:
    def __init__(self, path: str, postgres: str = "") -> None:
        self.path = path
        self.postgres = postgres
        if postgres:
            import psycopg
            self.connect_postgres = psycopg.connect
        else:
            Path(path).parent.mkdir(parents=True, exist_ok=True)
        with self.transaction() as execute:
            for statement in SCHEMA:
                execute(statement)

    @contextmanager
    def transaction(self):
        conn = (self.connect_postgres(self.postgres, connect_timeout=5) if self.postgres
                else sqlite3.connect(self.path, timeout=10))
        try:
            if not self.postgres:
                conn.execute("PRAGMA foreign_keys=ON")
                conn.execute("BEGIN IMMEDIATE")
            yield lambda query, args=(): conn.execute(query.replace("?", "%s") if self.postgres else query, args)
            conn.commit()
        except BaseException:
            conn.rollback()
            raise
        finally:
            conn.close()


class SyncService:
    def __init__(self, db: Database, invite: str) -> None:
        self.db = db
        self.invite_digest = digest(invite) if invite else ""

    def _rate_limit(self, username: str) -> None:
        window = int(time.time()) // 600
        with self.db.transaction() as execute:
            execute("DELETE FROM auth_limits WHERE window < ?", (window - 1,))
            blocked = False
            for name, limit in (("*", 150), (username, 12)):
                count = execute(
                    """INSERT INTO auth_limits(name,window,count) VALUES(?,?,1)
                       ON CONFLICT(name) DO UPDATE SET count=CASE WHEN auth_limits.window=excluded.window
                       THEN auth_limits.count+1 ELSE 1 END, window=excluded.window RETURNING count""",
                    (name, window),
                ).fetchone()[0]
                blocked |= count > limit
        if blocked:
            raise ApiError(429, "尝试次数过多，请稍后重试")

    def auth(self, request: dict, *, register: bool) -> dict:
        username = request.get("username", "")
        password = request.get("password", "")
        if type(username) is not str or not USER_NAME.fullmatch(username.lower()):
            raise ApiError(400, "用户名须为 3–32 位英文字母、数字或 ._-")
        username = username.lower()
        if not text_field(password, 128, required=True) or (register and len(password) < 12):
            raise ApiError(400, "注册密码须为 12–128 个字符" if register else "请输入密码")
        self._rate_limit(username)
        if register:
            invite = request.get("invite", "")
            if not self.invite_digest or not text_field(invite, 200) or not hmac.compare_digest(
                digest(invite), self.invite_digest
            ):
                raise ApiError(403, "请提供有效的邀请码")
            principal = secrets.token_hex(16)
            salt = secrets.token_hex(16)
            password_hash = hash_password(password, salt)
            with self.db.transaction() as execute:
                added = execute(
                    """INSERT INTO accounts(id,username,salt,password_hash) VALUES(?,?,?,?)
                       ON CONFLICT(username) DO NOTHING RETURNING id""",
                    (principal, username, salt, password_hash),
                ).fetchone()
            if not added:
                raise ApiError(409, "用户名已被使用")
        else:
            with self.db.transaction() as execute:
                account = execute("SELECT id,salt,password_hash FROM accounts WHERE username=?", (username,)).fetchone()
            actual = hash_password(password, account[1] if account else "00" * 16)
            if not account or not hmac.compare_digest(actual, account[2]):
                raise ApiError(401, "用户名或密码错误")
            principal = account[0]
        token = secrets.token_urlsafe(32)
        expires = int(time.time()) + SESSION_AGE
        with self.db.transaction() as execute:
            execute("DELETE FROM sessions WHERE expires<=?", (int(time.time()),))
            execute("INSERT INTO sessions(digest,account_id,expires) VALUES(?,?,?)", (digest(token), principal, expires))
        return {"account_id": principal, "username": username, "token": token}

    @staticmethod
    def _principal(execute, token: str) -> str:
        if not TOKEN.fullmatch(token):
            raise ApiError(401, "请先登录")
        row = execute("SELECT account_id FROM sessions WHERE digest=? AND expires>?",
                      (digest(token), int(time.time()))).fetchone()
        if row is None:
            raise ApiError(401, "登录已失效，请重新登录")
        return row[0]

    def logout(self, token: str) -> dict:
        with self.db.transaction() as execute:
            self._principal(execute, token)
            execute("DELETE FROM sessions WHERE digest=?", (digest(token),))
        return {"ok": True}

    @staticmethod
    def _row(row) -> dict:
        return {"id": row[0], "kind": row[1], "revision": row[2],
                "data": json.loads(row[3]) if row[3] is not None else None}

    def sync(self, token: str, request: dict) -> dict:
        after = request.get("after", 0)
        changes = request.get("changes", [])
        if type(after) is not int or not (0 <= after < 2**63) or type(changes) is not list or len(changes) > 20:
            raise ApiError(400, "同步请求格式有误")
        seen = set()
        for change in changes:
            if type(change) is not dict or set(change) != {"id", "kind", "revision", "data"}:
                raise ApiError(400, "同步变更格式有误")
            identifier, kind, revision = change["id"], change["kind"], change["revision"]
            if (type(identifier) is not str or not RECORD_ID.fullmatch(identifier) or identifier in seen
                    or type(kind) is not str or kind not in FIELDS or type(revision) is not int
                    or not 0 <= revision < 2**63):
                raise ApiError(400, "同步变更格式有误")
            seen.add(identifier)
            validate_data(kind, change["data"])
        results = []
        with self.db.transaction() as execute:
            account = self._principal(execute, token)
            if changes:
                execute("UPDATE accounts SET head=head WHERE id=?", (account,))
            head = execute("SELECT head FROM accounts WHERE id=?", (account,)).fetchone()[0]
            if after > head:
                raise ApiError(409, "云端同步位置已变化")
            for change in changes:
                identifier, kind, revision = change["id"], change["kind"], change["revision"]
                data = None if change["data"] is None else encode(change["data"])
                current = execute(
                    "SELECT id,kind,revision,data FROM records WHERE account_id=? AND id=?",
                    (account, identifier),
                ).fetchone()
                if current and current[1] != kind:
                    raise ApiError(409, "记录类别不一致")
                if current and current[3] == data:
                    results.append({"applied": True, "row": self._row(current)})
                    continue
                if revision != (current[2] if current else 0):
                    results.append({"applied": False, "row": self._row(current) if current else
                                    {"id": identifier, "kind": kind, "revision": 0, "data": None}})
                    continue
                head += 1
                execute(
                    """INSERT INTO records(account_id,id,kind,revision,data) VALUES(?,?,?,?,?)
                       ON CONFLICT(account_id,id) DO UPDATE SET revision=excluded.revision,data=excluded.data""",
                    (account, identifier, kind, head, data),
                )
                results.append({"applied": True, "row": self._row((identifier, kind, head, data))})
            if changes:
                execute("UPDATE accounts SET head=? WHERE id=?", (head, account))
            rows = execute(
                """SELECT id,kind,revision,data FROM records WHERE account_id=? AND revision>?
                   ORDER BY revision LIMIT 21""",
                (account, after),
            ).fetchall()
        page = [self._row(row) for row in rows[:20]]
        return {"rows": page, "after": page[-1]["revision"] if page else after, "more": len(rows) > 20,
                "results": results}


class Handler(BaseHTTPRequestHandler):
    timeout = 10

    def log_message(self, format, *args):
        pass

    def send_json(self, status: int, value: dict) -> None:
        payload = encode(value).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self) -> None:
        if self.path == "/healthz":
            self.send_json(200, {"status": "ok", "service": "qixin-sync"})
        else:
            self.send_json(404, {"error": "地址不存在"})

    def do_POST(self) -> None:
        service = self.server.sync_service
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 1 <= size <= MAX_REQUEST:
                raise ApiError(413, "请求内容过大或为空")
            if self.headers.get_content_type() != "application/json":
                raise ApiError(415, "请求须使用 JSON")
            body = json.loads(self.rfile.read(size))
            if type(body) is not dict:
                raise ApiError(400, "请求格式有误")
            token = self.headers.get("Authorization", "").removeprefix("Bearer ")
            if self.path in {"/v1/login", "/v1/register"}:
                response = service.auth(body, register=self.path == "/v1/register")
            elif self.path == "/v1/logout":
                response = service.logout(token)
            elif self.path == "/v1/sync":
                response = service.sync(token, body)
            else:
                raise ApiError(404, "地址不存在")
        except ApiError as error:
            self.send_json(error.status, {"error": str(error)})
            return
        except (ValueError, RecursionError):
            self.send_json(400, {"error": "请求格式有误"})
            return
        except (BrokenPipeError, ConnectionResetError):
            return
        except Exception as error:
            print(f"Request failed: {type(error).__name__}", flush=True)
            self.send_json(503, {"error": "同步服务暂时不可用"})
            return
        self.send_json(200, response)


def main() -> None:
    url = os.getenv("DATABASE_URL", "")
    path = os.getenv("QIXIN_SYNC_DB", "")
    if not (url or path):
        raise SystemExit("Configure persistent storage with DATABASE_URL or QIXIN_SYNC_DB.")
    service = SyncService(Database(path, url), os.getenv("QIXIN_SYNC_INVITE", ""))
    with HTTPServer((os.getenv("QIXIN_SYNC_BIND", "127.0.0.1"), int(os.getenv("PORT", "8081"))), Handler) as server:
        server.sync_service = service
        server.serve_forever()


if __name__ == "__main__":
    main()

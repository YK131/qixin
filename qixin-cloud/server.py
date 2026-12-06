"""Read-only API for the desktop client's campus announcements."""
import json
import os
from datetime import datetime
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from threading import Event, Thread
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, build_opener

from qixin.news import SIGNUP_TIMEZONE, NewsService, _http_get, _item_to_dict


SOURCES = {"wjx.seu.edu.cn", "mp.weixin.qq.com"}


def check_source(url: str) -> None:
    target = urlsplit(url)
    if (target.scheme != "https" or target.hostname not in SOURCES
            or target.username is not None or target.port not in {None, 443}):
        raise ValueError("Unsupported announcement source")


class SourceRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        check_source(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch_source(url: str) -> tuple[str, str]:
    check_source(url)
    return _http_get(url, opener=build_opener(SourceRedirect()))


class AnnouncementFeed:
    def __init__(self) -> None:
        self.service = NewsService(Path("/tmp/qixin-news"), source_get=fetch_source)
        self.payload: bytes | None = None

    def refresh(self, stop: Event) -> None:
        while not stop.is_set():
            feed = self.service.fetch(force=True)
            if feed.live:
                items = [_item_to_dict(item) for item in feed.items if urlsplit(item.url).hostname in SOURCES]
                if items:
                    fetched = datetime.fromisoformat(feed.fetched_at).astimezone(SIGNUP_TIMEZONE)
                    self.payload = encode({
                        "version": 1, "live": True, "fetched_at": fetched.isoformat(timespec="seconds"),
                        "items": items,
                    })
                    stop.wait(15 * 60)
                    continue
            self.payload = None
            print("Campus announcement refresh unavailable", flush=True)
            stop.wait(60)


def encode(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False).encode("utf-8")


class Handler(BaseHTTPRequestHandler):
    timeout = 5

    def do_GET(self) -> None:
        if self.path in {"/", "/healthz"}:
            status, body = 200, encode({"status": "ok", "service": "qixin-news"})
        elif self.path == "/api/news":
            body = self.server.feed.payload
            status, body = (200, body) if body else (503, encode({"live": False}))
        else:
            status, body = 404, encode({"error": "not_found"})
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "public, max-age=60" if self.path == "/api/news" and status == 200 else "no-store")
        self.end_headers()
        self.wfile.write(body)


def main() -> None:
    stop = Event()
    with HTTPServer(("0.0.0.0", int(os.environ.get("PORT", "8080"))), Handler) as server:
        server.feed = AnnouncementFeed()
        Thread(target=server.feed.refresh, args=(stop,), daemon=True).start()
        try:
            server.serve_forever()
        finally:
            stop.set()


if __name__ == "__main__":
    main()

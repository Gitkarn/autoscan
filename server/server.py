#!/usr/bin/env python3
"""autoscan PC server: receives photos from the phone and lists them in a web page. Stdlib only."""
import hmac
import html
import mimetypes
import os
import re
import secrets
import shutil
import socket
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, quote, unquote, urlparse

MAX_BYTES = 100 * 1024 * 1024
IMG_EXT = {".jpg", ".jpeg", ".png", ".webp", ".heic"}


def safe_name(raw):
    """Client-supplied filename -> harmless basename, or '' if unusable."""
    name = re.sub(r"[^\w.\-]", "_", Path(unquote(raw or "")).name).lstrip(".")
    return name if Path(name).suffix.lower() in IMG_EXT else ""


def unique_path(photos, name):
    base = f"{time.strftime('%Y%m%d-%H%M%S')}_{name}"
    path, n = photos / base, 1
    while path.exists():  # shortcut: check-then-rename race, fine for one phone uploading serially
        path = photos / f"{Path(base).stem}-{n}{Path(base).suffix}"
        n += 1
    return path


def list_photos(photos):
    files = [p for p in photos.iterdir()
             if p.is_file() and not p.name.startswith(".") and p.suffix.lower() in IMG_EXT]
    return sorted(files, key=lambda p: p.stat().st_mtime, reverse=True)


class Handler(BaseHTTPRequestHandler):
    def _authed(self):
        given = self.headers.get("X-Token") or (parse_qs(urlparse(self.path).query).get("t") or [""])[0]
        if hmac.compare_digest(given.encode(), self.server.token.encode()):
            return True
        self.send_error(401)
        return False

    def do_POST(self):
        if urlparse(self.path).path != "/upload":
            return self.send_error(404)
        if not self._authed():
            return
        try:
            size = int(self.headers.get("Content-Length", ""))
        except ValueError:
            return self.send_error(411)
        if size <= 0:
            return self.send_error(400, "empty body")
        if size > MAX_BYTES:
            return self.send_error(413)
        name = safe_name(self.headers.get("X-Filename"))
        if not name:
            return self.send_error(400, "bad filename")

        photos = self.server.photos
        tmp = photos / f".{secrets.token_hex(4)}.part"
        remaining = size
        with open(tmp, "wb") as f:
            while remaining:
                chunk = self.rfile.read(min(65536, remaining))
                if not chunk:
                    break
                f.write(chunk)
                remaining -= len(chunk)
        if remaining:  # connection dropped mid-upload: keep nothing half-written
            tmp.unlink()
            return self.send_error(400, "truncated")
        final = unique_path(photos, name)
        os.replace(tmp, final)
        body = final.name.encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        print(f"saved {final.name} ({size} bytes)", flush=True)

    def do_GET(self):
        if not self._authed():
            return
        path = urlparse(self.path).path
        if path == "/":
            return self._page()
        if path.startswith("/photos/"):
            f = self.server.photos / Path(unquote(path[len("/photos/"):])).name  # .name drops any ../
            if f.is_file() and not f.name.startswith(".") and f.suffix.lower() in IMG_EXT:
                self.send_response(200)
                self.send_header("Content-Type", mimetypes.guess_type(f.name)[0] or "application/octet-stream")
                self.send_header("Content-Length", str(f.stat().st_size))
                self.send_header("Cache-Control", "max-age=3600")
                self.end_headers()
                with open(f, "rb") as fh:
                    shutil.copyfileobj(fh, self.wfile)
                return
        self.send_error(404)

    def _page(self):
        t = quote(self.server.token)
        files = list_photos(self.server.photos)
        cells = "".join(
            f'<a href="/photos/{quote(p.name)}?t={t}"><img loading="lazy" src="/photos/{quote(p.name)}?t={t}">'
            f"<span>{html.escape(p.name)}</span></a>"
            for p in files)
        body = f"""<!doctype html><meta charset="utf-8"><meta http-equiv="refresh" content="5">
<title>autoscan</title>
<style>body{{font:14px sans-serif;margin:16px}}main{{display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:12px}}
a{{color:inherit;text-decoration:none}}img{{width:100%;aspect-ratio:1;object-fit:cover;background:#eee}}span{{display:block;font-size:11px;word-break:break-all}}</style>
<h1>autoscan — 사진 {len(files)}장</h1><main>{cells}</main>""".encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def make_server(photos, token, host="0.0.0.0", port=8000):
    photos.mkdir(parents=True, exist_ok=True)
    srv = ThreadingHTTPServer((host, port), Handler)
    srv.photos, srv.token = photos, token
    return srv


def load_token(path):
    if os.environ.get("AUTOSCAN_TOKEN"):
        return os.environ["AUTOSCAN_TOKEN"]
    if not path.exists():
        path.write_text(secrets.token_hex(8))
        path.chmod(0o600)
    return path.read_text().strip()


def lan_ip():
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try:
            s.connect(("10.255.255.255", 1))  # UDP connect sends nothing; just picks the outbound interface
            return s.getsockname()[0]
        except OSError:
            return "127.0.0.1"


if __name__ == "__main__":
    here = Path(__file__).parent
    token = load_token(here / ".token")
    port = int(os.environ.get("PORT", 8000))
    srv = make_server(Path(os.environ.get("AUTOSCAN_DIR", here / "photos")), token, port=port)
    print(f"앱에 입력: URL=http://{lan_ip()}:{port}  token={token}")
    print(f"PC 브라우저: http://localhost:{port}/?t={token}", flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        sys.exit(0)

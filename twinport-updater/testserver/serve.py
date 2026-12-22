#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# dependencies = []
# ///
"""Fake GitHub Releases for testing the Twinport updater end to end (debuggable builds only).

Serves a folder holding `<repo>-<version>.apk`, `SHA256SUMS`, `update.json` (make them with `portkit release-assets`) and an
optional `notes.md` as:
  GET /repos/<owner>/<repo>/releases/latest   one release JSON
  GET /repos/<owner>/<repo>/releases          a list with that release
  GET /assets/<file>                          the files

  uv run testserver/serve.py <folder> [--port 8000] [--tag v0.2.0] [--prerelease]
"""
import argparse
import json
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ASSETS = re.compile(r"^(.+-[0-9][0-9.]*\.apk|SHA256SUMS|update\.json)$")


def release_json(folder: Path, base: str, tag: str, prerelease: bool) -> dict:
    notes = folder / "notes.md"
    assets = [
        {"name": p.name, "size": p.stat().st_size, "browser_download_url": f"{base}/assets/{p.name}"}
        for p in sorted(folder.iterdir()) if p.is_file() and ASSETS.match(p.name)
    ]
    return {
        "tag_name": tag, "name": tag, "draft": False, "prerelease": prerelease, "html_url": f"{base}/release/{tag}",
        "body": notes.read_text() if notes.is_file() else "Test release from the local test server.",
        "assets": assets,
    }


def make_handler(folder: Path, tag: str, prerelease: bool):
    class H(BaseHTTPRequestHandler):
        def _send(self, code: int, body: bytes, ctype: str):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            base = f"http://{self.headers.get('Host', 'localhost')}"
            path = self.path.split("?")[0]
            rel = release_json(folder, base, tag, prerelease)
            if re.fullmatch(r"/repos/[^/]+/[^/]+/releases/latest", path):
                # Like GitHub, `latest` never returns a pre-release.
                if prerelease:
                    return self._send(404, b'{"message":"Not Found"}', "application/json")
                return self._send(200, json.dumps(rel).encode(), "application/json")
            if re.fullmatch(r"/repos/[^/]+/[^/]+/releases", path):
                return self._send(200, json.dumps([rel]).encode(), "application/json")
            if path.startswith("/assets/"):
                name = path.removeprefix("/assets/")
                if ASSETS.match(name) and (folder / name).is_file():
                    return self._send(200, (folder / name).read_bytes(), "application/octet-stream")
            self._send(404, b'{"message":"Not Found"}', "application/json")

    return H


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("folder", type=Path)
    ap.add_argument("--port", type=int, default=8000)
    ap.add_argument("--tag", default="v9.9.9")
    ap.add_argument("--prerelease", action="store_true")
    a = ap.parse_args()
    if not a.folder.is_dir():
        ap.error(f"not a folder: {a.folder}")
    srv = ThreadingHTTPServer(("127.0.0.1", a.port), make_handler(a.folder, a.tag, a.prerelease))
    print(f"serving {a.folder} on http://127.0.0.1:{a.port} (tag {a.tag}); Ctrl-C to stop")
    srv.serve_forever()


if __name__ == "__main__":
    main()

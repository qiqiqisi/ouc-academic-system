"""Serve and test the historical design preview on Windows."""
import functools
import subprocess
import sys
import threading
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

root = Path(__file__).resolve().parents[1]


class Handler(SimpleHTTPRequestHandler):
    def log_message(self, format, *args):
        pass


handler = functools.partial(Handler, directory=str(root / "docs"))
with ThreadingHTTPServer(("127.0.0.1", 18731), handler) as server:
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        result = subprocess.run([sys.executable, str(root / "scripts/test-design-preview.py")], cwd=root)
    finally:
        server.shutdown()
        thread.join(timeout=5)
sys.exit(result.returncode)

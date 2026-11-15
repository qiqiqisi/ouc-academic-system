"""Windows-safe server lifecycle after upstream shell=True helper leaked children."""
import functools
import subprocess
import sys
import threading
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.request import urlopen

root = Path(__file__).resolve().parents[1]
class Handler(SimpleHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

class Server(ThreadingHTTPServer):
    allow_reuse_address = False
    daemon_threads = True

with Server(('127.0.0.1',18731),functools.partial(Handler,directory=str(root/'docs'))) as server, Server(('127.0.0.1',18732),functools.partial(Handler,directory=str(root/'ouc-academic-system/dist'))) as react_server:
    threads=[threading.Thread(target=s.serve_forever,daemon=True) for s in [server,react_server]]
    for thread in threads: thread.start()
    try:
        with urlopen('http://127.0.0.1:18731/design-preview.html',timeout=5) as response:
            assert response.status==200
        results=[subprocess.run([sys.executable,str(root/'scripts'/script)],cwd=root).returncode for script in ['test-design-preview.py','test-react-shell.py']]
    finally:
        server.shutdown()
        react_server.shutdown()
        for thread in threads: thread.join(timeout=5)
sys.exit(max(results))

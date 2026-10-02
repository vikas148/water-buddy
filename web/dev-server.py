"""Serves web/public like Firebase Hosting does, for trying the page locally.

Requests Hosting rewrites to the API (see firebase.json) go to the local backend instead.
Usage: python web/dev-server.py [port] [api]   (defaults: 3001, http://localhost:8080)
On the Android emulator, open http://10.0.2.2:3001/
"""
import http.server
import os
import sys
import urllib.error
import urllib.request

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 3001
API = sys.argv[2] if len(sys.argv) > 2 else 'http://localhost:8080'
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'public')
PROXIED = ('/v1/waitlist', '/privacy', '/delete-account')


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT, **kwargs)

    def _proxy(self):
        body = self.rfile.read(int(self.headers.get('Content-Length') or 0)) or None
        headers = {k: v for k, v in self.headers.items() if k.lower() in ('content-type', 'accept')}
        headers['X-Forwarded-For'] = self.client_address[0]
        req = urllib.request.Request(API + self.path, data=body, headers=headers, method=self.command)
        try:
            with urllib.request.urlopen(req) as res:
                status, data, ctype = res.status, res.read(), res.headers.get('Content-Type', '')
        except urllib.error.HTTPError as e:
            status, data, ctype = e.code, e.read(), e.headers.get('Content-Type', '')
        self.send_response(status)
        self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.startswith(PROXIED):
            return self._proxy()
        return super().do_GET()

    def do_POST(self):
        if self.path.startswith(PROXIED):
            return self._proxy()
        self.send_error(405)


print(f'http://localhost:{PORT}/  (API: {API})')
http.server.ThreadingHTTPServer(('0.0.0.0', PORT), Handler).serve_forever()

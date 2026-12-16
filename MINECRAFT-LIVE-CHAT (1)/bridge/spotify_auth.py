"""Mengambil refresh token Spotify (Authorization Code + PKCE, tanpa client secret).

Langkah sekali saja:
 1. Buka https://developer.spotify.com/dashboard, buat aplikasi, catat Client ID.
 2. Di pengaturan aplikasi, tambahkan Redirect URI persis: http://127.0.0.1:8888/callback
    (Spotify tidak menerima "localhost"; pakai 127.0.0.1 dan sertakan port).
 3. Jalankan:  python spotify_auth.py --client-id ID_KAMU [--save]
 4. Setujui akses di browser. Refresh token dicetak di terminal; --save menuliskannya ke config.json.
 5. Isi Client ID dan refresh token yang sama di pengaturan mod (halaman Spotify) bila mau.
"""
import argparse
import base64
import hashlib
import http.server
import json
import secrets
import threading
import urllib.parse
import urllib.request
import webbrowser
from pathlib import Path

SCOPES = "user-read-currently-playing user-read-playback-state"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--client-id", required=True)
    ap.add_argument("--port", type=int, default=8888)
    ap.add_argument("--save", action="store_true", help="tulis ke config.json di folder ini")
    args = ap.parse_args()

    redirect = f"http://127.0.0.1:{args.port}/callback"
    verifier = secrets.token_urlsafe(64)[:100]
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    state = secrets.token_urlsafe(16)
    url = "https://accounts.spotify.com/authorize?" + urllib.parse.urlencode({
        "client_id": args.client_id, "response_type": "code", "redirect_uri": redirect,
        "scope": SCOPES, "code_challenge_method": "S256", "code_challenge": challenge, "state": state,
    })

    result = {}
    done = threading.Event()

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            if urllib.parse.urlparse(self.path).path != "/callback":
                self.send_response(404)
                self.end_headers()
                return
            result["code"] = (q.get("code") or [None])[0]
            result["state"] = (q.get("state") or [None])[0]
            result["error"] = (q.get("error") or [None])[0]
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write("Selesai. Kamu boleh menutup tab ini.".encode())
            done.set()

        def log_message(self, *a):
            pass

    server = http.server.HTTPServer(("127.0.0.1", args.port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    print("Membuka browser untuk izin Spotify. Jika tidak terbuka, salin alamat ini:\n" + url + "\n")
    webbrowser.open(url)
    done.wait(300)
    server.shutdown()

    if result.get("error") or not result.get("code") or result.get("state") != state:
        raise SystemExit(f"Gagal: {result.get('error') or 'tidak ada kode / state tidak cocok'}")

    form = urllib.parse.urlencode({
        "grant_type": "authorization_code", "code": result["code"], "redirect_uri": redirect,
        "client_id": args.client_id, "code_verifier": verifier,
    }).encode()
    req = urllib.request.Request("https://accounts.spotify.com/api/token", data=form,
                                 headers={"Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(req, timeout=20) as r:
        tok = json.loads(r.read().decode())
    refresh = tok.get("refresh_token")
    if not refresh:
        raise SystemExit("Spotify tidak mengembalikan refresh token.")
    print("REFRESH TOKEN (simpan, jangan dibagikan):\n" + refresh)

    if args.save:
        import paths
        p = paths.ensure_config()
        cfg = json.loads(p.read_text(encoding="utf-8"))
        sp = cfg.setdefault("spotify", {})
        sp.update({"enabled": True, "client_id": args.client_id, "refresh_token": refresh})
        p.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print("Tersimpan di config.json")


if __name__ == "__main__":
    main()

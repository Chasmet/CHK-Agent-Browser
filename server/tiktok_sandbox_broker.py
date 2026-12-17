"""Opt-in WSGI middleware for an EXISTING HTTPS service. No standalone server.

Use a registered TikTok *sandbox* with Web Login Kit and video.upload only.
The application's client_secret is supplied privately on the existing server.
No automatic publishing, scheduling, token refresh or persistence.
"""
import hashlib
import hmac
import json
import re
import secrets
import threading
import time
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler

TOKEN_ENDPOINT = "https://open.tiktokapis.com/v2/oauth/token/"
AUTH_ENDPOINT = "https://www.tiktok.com/v2/auth/authorize/"
SCOPES = "user.info.basic,video.upload"
PREFIX = "/tiktok-sandbox"
TTL = 600
MAX_SESSIONS = 32


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class TikTokSandboxBroker:
    def __init__(self, app, *, client_key, client_secret, redirect_uri, sandbox=False,
                 exchange=None, clock=time.monotonic):
        self.app = app
        u = urlsplit(redirect_uri)
        if not sandbox or not client_key or not client_secret or u.scheme != "https" or not u.hostname or u.username or u.password or u.query or u.fragment or u.path != PREFIX + "/callback" or u.port not in (None, 443):
            raise ValueError("A registered HTTPS TikTok sandbox callback and server credentials are required.")
        self.client_key = client_key
        self.client_secret = client_secret
        self.redirect_uri = redirect_uri
        self.exchange = exchange or self._exchange
        self.clock = clock
        self.lock = threading.Lock()
        self.sessions = {}

    def _exchange(self, code):
        data = urlencode({"client_key": self.client_key, "client_secret": self.client_secret,
                          "code": code, "grant_type": "authorization_code",
                          "redirect_uri": self.redirect_uri}).encode()
        request = Request(TOKEN_ENDPOINT, data=data,
                          headers={"Content-Type": "application/x-www-form-urlencoded"},
                          method="POST")
        with build_opener(NoRedirect()).open(request, timeout=20) as response:
            raw = response.read(64 * 1024 + 1)
        if len(raw) > 64 * 1024:
            raise ValueError("oversized token response")
        return json.loads(raw)

    def _purge(self):
        now = self.clock()
        for key in list(self.sessions):
            if self.sessions[key]["expires"] <= now:
                del self.sessions[key]

    @staticmethod
    def _reply(start_response, status, payload, html=False):
        data = (payload if html else json.dumps(payload, separators=(",", ":"))).encode()
        start_response(status, [
            ("Content-Type", "text/html; charset=utf-8" if html else "application/json; charset=utf-8"),
            ("Content-Length", str(len(data))), ("Cache-Control", "no-store"),
            ("Referrer-Policy", "no-referrer"), ("X-Content-Type-Options", "nosniff"),
            ("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"),
        ])
        return [data]

    @staticmethod
    def _body(environ):
        length = int(environ.get("CONTENT_LENGTH") or "0")
        if length < 1 or length > 4096:
            raise ValueError("invalid length")
        data = json.loads(environ["wsgi.input"].read(length))
        if not isinstance(data, dict):
            raise ValueError("invalid body")
        return data

    def __call__(self, environ, start_response):
        path, method = environ.get("PATH_INFO", ""), environ.get("REQUEST_METHOD", "")
        if not path.startswith(PREFIX + "/"):
            return self.app(environ, start_response)
        reply = lambda status, value: self._reply(start_response, status, value)
        if path == PREFIX + "/callback" and method == "GET":
            # Never include the authorization code, state, access token or provider error in HTML.
            try:
                query = parse_qs(environ.get("QUERY_STRING", ""), max_num_fields=12)
                state = query.get("state", [""])[0]
                code = query.get("code", [""])[0]
                with self.lock:
                    self._purge()
                    candidates = [s for s in self.sessions.values()
                                  if hmac.compare_digest(s["state"], state) and s["result"] is None and not s["exchanging"]]
                    if len(candidates) != 1:
                        raise ValueError("invalid state")
                    s = candidates[0]
                    s["exchanging"] = True
                result = {"state": "denied", "mode": "sandbox"}
                if code and not query.get("error"):
                    try:
                        token = self.exchange(code)
                        scope = str(token.get("scope", ""))
                        if not token.get("error") and token.get("access_token") and token.get("open_id") and {"user.info.basic", "video.upload"}.issubset(set(re.split("[, ]+", scope))) and int(token.get("expires_in", 0)) >= 60:
                            result = {"state": "authorized", "mode": "sandbox", "access_token": token["access_token"],
                                      "open_id": token["open_id"], "scope": scope, "expires_in": min(3600,int(token["expires_in"]))}
                    except Exception:
                        pass
                with self.lock:
                    if s["expires"] > self.clock():
                        s["result"] = result
                return self._reply(start_response, "200 OK",
                                   "<!doctype html><meta charset=utf-8><title>TikTok test</title><p>Retourne dans Cut pour vérifier l’autorisation. Tu peux fermer cette page.</p>", True)
            except Exception:
                return self._reply(start_response, "400 Bad Request",
                                   "<!doctype html><meta charset=utf-8><title>TikTok test</title><p>Session invalide ou expirée. Retourne dans Cut.</p>", True)
        if method != "POST" or path not in (PREFIX + "/start", PREFIX + "/poll"):
            return reply("404 Not Found", {"error": "not_found"})
        try:
            body = self._body(environ)
            with self.lock:
                self._purge()
                if path.endswith("/start"):
                    challenge = body.get("challenge")
                    if not isinstance(challenge,str) or not re.fullmatch("[0-9a-f]{64}",challenge):
                        return reply("400 Bad Request", {"error": "invalid_challenge"})
                    if len(self.sessions)>=MAX_SESSIONS:
                        return reply("429 Too Many Requests", {"error": "sandbox_busy"})
                    sid,state = secrets.token_urlsafe(32),secrets.token_urlsafe(32)
                    self.sessions[sid] = {"challenge":challenge,"state":state,"expires":self.clock()+TTL,
                                          "exchanging":False,"result":None}
                    url=AUTH_ENDPOINT+"?"+urlencode({"client_key":self.client_key,"scope":SCOPES,
                        "response_type":"code","redirect_uri":self.redirect_uri,"state":state})
                    return reply("200 OK",{"mode":"sandbox","session_id":sid,"authorization_url":url})
                sid, verifier = body.get("session_id"), body.get("verifier")
                if not isinstance(sid,str) or not isinstance(verifier,str) or not re.fullmatch("[A-Za-z0-9_-]{43}",verifier):
                    return reply("400 Bad Request",{"error":"invalid_session"})
                s=self.sessions.get(sid)
                if s is None or not hmac.compare_digest(s["challenge"],hashlib.sha256(verifier.encode("ascii")).hexdigest()):
                    return reply("404 Not Found",{"error":"invalid_session"})
                if s["result"] is None:
                    return reply("200 OK",{"state":"pending","mode":"sandbox"})
                result=s["result"]
                del self.sessions[sid]  # Tokens can only be claimed once by the initiating device.
                return reply("200 OK",result)
        except Exception:
            return reply("400 Bad Request",{"error":"invalid_request"})


def wrap_existing_app(app, env):
    """Call from the existing WSGI app factory; disabled unless sandbox is configured."""
    if env.get("TIKTOK_SANDBOX_ENABLED") != "1":
        return app
    return TikTokSandboxBroker(app, client_key=env.get("TIKTOK_SANDBOX_CLIENT_KEY",""),
                              client_secret=env.get("TIKTOK_SANDBOX_CLIENT_SECRET",""),
                              redirect_uri=env.get("TIKTOK_SANDBOX_REDIRECT_URI",""), sandbox=True)

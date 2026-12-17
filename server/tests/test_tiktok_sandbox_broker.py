import hashlib
import io
import json
import unittest
from urllib.parse import parse_qs, urlsplit, urlencode
from server.tiktok_sandbox_broker import TikTokSandboxBroker, wrap_existing_app

def existing(e,s):
    s("200 OK",[])
    return [b"existing route"]

def call(app,path,body=None,query=""):
    raw=json.dumps(body).encode() if body is not None else b""
    meta=[]
    result=b"".join(app({"PATH_INFO":path,"REQUEST_METHOD":"POST" if body is not None else "GET",
                         "QUERY_STRING":query,"wsgi.input":io.BytesIO(raw),"CONTENT_LENGTH":str(len(raw))},
                        lambda status, headers:meta.extend([status,headers])))
    return meta[0],result

class BrokerTests(unittest.TestCase):
    def setUp(self):
        self.clock=0
        self.claims=[]
        def exchange(code):
            self.claims.append(code)
            return {"access_token":"fake-token-not-real","open_id":"test-account",
                    "scope":"user.info.basic,video.upload","expires_in":86400,"refresh_token":"never-return"}
        self.client=TikTokSandboxBroker(existing,client_key="sandbox-key",client_secret="sandbox-secret",
            redirect_uri="https://example.test/tiktok-sandbox/callback",sandbox=True,
            exchange=exchange,clock=lambda:self.clock)
        self.verifier="a"*43
    def begin(self):
        status,raw=call(self.client,"/tiktok-sandbox/start",{"challenge":hashlib.sha256(self.verifier.encode()).hexdigest()})
        self.assertEqual(status,"200 OK")
        out=json.loads(raw); self.assertNotIn("sandbox-secret",raw.decode())
        q=parse_qs(urlsplit(out["authorization_url"]).query)
        self.assertEqual(q["scope"],["user.info.basic,video.upload"])
        return out["session_id"],q["state"][0]
    def poll(self,sid,verifier=None):
        return call(self.client,"/tiktok-sandbox/poll",{"session_id":sid,"verifier":verifier or self.verifier})
    def test_existing_unaffected(self):
        self.assertEqual(call(self.client,"/old")[1],b"existing route")
        self.assertIs(wrap_existing_app(existing,{}),existing)
    def test_oauth_one_time_and_scope(self):
        sid,state=self.begin()
        self.assertEqual(json.loads(self.poll(sid)[1])["state"],"pending")
        self.assertEqual(self.poll(sid,"b"*43)[0],"404 Not Found")
        status,html=call(self.client,"/tiktok-sandbox/callback",query=urlencode({"state":state,"code":"code-test"}))
        self.assertEqual(status,"200 OK")
        self.assertNotIn(b"fake-token",html)
        result=json.loads(self.poll(sid)[1]);self.assertEqual(result["state"],"authorized")
        self.assertEqual(result["open_id"],"test-account")
        self.assertNotIn("refresh_token",result);self.assertEqual(result["expires_in"],3600)
        self.assertEqual(self.poll(sid)[0],"404 Not Found")
        self.assertEqual(self.claims,["code-test"])
    def test_wrong_state_and_expiry(self):
        sid,state=self.begin()
        self.assertEqual(call(self.client,"/tiktok-sandbox/callback",query=urlencode({"state":"wrong","code":"a"}))[0],"400 Bad Request")
        self.clock=601
        self.assertEqual(self.poll(sid)[0],"404 Not Found")
        self.assertEqual(self.claims,[])
    def test_denial(self):
        sid,state=self.begin()
        call(self.client,"/tiktok-sandbox/callback",query=urlencode({"state":state,"error":"access_denied"}))
        self.assertEqual(json.loads(self.poll(sid)[1])["state"],"denied")
        self.assertEqual(self.claims,[])
    def test_production_and_non_https_rejected(self):
        for sandbox,redirect in [(False,"https://a.example/tiktok-sandbox/callback"),(True,"http://a.example/tiktok-sandbox/callback")]:
            with self.assertRaises(ValueError):
                TikTokSandboxBroker(existing,client_key="x",client_secret="y",redirect_uri=redirect,sandbox=sandbox)

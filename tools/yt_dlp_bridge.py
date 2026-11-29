#!/usr/bin/env python3
"""Tiny personal yt-dlp bridge for Moosic. Bind it only to a trusted network."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse
import json, os, subprocess
OUT = os.environ.get("MOOSIC_DOWNLOAD_DIR", os.path.expanduser("~/Music/Moosic"))
class Bridge(BaseHTTPRequestHandler):
    def send_json(self, value, status=200):
        body=json.dumps(value).encode();self.send_response(status);self.send_header("Content-Type","application/json");self.send_header("Content-Length",str(len(body)));self.end_headers();self.wfile.write(body)
    def do_GET(self):
        p=urlparse(self.path); q=parse_qs(p.query); term=q.get("q",[""])[0]; ident=q.get("id",[""])[0]
        try:
            if p.path=="/search":
                raw=subprocess.check_output(["yt-dlp","--flat-playlist","--dump-single-json",f"ytsearch10:{term}"],text=True)
                self.send_json([{ "id":x["id"], "title":x["title"], "channel":x.get("channel") or x.get("uploader","") } for x in json.loads(raw).get("entries",[])])
            elif p.path=="/download":
                os.makedirs(OUT,exist_ok=True);subprocess.Popen(["yt-dlp","-x","--audio-format","mp3","-o",os.path.join(OUT,"%(title)s.%(ext)s"),f"https://www.youtube.com/watch?v={ident}"])
                self.send_json({"queued":True})
            else:self.send_json({"error":"not found"},404)
        except Exception as e:self.send_json({"error":str(e)},500)
if __name__=="__main__": ThreadingHTTPServer(("0.0.0.0",8080),Bridge).serve_forever()

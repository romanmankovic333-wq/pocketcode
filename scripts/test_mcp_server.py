#!/usr/bin/env python3
"""Минимальный тестовый MCP-сервер (HTTP/SSE Streamable HTTP) для проверки PocketCode."""
import json
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SESSIONS = set()


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length)
        try:
            req = json.loads(raw)
        except Exception:
            self.send_response(400)
            self.end_headers()
            return
        method = req.get("method")
        if method == "initialize":
            sid = str(uuid.uuid4())
            SESSIONS.add(sid)
            result = {
                "protocolVersion": "2025-06-18",
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "pocketcode-test", "version": "1.0"},
            }
            self._json({"jsonrpc": "2.0", "id": req.get("id"), "result": result}, {"Mcp-Session-Id": sid})
        elif method == "notifications/initialized":
            self.send_response(202)
            self.send_header("Content-Length", "0")
            self.end_headers()
        elif method == "tools/list":
            self._json({
                "jsonrpc": "2.0",
                "id": req.get("id"),
                "result": {
                    "tools": [{
                        "name": "echo",
                        "description": "Echo text back (test MCP tool)",
                        "inputSchema": {
                            "type": "object",
                            "properties": {"text": {"type": "string", "description": "Text to echo"}},
                            "required": ["text"],
                        },
                    }],
                },
            })
        elif method == "tools/call":
            params = req.get("params", {})
            name = params.get("name")
            args = params.get("arguments", {})
            if name == "echo":
                result = {"content": [{"type": "text", "text": "echo: " + str(args.get("text", ""))}], "isError": False}
            else:
                result = {"content": [{"type": "text", "text": "unknown tool: " + str(name)}], "isError": True}
            self._json({"jsonrpc": "2.0", "id": req.get("id"), "result": result})
        else:
            self._json({"jsonrpc": "2.0", "id": req.get("id"), "error": {"code": -32601, "message": "Method not found"}})

    def log_message(self, fmt, *args):
        pass

    def _json(self, obj, headers=None):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 8765), Handler).serve_forever()

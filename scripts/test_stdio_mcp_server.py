#!/usr/bin/env python3
"""Минимальный тестовый stdio MCP-сервер (newline-delimited JSON) для проверки PocketCode."""
import json
import sys


def handle(req):
    method = req.get("method")
    if method == "initialize":
        return {
            "jsonrpc": "2.0",
            "id": req.get("id"),
            "result": {
                "protocolVersion": "2025-06-18",
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "pocketcode-stdio-test", "version": "1.0"},
            },
        }
    if method == "notifications/initialized":
        return None
    if method == "tools/list":
        return {
            "jsonrpc": "2.0",
            "id": req.get("id"),
            "result": {
                "tools": [{
                    "name": "echo",
                    "description": "Echo text back (test stdio MCP tool)",
                    "inputSchema": {
                        "type": "object",
                        "properties": {"text": {"type": "string"}},
                        "required": ["text"],
                    },
                }],
            },
        }
    if method == "tools/call":
        params = req.get("params", {})
        if params.get("name") == "echo":
            text = str(params.get("arguments", {}).get("text", ""))
            result = {"content": [{"type": "text", "text": "stdio echo: " + text}], "isError": False}
        else:
            result = {"content": [{"type": "text", "text": "unknown tool"}], "isError": True}
        return {"jsonrpc": "2.0", "id": req.get("id"), "result": result}
    return {
        "jsonrpc": "2.0",
        "id": req.get("id"),
        "error": {"code": -32601, "message": "Method not found"},
    }


for raw in sys.stdin:
    line = raw.strip()
    if not line:
        continue
    try:
        request = json.loads(line)
    except Exception:
        continue
    response = handle(request)
    if response is not None:
        sys.stdout.write(json.dumps(response, ensure_ascii=False) + "\n")
        sys.stdout.flush()

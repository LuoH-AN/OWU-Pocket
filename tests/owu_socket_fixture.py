"""Isolated OWU contract fixture for Actions; never connects to a real model or account."""
import asyncio
import copy
import uuid
import base64
import hashlib
from urllib.parse import urlencode

from aiohttp import web
import socketio

sio = socketio.AsyncServer(async_mode="aiohttp", cors_allowed_origins="*")
app = web.Application()
sio.attach(app, socketio_path="ws/socket.io")
chats = {}
tasks = {}
grants = {}
API_KEY = "sk-fixture-token"
SESSION_TOKEN = "fixture-session-token"


def reset():
    chats.clear()
    chats["fixture-chat"] = {
        "id": "fixture-chat", "title": "Socket.IO 网页对话", "write_access": True, "run_ids": [],
        "chat": {"models": ["fixture-model"], "machine_id": "", "history": {
            "currentId": "previous-answer", "messages": {
                "previous-user": {"id": "previous-user", "role": "user", "parentId": None, "content": "之前的问题"},
                "previous-answer": {"id": "previous-answer", "role": "assistant", "parentId": "previous-user", "content": "之前的回答", "done": True},
            }
        }},
    }


reset()


@sio.event
async def connect(sid, environ, auth):
    return (auth or {}).get("token") == SESSION_TOKEN


@sio.on("events:chat")
async def room(sid, data):
    return True


async def emit(chat_id, mid, kind, data, sid):
    await sio.emit("events", {"chat_id": chat_id, "message_id": mid, "data": {"type": kind, "data": data}}, to=sid)


async def complete(body, chat, sid, mid, run_id):
    try:
        await asyncio.sleep(0.2)
        question = {
            "interaction_id": str(uuid.uuid4()), "questions": [{"id": "style", "header": "回复风格",
            "question": "这次希望怎样回答？", "options": [{"label": "简洁回答", "description": "直接给出结论"},
            {"label": "详细回答", "description": "给出更多解释"}]}], "allow_other": True,
        }
        answer = await sio.call("events", {"chat_id": chat["id"], "message_id": mid,
            "data": {"type": "request:user_input", "data": question}}, to=sid, timeout=30)
        assert answer["status"] == "answered" and answer["answers"]["style"]["label"] == "简洁回答"
        message = chat["chat"]["history"]["messages"][mid]
        for text in ["Socket.IO", "Socket.IO 原生续聊成功"]:
            message["output"] = [{"type": "reasoning", "summary": [{"type": "summary_text", "text": "已收到你的选择"}]},
                {"type": "message", "content": [{"type": "output_text", "text": text}]}]
            await emit(chat["id"], mid, "chat:completion", {"output": copy.deepcopy(message["output"])}, sid)
            await asyncio.sleep(0.2)
        message["done"] = True
        chat["run_ids"] = []
        await emit(chat["id"], mid, "chat:completion", {"output": message["output"], "done": True}, sid)
    except asyncio.CancelledError:
        chats[chat["id"]]["run_ids"] = []
        raise
    except Exception as error:
        chat["run_ids"] = []
        await emit(chat["id"], mid, "chat:message:error", {"error": {"content": str(error)}}, sid)


async def handle(request):
    path = request.path
    if path == "/api/v1/auths/sessions/requests":
        body = await request.json()
        key = str(uuid.uuid4())
        grants[key] = body
        return web.json_response({"session_id": key})
    if path.startswith("/auth/sessions/"):
        key = path.rsplit("/", 1)[1]
        assert key in grants
        return web.Response(text=f'<!doctype html><html><body><h1>OWU native login</h1><a href="/test/native-authorize?session_id={key}">Authorize Open Web UI</a></body></html>', content_type="text/html")
    if path == "/test/native-authorize":
        key = request.query["session_id"]
        grant = grants[key]
        grant["approved"] = True
        return web.HTTPFound(grant["redirect_uri"] + "?" + urlencode({"state": grant["state"], "code": key}))
    if path == "/api/v1/auths/sessions/exchange":
        body = await request.json()
        grant = grants[body["session_id"]]
        assert grant.get("approved") is True and body["code"] == body["session_id"]
        assert body["redirect_uri"] == grant["redirect_uri"]
        challenge = base64.urlsafe_b64encode(hashlib.sha256(body["code_verifier"].encode()).digest()).decode().rstrip("=")
        assert challenge == grant["code_challenge"]
        print("Native session: human authorization and PKCE exchange passed", flush=True)
        return web.json_response({"token": SESSION_TOKEN, "refresh_token": "fixture-refresh", "expires_at": int(__import__('time').time()) + 900})
    if path == "/test/reset":
        reset()
        return web.json_response({"ok": True})
    if path == "/api/v1/auths/signin":
        return web.json_response({"token": "fixture-token", "id": "fixture-user", "name": "测试账号"})
    if request.headers.get("Authorization") not in {f"Bearer {API_KEY}", f"Bearer {SESSION_TOKEN}"}:
        return web.json_response({"detail": "Unauthorized"}, status=401)
    if path == "/api/v1/auths/":
        if request.headers.get("Authorization") == f"Bearer {API_KEY}":
            return web.json_response({"detail": "A human session is required."}, status=403)
        return web.json_response({"id": "fixture-user", "name": "测试账号"})
    if path == "/api/v1/auths/signout":
        return web.json_response({"status": True})
    if path == "/api/version":
        return web.json_response({"version": "0.14.3"})
    if path == "/api/models":
        return web.json_response({"data": [{"id": "fixture-model", "name": "测试模型"}]})
    if path in {"/api/v1/machines/", "/api/v1/tools/"}:
        return web.json_response([])
    if path == "/api/v1/knowledge/":
        return web.json_response({"items": [], "total": 0})
    if path == "/api/v1/chats/":
        return web.json_response([{ "id": key, "title": chat["title"]} for key, chat in chats.items()])
    if path == "/api/v1/chats/new":
        body = await request.json()
        key = str(uuid.uuid4())
        chats[key] = {"id": key, "title": body["chat"]["title"], "write_access": True, "run_ids": [], "chat": body["chat"]}
        return web.json_response(chats[key])
    if path == "/api/chat/completions":
        body = await request.json()
        sid = body["session_id"]
        assert sid in sio.manager.rooms["/"][None]
        chat = chats[body["chat_id"]]
        user = body["user_message"]
        mid = body["id"]
        run_id = str(uuid.uuid4())
        history = chat["chat"]["history"]
        history["messages"][user["id"]] = user
        history["messages"][mid] = {"id": mid, "parentId": user["id"], "role": "assistant", "content": "", "done": False}
        history["currentId"] = mid
        chat["run_ids"] = [run_id]
        tasks[run_id] = asyncio.create_task(complete(body, chat, sid, mid, run_id))
        return web.json_response({"status": True, "chat_id": chat["id"], "run_ids": [run_id]})
    if path.startswith("/api/v1/chats/"):
        key = path.removeprefix("/api/v1/chats/")
        if key in chats:
            if request.method == "POST":
                patch = (await request.json())["chat"]
                chats[key]["chat"].update(patch)
            return web.json_response(chats[key])
    return web.json_response({"detail": "Not found"}, status=404)


app.router.add_route("*", "/{tail:.*}", handle)
if __name__ == "__main__":
    web.run_app(app, host="127.0.0.1", port=8089)

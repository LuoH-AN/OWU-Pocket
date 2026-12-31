"""Exercise the OWU client UI against an isolated OWU Socket.IO service in Actions."""
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree


def adb(*args):
    return subprocess.check_output(["adb", *args], stderr=subprocess.STDOUT)


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/owu-window.xml")
    xml = adb("shell", "cat", "/sdcard/owu-window.xml")
    return ElementTree.fromstring(xml).iter("node")


def find(predicate, timeout=45):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            for node in nodes():
                if predicate(node):
                    return node
        except subprocess.CalledProcessError:
            pass
        time.sleep(1)
    screenshot("owu-ui-failure")
    Path("screenshots/owu-ui-failure.xml").write_bytes(adb("shell", "cat", "/sdcard/owu-window.xml"))
    Path("android-crashes.txt").write_bytes(adb("logcat", "-d", "-s", "AndroidRuntime:E"))
    raise AssertionError("Expected OWU client UI element was not found")


def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def long_press(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    x, y = str((x1 + x2) // 2), str((y1 + y2) // 2)
    adb("shell", "input", "swipe", x, y, x, y, "800")


def label(*values):
    return find(lambda n: n.attrib.get("text", "") in values)


def fill_field(value, clear=0):
    tap(find(lambda n: n.attrib.get("class") == "android.widget.EditText"))
    if clear:
        adb("shell", "input", "keyevent", "123", *(["67"] * clear))
    adb("shell", "input", "text", value)
    adb("shell", "input", "keyevent", "4")


def verify_folders():
    tap(text("工作分组"))
    tap(text("代码分组"))
    text("Socket.IO 网页对话")
    assert not any(n.attrib.get("text") in {"Tasks", "Remote", "任务", "远程"} for n in nodes())
    screenshot("owu-folder-tree")
    tap(label("New folder", "新建分组"))
    fill_field("Mobile")
    tap(label("Save", "保存"))
    long_press(text("Mobile"))
    tap(label("Rename", "重命名"))
    fill_field("Renamed", clear=6)
    tap(label("Save", "保存"))
    text("Renamed")
    long_press(text("Socket.IO 网页对话"))
    tap(label("Move to folder", "移动到分组"))
    tap(text("Renamed"))
    tap(label("Save", "保存"))
    # New folders start collapsed; expand the destination to reveal the moved chat.
    tap(text("Renamed"))
    text("Socket.IO 网页对话")
    screenshot("owu-moved-chat")
    # Delete the group using the explicit keep-chats action and then continue the same history.
    long_press(text("Renamed"))
    tap(label("Delete", "删除"))
    tap(label("Delete", "删除"))
    text("Socket.IO 网页对话")
    screenshot("owu-ungrouped-chat")


def text(value):
    return find(lambda n: value in n.attrib.get("text", ""))


def screenshot(name):
    Path("screenshots").mkdir(exist_ok=True)
    Path(f"screenshots/{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def authorize_native_login():
    deadline = time.monotonic() + 90
    onboarding = {"Accept & continue", "Use without an account", "No thanks", "Got it"}
    while time.monotonic() < deadline:
        try:
            visible = list(nodes())
        except subprocess.CalledProcessError:
            time.sleep(1)
            continue
        for node in visible:
            label = node.attrib.get("text", "") or node.attrib.get("content-desc", "")
            if "Authorize Open Web UI" in label:
                screenshot("owu-native-authorization")
                tap(node)
                return
        for node in visible:
            if node.attrib.get("text", "") in onboarding:
                tap(node)
                break
        time.sleep(1)
    raise AssertionError("OWU native authorization page was not displayed")


if __name__ == "__main__":
    try:
        authorize_native_login()
        text("登录成功")
        # Returning to the app is a user action; Android can block background activity launches.
        adb("shell", "am", "start", "-n", "io.github.luohan.openwebui.screenshots/com.newoether.agora.MainActivity")
        tap(find(lambda n: n.attrib.get("content-desc") == "Menu"))
        verify_folders()
        tap(text("Socket.IO 网页对话"))
        text("之前的回答")
        screenshot("owu-history-original-ui")
        tap(find(lambda n: n.attrib.get("class") == "android.widget.EditText"))
        adb("shell", "input", "text", "Continue")
        adb("shell", "input", "keyevent", "4")
        tap(find(lambda n: n.attrib.get("content-desc", "").lower() in {"action", "send", "send message"}))
        text("这次希望怎样回答")
        screenshot("owu-question-original-ui")
        tap(text("简洁回答"))
        tap(find(lambda n: n.attrib.get("text", "").lower() in {"send", "send answers", "submit"}))
        text("原生续聊成功")
        screenshot("owu-reply-original-ui")
        print("OWU client UI: folder CRUD, moving chats, remote history, Socket.IO run and native question passed")
    finally:
        screenshot("owu-final-screen")
        Path("android-crashes.txt").write_bytes(adb("logcat", "-d", "-s", "AndroidRuntime:E"))

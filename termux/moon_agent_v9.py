#!/usr/bin/env python3
"""Moon agent v9 for Termux (Boston): merged chat + tasks + app control + APK work.
Same Qwen3 heretic GGUF / llama-server as v3. NO voice. NO screenshot-read.
One `moon` = chat + tasks + search + floating ball online. `tasks` same.
  python ~/moon_agent.py
Helper app (Moon Bridge, accessibility) listens on 127.0.0.1:8765 for app
control; without it, root uiautomator/input fallback is used.
Safe read-only commands auto-run. Changes/deletes/root ask y/N first.
Built-ins (no model round-trip): help, remember, notes, learn, screen, tap,
type, open, back, home, search, project, check, add, remove, undo,
decompile, rebuild, sign, testinstall, rootcheck
"""
import json, os, re, shutil, socket, subprocess, sys, time, urllib.request

DEFAULT_MODEL = os.path.expanduser("~/models/p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf")
MODEL_CONFIG = os.path.expanduser("~/.moon_model")          # chosen GGUF path
GGUF_DIR = "/storage/emulated/0/Download/MoonModels"        # ball app copies picks here
GGUF_MARKER = os.path.join(GGUF_DIR, ".moon-selected-model.txt")

def model_path():
    """Chosen GGUF: ~/.moon_model, else ball-app marker, else default ~/models."""
    try:
        chosen = open(MODEL_CONFIG).read().strip()
        if chosen and os.path.isfile(chosen):
            return chosen
    except OSError:
        pass
    try:
        name = os.path.basename(open(GGUF_MARKER).read().strip())
        cand = os.path.join(GGUF_DIR, name)
        if name.endswith(".gguf") and os.path.isfile(cand):
            return cand
    except OSError:
        pass
    return DEFAULT_MODEL

MODEL = model_path()
SD = "/storage/85A7-6078/moon"
WORK = SD if os.path.isdir("/storage/85A7-6078") else os.path.expanduser("~/moon-work")
os.makedirs(WORK, exist_ok=True)
MEMORY_FILE = os.path.join(WORK, "memory.txt")
LEARN_FILE = os.path.join(WORK, "learnings.txt")
STATE_FILE = os.path.join(WORK, "state.json")
BACKUP_DIR = os.path.join(WORK, "backups")
os.makedirs(BACKUP_DIR, exist_ok=True)
PORT = 8080
BASE = f"http://127.0.0.1:{PORT}"
BRIDGE = ("127.0.0.1", 8765)

SAFE = {"ls", "pwd", "cat", "date", "whoami", "df", "head", "tail", "grep",
        "find", "wc", "termux-battery-status", "termux-wifi-connectioninfo",
        "termux-wifi-scaninfo", "termux-telephony-deviceinfo",
        "termux-clipboard-get", "pm", "dumpsys"}

def is_safe(cmd):
    if any(c in cmd for c in ";&|><`$\\") or "$(" in cmd:
        return False
    parts = cmd.strip().split()
    if not parts or parts[0] not in SAFE:
        return False
    if parts[0] == "pm" and not (len(parts) > 1 and parts[1] in ("list", "path")):
        return False
    if parts[0] == "find" and any(x in cmd for x in ("-delete", "-exec")):
        return False
    return True

def confirm(what):
    print("\nMoon wants to:\n" + what)
    return input("Do it? [y/N] ").strip().lower() == "y"

def run(cmd, timeout=120, shell=True):
    try:
        out = subprocess.run(cmd, shell=shell, capture_output=True,
                             text=True, timeout=timeout)
        return out.returncode, (out.stdout + out.stderr).strip()
    except subprocess.TimeoutExpired:
        return -1, f"(timed out after {timeout}s)"
    except Exception as e:
        return -1, f"(failed: {e})"

def load_text(path, cap=2000):
    try:
        with open(path) as f:
            return f.read().strip()[-cap:]
    except OSError:
        return ""

def append_line(path, line):
    with open(path, "a") as f:
        f.write(line.rstrip() + "\n")

def load_state():
    try:
        with open(STATE_FILE) as f:
            return json.load(f)
    except Exception:
        return {}

def save_state(st):
    with open(STATE_FILE, "w") as f:
        json.dump(st, f)

STATE = load_state()

# ---------- learning memory ----------
def learn(note):
    append_line(LEARN_FILE, f"- [{time.strftime('%Y-%m-%d')}] {note}")
    print("\nMoon: Learned. Saved to learnings file.")

def learn_result(what, ok, detail=""):
    append_line(LEARN_FILE,
                f"- [{time.strftime('%Y-%m-%d')}] {what}: {'worked' if ok else 'failed'}"
                + (f" ({detail[:160]})" if detail else ""))

# ---------- bridge to helper app / root fallback ----------
def bridge(cmd, **kw):
    """Send one JSON command to Moon Bridge helper. Returns dict or None."""
    try:
        with socket.create_connection(BRIDGE, timeout=3) as s:
            s.sendall((json.dumps({"cmd": cmd, **kw}) + "\n").encode())
            data = b""
            s.settimeout(15)
            while not data.endswith(b"\n"):
                chunk = s.recv(65536)
                if not chunk:
                    break
                data += chunk
            return json.loads(data.decode() or "{}")
    except Exception:
        return None

def root_run(cmd, timeout=60):
    return run(f"su -c {json.dumps(cmd)}", timeout=timeout)

def screen_text(delay=0):
    if delay:
        print(f"Switch to the app... reading in {delay}s")
        time.sleep(delay)
    r = bridge("screen")
    if r and r.get("ok"):
        return r.get("text", "(empty screen)"), "bridge"
    rc, out = root_run("uiautomator dump /sdcard/moon-ui.xml >/dev/null 2>&1; cat /sdcard/moon-ui.xml")
    if rc == 0 and "<node" in out:
        texts = re.findall(r'(?:text|content-desc)="([^"]+)"', out)
        seen, lines = set(), []
        for t in texts:
            if t not in seen:
                seen.add(t); lines.append(t)
        return "\n".join(lines) or "(no text on screen)", "root-ui-dump"
    return None, "none"

def tap_target(arg):
    if re.fullmatch(r"\d+\s+\d+", arg.strip()):
        x, y = arg.split()
        r = bridge("tap_xy", x=int(x), y=int(y))
        if r and r.get("ok"):
            return True, "bridge tap"
        rc, _ = root_run(f"input tap {x} {y}")
        return rc == 0, "root input tap"
    r = bridge("tap_text", text=arg)
    if r and r.get("ok"):
        return True, "bridge tap"
    if r and not r.get("ok"):
        return False, r.get("error", "text not found on screen")
    # root fallback: find bounds in ui dump
    rc, out = root_run("uiautomator dump /sdcard/moon-ui.xml >/dev/null 2>&1; cat /sdcard/moon-ui.xml")
    for m in re.finditer(r'(?:text|content-desc)="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', out):
        if arg.lower() in m.group(1).lower():
            cx = (int(m.group(2)) + int(m.group(4))) // 2
            cy = (int(m.group(3)) + int(m.group(5))) // 2
            rc, _ = root_run(f"input tap {cx} {cy}")
            return rc == 0, f"root tap at {cx},{cy}"
    return False, "not found (helper off and root dump had no match)"

def type_text(text):
    r = bridge("type", text=text)
    if r and r.get("ok"):
        return True, "bridge type"
    esc = text.replace(" ", "%s").replace("'", "")
    rc, _ = root_run(f"input text '{esc}'")
    return rc == 0, "root input text"

def open_app(name):
    pkg = name.strip()
    if "." not in pkg:  # partial name -> find package
        rc, out = run("pm list packages")
        hits = [l[8:] for l in out.splitlines()
                if pkg.lower() in l.lower()]
        if len(hits) == 1:
            pkg = hits[0]
        elif hits:
            return False, "matches:\n" + "\n".join(hits[:15]) + "\nSay: open <full.package>"
        else:
            return False, f"no package matching '{name}'"
    r = bridge("open", package=pkg)
    if r and r.get("ok"):
        return True, f"opened {pkg} (bridge)"
    rc, out = run(f"monkey -p {pkg} -c android.intent.category.LAUNCHER 1")
    if rc == 0 and "No activities" not in out:
        return True, f"opened {pkg}"
    rc, out = root_run(f"monkey -p {pkg} -c android.intent.category.LAUNCHER 1")
    return rc == 0, f"opened {pkg} (root)" if rc == 0 else out[:300]

def global_action(action):
    r = bridge(action)
    if r and r.get("ok"):
        return True
    key = {"back": 4, "home": 3, "recents": 187}.get(action, 4)
    rc, _ = root_run(f"input keyevent {key}")
    return rc == 0

# ---------- project / APK work ----------
def project_dir():
    return STATE.get("project", "")

def classify_placement(src, content_head=""):
    """Where a file belongs inside a decompiled APK project."""
    name = os.path.basename(src)
    ext = os.path.splitext(name)[1].lower()
    if ext == ".smali":
        m = re.search(r"\.class\s+(?:public\s+|final\s+|abstract\s+)*L([\w/]+);",
                      content_head)
        if m:
            return f"smali/{m.group(1)}.smali"
        return f"smali/{name}"
    if name == "AndroidManifest.xml":
        return "AndroidManifest.xml"
    if ext == ".so":
        return f"lib/arm64-v8a/{name}"
    if ext in (".gguf", ".bin", ".onnx", ".tflite", ".ttf", ".otf", ".json",
               ".txt", ".mp3", ".wav", ".ogg", ".mp4"):
        return f"assets/{name}"
    if ext == ".xml":
        head = content_head
        if "<resources" in head:
            return f"res/values/{name}"
        if re.search(r"<(LinearLayout|RelativeLayout|FrameLayout|"
                     r"ConstraintLayout|ScrollView|androidx\.|TextView|Button)", head):
            return f"res/layout/{name}"
        if "selector" in head or "shape" in head or "layer-list" in head:
            return f"res/drawable/{name}"
        return f"res/xml/{name}"
    if ext in (".png", ".jpg", ".jpeg", ".webp"):
        return f"res/drawable/{name}"
    if ext in (".java", ".kt"):
        return f"moon-src/{name}  (source only - must compile to smali before rebuild)"
    if ext == ".dex":
        return f"{name}  (extra dex: apktool handles smali, not raw dex - check first)"
    return f"assets/{name}"

def backup_and_log(action, src, dest):
    stamp = time.strftime("%Y%m%d-%H%M%S")
    entry = {"time": stamp, "action": action, "src": src, "dest": dest,
             "backup": ""}
    if dest and os.path.exists(dest):
        b = os.path.join(BACKUP_DIR, f"{stamp}-{os.path.basename(dest)}")
        shutil.copy2(dest, b)
        entry["backup"] = b
    append_line(os.path.join(BACKUP_DIR, "undo.log"), json.dumps(entry))
    return entry

def undo_last():
    log = os.path.join(BACKUP_DIR, "undo.log")
    try:
        lines = open(log).read().strip().splitlines()
    except OSError:
        lines = []
    if not lines:
        print("\nMoon: Nothing to undo.")
        return
    entry = json.loads(lines[-1])
    dest, backup = entry.get("dest", ""), entry.get("backup", "")
    if entry["action"] == "remove" and backup and os.path.exists(backup):
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        shutil.move(backup, dest)
        print(f"\nMoon: Restored {dest}")
    elif backup and os.path.exists(backup):
        shutil.copy2(backup, dest)
        print(f"\nMoon: Restored old version of {dest}")
    elif dest and os.path.exists(dest):
        os.remove(dest)
        print(f"\nMoon: Removed added file {dest}")
    else:
        print("\nMoon: Undo target already gone.")
    with open(log, "w") as f:
        f.write("\n".join(lines[:-1]) + ("\n" if len(lines) > 1 else ""))

def check_project(path):
    problems, notes = [], []
    if not os.path.isdir(path):
        return [f"not a folder: {path}"], notes
    manifest = os.path.join(path, "AndroidManifest.xml")
    if not os.path.exists(manifest):
        problems.append("no AndroidManifest.xml at project root")
    else:
        head = open(manifest, errors="ignore").read(4000)
        m = re.search(r'package="([\w.]+)"', head)
        notes.append(f"package: {m.group(1) if m else 'NOT FOUND in manifest'}")
        if "android:exported" not in head:
            notes.append("no android:exported in manifest (needed on Android 12+ for launcher activity)")
    if not os.path.exists(os.path.join(path, "apktool.yml")):
        problems.append("no apktool.yml - was this decompiled with apktool?")
    for d in ("smali", "res", "assets", "lib"):
        if os.path.isdir(os.path.join(path, d)):
            n = sum(len(f) for _, _, f in os.walk(os.path.join(path, d)))
            notes.append(f"{d}/: {n} files")
    # duplicate smali class check (same relative path in two smali* dirs)
    seen = {}
    for d in os.listdir(path):
        if d.startswith("smali") and os.path.isdir(os.path.join(path, d)):
            for root, _, files in os.walk(os.path.join(path, d)):
                for fn in files:
                    rel = os.path.relpath(os.path.join(root, fn),
                                          os.path.join(path, d))
                    if rel in seen:
                        problems.append(f"duplicate class {rel} in {seen[rel]} and {d}")
                    seen[rel] = d
    return problems, notes

def find_apktool():
    for p in ("~/apktool_3.0.3.jar", "~/apktool.jar",
              "~/storage/downloads/apktool_3.0.3.jar",
              "/storage/emulated/0/Download/apktool_3.0.3.jar"):
        p = os.path.expanduser(p)
        if os.path.exists(p):
            return p
    return ""

def analyze_build_error(log):
    fixes = []
    if "aapt2" in log and ("not found" in log or "No such file" in log):
        fixes.append("aapt2 missing: apktool needs arm64 aapt2 - use Moon ApkTool app rebuild, or put aapt2 in Termux PATH")
    if "resource" in log.lower() and "not found" in log.lower():
        m = re.search(r"resource (\S+) .*not found", log)
        fixes.append(f"missing resource {m.group(1) if m else ''}: file referenced in layout/manifest is not in res/ - add it or remove the reference")
    if "duplicate" in log.lower():
        fixes.append("duplicate file/class: same name in two places - search project and remove one (undo backs it up)")
    if "AndroidManifest.xml" in log and ("error" in log.lower() or "failed" in log.lower()):
        fixes.append("manifest error: check package name, exported flags, and that every activity/service named exists in smali")
    if "smali" in log.lower() and ("error" in log.lower() or "exception" in log.lower()):
        m = re.search(r"([\w/]+\.smali).*?line (\d+)", log)
        fixes.append(f"smali syntax error{f' in {m.group(1)} line {m.group(2)}' if m else ''}: open that file/line and fix the instruction")
    if "OutOfMemory" in log or "Java heap" in log:
        fixes.append("out of memory: rebuild with java -Xmx1024m")
    return fixes

def apktool_cmd(args, timeout=600):
    jar = find_apktool()
    if not jar:
        return -1, "apktool jar not found. Download apktool_3.0.3.jar to ~ first."
    if shutil.which("java") is None:
        return -1, "java not found. Run: pkg install -y openjdk-21"
    return run(f"java -Xmx1024m -jar {jar} {args}", timeout=timeout)

def sign_apk(apk):
    aligned = apk.replace(".apk", "-aligned.apk")
    signed = apk.replace(".apk", "-signed.apk")
    if shutil.which("zipalign"):
        run(f"zipalign -f -p 4 {apk} {aligned}")
        apk_in = aligned if os.path.exists(aligned) else apk
    else:
        apk_in = apk
    ks = os.path.expanduser("~/.moon-debug.keystore")
    if not os.path.exists(ks):
        if not confirm("Create signing key at ~/.moon-debug.keystore (one time)"):
            return ""
        rc, out = run(f"keytool -genkeypair -keystore {ks} -alias moon "
                      f"-keyalg RSA -keysize 2048 -validity 10000 "
                      f"-storepass android -keypass android "
                      f"-dname 'CN=Moon, O=Moon' -noprompt")
        if rc != 0:
            print(out[:500]); return ""
    if shutil.which("apksigner"):
        rc, out = run(f"apksigner sign --ks {ks} --ks-pass pass:android "
                      f"--key-pass pass:android --out {signed} {apk_in}")
        if rc == 0 and os.path.exists(signed):
            return signed
        print(out[:800])
        return ""
    print("\nMoon: apksigner not in Termux PATH. Try: pkg install -y apksigner"
          "\nOr rebuild+sign in Moon ApkTool app. Unsigned APK kept at:", apk)
    return ""

def rebuild_project(path, sign=True):
    out_apk = os.path.join(WORK, "rebuilt.apk")
    print("\nMoon: Rebuilding (can take minutes)...")
    rc, log = apktool_cmd(f"b {path} -o {out_apk}")
    if rc != 0 or not os.path.exists(out_apk):
        print("\n--- rebuild error ---\n" + log[-3000:])
        for fix in analyze_build_error(log):
            print("Fix idea:", fix)
        learn_result(f"rebuild {os.path.basename(path)}", False,
                     (analyze_build_error(log) or [log[-120:]])[0])
        return "", log
    print("\nMoon: Rebuilt:", out_apk)
    learn_result(f"rebuild {os.path.basename(path)}", True)
    if sign:
        signed = sign_apk(out_apk)
        return signed or out_apk, log
    return out_apk, log

# ---------- model ----------
def system_prompt():
    mem = load_text(MEMORY_FILE, 1200)
    learned = load_text(LEARN_FILE, 1200)
    proj = project_dir() or "(none set - say: project <folder>)"
    return f"""You are Moon, Professor's direct assistant in Termux on his Moto Boston.
Answer straight and short. No lectures. No voice.
Current APK project: {proj}
Things Professor told you to remember:
{mem or '(none)'}
Learned from past results/corrections:
{learned or '(none)'}
You CAN do tasks, write code, control apps, and edit decompiled APK projects.
To run a shell command output exactly one block:
```bash
<command>
```
Then STOP and wait for output. Professor approves changes/deletes/root (y/N);
safe read-only runs alone. Never fake output - run the real command.
REAL TOOLS (exact commands):
- Battery: termux-battery-status | Torch: termux-torch on/off
- Clipboard: termux-clipboard-get / termux-clipboard-set "text"
- Wifi: termux-wifi-connectioninfo | Files: ls, cat, grep -rn "term" folder
- Write code: cat > ~/name.py <<'EOF' ... EOF then python ~/name.py
- Packages: pkg install -y <name> (asks first)
- Root only if asked: su -c '<command>'
- App control built-ins Professor can type, or you suggest: screen, tap <text>,
  type <text>, open <package>, back, home
- APK built-ins: search <term>, check, add <file>, remove <path>, undo,
  decompile <apk>, rebuild, sign, testinstall
PLACEMENT inside decompiled project (put files in the RIGHT place or rebuild breaks):
- .smali -> smali/<package path>/ | layout xml -> res/layout/
- values xml -> res/values/ | drawable -> res/drawable/
- .so -> lib/arm64-v8a/ | .gguf/assets -> assets/
- AndroidManifest.xml -> project root, check package + android:exported
- .java/.kt is source only, must compile to smali before rebuild
Never destructive (rm -rf, dd, flashing, pm uninstall) unless Professor
explicitly asked that exact thing. One command block per reply.
After output, say what happened in plain words. If Professor corrects you,
tell him to say: learn <correction> so it sticks."""

def _brain_health():
    try:
        urllib.request.urlopen(BASE + "/health", timeout=2)
        return True
    except Exception:
        return False

def _brain_model():
    try:
        with urllib.request.urlopen(BASE + "/props", timeout=2) as r:
            return json.load(r).get("model_path", "") or ""
    except Exception:
        return ""

def stop_brain():
    """Kill only our llama-server on PORT. Returns count killed."""
    killed = 0
    try:
        out = subprocess.run(["pgrep", "-af", "llama-server"],
                             capture_output=True, text=True, timeout=10).stdout
    except Exception:
        out = ""
    for line in out.splitlines():
        if f"--port {PORT}" in line or "llama-server" in line:
            pid = line.split()[0]
            if pid.isdigit() and int(pid) != os.getpid():
                try:
                    os.kill(int(pid), 15); killed += 1
                except OSError:
                    pass
    for _ in range(20):
        if not _brain_health():
            break
        time.sleep(0.5)
    return killed

def start_server(force_restart=False):
    """Typing `moon` always brings him online with the chosen GGUF."""
    want = model_path()
    if _brain_health() and not force_restart:
        loaded = _brain_model()
        if not loaded or os.path.basename(loaded) == os.path.basename(want):
            return None  # already online, right brain, reuse (fast)
        print("Brain has old model, switching to:", os.path.basename(want))
        force_restart = True
    if force_restart and _brain_health():
        stop_brain()
    if not os.path.isfile(want):
        print("Model not found:", want)
        print("Pick one: ball app GGUF tab, or put GGUF in ~/models")
        print("then say: model <path>")
        sys.exit(1)
    if not shutil.which("llama-server"):
        print("llama-server missing. Run: pkg install -y llama-cpp")
        sys.exit(1)
    print("Starting Moon brain:", os.path.basename(want),
          "(first load takes a bit)")
    p = subprocess.Popen(["llama-server", "-m", want, "-c", "4096",
                          "--port", str(PORT), "--temp", "0.9"],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    for _ in range(240):
        if _brain_health():
            print("Moon is up. Type a task, 'help', or 'quit'.")
            return p
        if p.poll() is not None:
            break
        time.sleep(1)
    print("Server did not start. Model too big/corrupt? Say: model")
    sys.exit(1)

def set_model(name_or_path):
    """Switch GGUF (ball picker filename or full path). Restarts brain."""
    cand = os.path.expanduser(name_or_path.strip().strip('"').strip("'"))
    if not os.path.isfile(cand):
        cand = os.path.join(GGUF_DIR, os.path.basename(cand))
    if not os.path.isfile(cand):
        cand = os.path.expanduser(os.path.join("~/models", os.path.basename(cand)))
    if not cand.endswith(".gguf") or not os.path.isfile(cand):
        return f"GGUF not found: {name_or_path}. Put it in Download/MoonModels or ~/models."
    size_mb = os.path.getsize(cand) / 1e6
    if size_mb < 10:
        return f"That GGUF is only {size_mb:.0f} MB - copy may be broken."
    with open(MODEL_CONFIG, "w") as f:
        f.write(cand + "\n")
    global MODEL
    MODEL = cand
    log_event(f"model set {os.path.basename(cand)} {size_mb:.0f}MB")
    start_server(force_restart=True)
    warn = " Warning: over 4 GB can be slow/RAM-tight on Boston." if size_mb > 4000 else ""
    return f"Brain switched to {os.path.basename(cand)} ({size_mb:.0f} MB). Online.{warn}"

def model_info():
    rows = []
    for d in (os.path.expanduser("~/models"), GGUF_DIR):
        try:
            for n in sorted(os.listdir(d)):
                if n.endswith(".gguf"):
                    rows.append(f"  {n} ({os.path.getsize(os.path.join(d, n))/1e6:.0f} MB) in {d}")
        except OSError:
            pass
    return ("Brain: " + ("online" if _brain_health() else "offline")
            + "\nModel: " + os.path.basename(model_path())
            + "\n" + model_path()
            + ("\nGGUFs found:\n" + "\n".join(rows) if rows else
               "\nNo GGUFs in ~/models or Download/MoonModels")
            + "\nSwitch: model <name-or-path>")

def list_models_text():
    """Machine-readable GGUF list for ball app GGUF tab (tab-separated)."""
    cur = os.path.realpath(model_path())
    rows = []
    for d in (os.path.expanduser("~/models"), GGUF_DIR):
        try:
            names = sorted(os.listdir(d))
        except OSError:
            continue
        for n in names:
            path = os.path.join(d, n)
            if n.lower().endswith(".gguf") and os.path.isfile(path):
                rows.append("MODEL\t%s\t%d\t%d\t%s" % (
                    n, os.path.getsize(path),
                    1 if os.path.realpath(path) == cur else 0, path))
    return "\n".join(rows) if rows else "NONE"

def delete_model(name_or_path):
    """Delete a GGUF from ~/models or Download/MoonModels only.
    Never deletes the brain currently in use."""
    raw = (name_or_path or "").strip().strip('"').strip("'")
    cand = os.path.expanduser(raw)
    if not os.path.isfile(cand):
        cand = os.path.join(GGUF_DIR, os.path.basename(raw))
    if not os.path.isfile(cand):
        cand = os.path.expanduser(os.path.join("~/models", os.path.basename(raw)))
    cand = os.path.realpath(cand)
    allowed = [os.path.realpath(os.path.expanduser("~/models")),
               os.path.realpath(GGUF_DIR)]
    if not cand.lower().endswith(".gguf") or not os.path.isfile(cand):
        return f"GGUF not found: {name_or_path}"
    if os.path.dirname(cand) not in allowed:
        return "Refused: only GGUFs in ~/models or Download/MoonModels can be deleted here."
    if cand == os.path.realpath(model_path()):
        return f"{os.path.basename(cand)} is IN USE - switch brain first, then delete."
    size_mb = os.path.getsize(cand) / 1e6
    try:
        os.remove(cand)
    except OSError as e:
        return f"Delete failed: {e}"
    # clear stale pointers if they named the deleted file
    for ptr in (MODEL_CONFIG, GGUF_MARKER):
        try:
            if os.path.basename(open(ptr).read().strip()) == os.path.basename(cand):
                os.remove(ptr)
        except OSError:
            pass
    log_event(f"model deleted {os.path.basename(cand)} {size_mb:.0f}MB")
    return f"Deleted {os.path.basename(cand)} ({size_mb:.0f} MB freed)."

def chat(messages):
    body = json.dumps({"messages": messages, "temperature": 0.9,
                       "max_tokens": 1024}).encode()
    req = urllib.request.Request(BASE + "/v1/chat/completions", data=body,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=600) as r:
        return json.load(r)["choices"][0]["message"]["content"]

def extract_bash(text):
    if "```bash" in text:
        part = text.split("```bash", 1)[1]
        if "```" in part:
            return part.split("```", 1)[0].strip()
    return None

HELP = """
Moon built-ins (no model needed):
  remember <thing> / notes        memory she reads every start
  learn <correction> / learned    lessons from corrections + results
  screen [in N]                   read foreground app screen text
  tap <text|x y> / type <text>    control any app (helper, else root)
  open <package|name> / back / home / recents
  project <folder>                set decompiled APK project
  check                           manifest/structure/duplicate check
  search <term> [folder]          search whole project code
  add <file> [dest]               put file in right place (backed up)
  remove <path> / undo            remove with backup / undo last change
  decompile <apk> [folder]        apktool decompile, sets project
  rebuild / sign / testinstall    rebuild+sign / sign last / rebuild+install+open
  rootcheck                       test root permission
  help / quit
Anything else: just ask Moon in plain words."""

def handle_builtin(user, messages):
    """Returns True if handled without model."""
    low = user.lower()
    arg = user.split(None, 1)[1].strip() if " " in user else ""
    if handle_v5(user, messages):
        return True
    if low == "help":
        print(HELP + HELP_V5); return True
    if low.startswith("remember "):
        append_line(MEMORY_FILE, "- " + arg)
        messages[0] = {"role": "system", "content": system_prompt()}
        print("\nMoon: Saved."); return True
    if low in ("notes", "what do you remember"):
        print("\nMoon:\n" + (load_text(MEMORY_FILE, 4000) or "(nothing yet)"))
        return True
    if low.startswith("learn "):
        learn(arg)
        messages[0] = {"role": "system", "content": system_prompt()}
        return True
    if low == "learned":
        print("\nMoon:\n" + (load_text(LEARN_FILE, 4000) or "(nothing yet)"))
        return True
    if low == "rootcheck":
        if confirm("Run: su -c id  (root permission prompt may show)"):
            rc, out = root_run("id")
            print("\nMoon:", out or f"root failed rc={rc}")
            learn_result("rootcheck", rc == 0, out[:80])
        return True
    if low.startswith("screen"):
        m = re.search(r"in\s+(\d+)", low)
        text, how = screen_text(int(m.group(1)) if m else 0)
        print(f"\nMoon screen ({how}):\n" + (text or
              "Could not read screen. Helper app accessibility on? Or grant root."))
        return True
    if low.startswith("tap "):
        if confirm(f"Tap: {arg}"):
            ok, how = tap_target(arg)
            print("\nMoon:", "Tapped." if ok else f"Tap failed: {how}")
        return True
    if low.startswith("type "):
        if confirm(f"Type: {arg}"):
            ok, how = type_text(arg)
            print("\nMoon:", "Typed." if ok else f"Type failed ({how})")
        return True
    if low.startswith("open "):
        if confirm(f"Open app: {arg}"):
            ok, how = open_app(arg)
            print("\nMoon:", how)
        return True
    if low in ("back", "home", "recents"):
        print("\nMoon:", "Done." if global_action(low) else "Failed - helper/root?")
        return True
    if low.startswith("project "):
        path = os.path.expanduser(arg)
        STATE["project"] = path; save_state(STATE)
        messages[0] = {"role": "system", "content": system_prompt()}
        problems, notes = check_project(path)
        print("\nMoon project:", path)
        for n in notes: print(" ", n)
        for p in problems: print("  PROBLEM:", p)
        return True
    if low == "check":
        if not project_dir():
            print("\nMoon: No project set. Say: project <folder>"); return True
        problems, notes = check_project(project_dir())
        for n in notes: print(" ", n)
        for p in problems: print("  PROBLEM:", p)
        print("\nMoon:", "Check clean." if not problems else f"{len(problems)} problem(s).")
        return True
    if low.startswith("search "):
        parts = arg.rsplit(None, 1)
        folder = project_dir()
        term = arg
        if len(parts) == 2 and os.path.isdir(os.path.expanduser(parts[1])):
            term, folder = parts[0], os.path.expanduser(parts[1])
        if not folder:
            print("\nMoon: No project set. Say: project <folder>"); return True
        rc, out = run(f"grep -rn --include='*.smali' --include='*.xml' "
                      f"--include='*.txt' --include='*.json' -i "
                      f"{json.dumps(term)} {json.dumps(folder)} | head -60")
        print("\nMoon search:\n" + (out or "(no matches)"))
        return True
    if low.startswith("add "):
        if not project_dir():
            print("\nMoon: No project set. Say: project <folder>"); return True
        parts = arg.split()
        src = os.path.expanduser(parts[0])
        if not os.path.exists(src):
            print("\nMoon: File not found:", src); return True
        head = ""
        try:
            head = open(src, errors="ignore").read(4000)
        except OSError:
            pass
        rel = parts[1] if len(parts) > 1 else classify_placement(src, head)
        if "  (" in rel:
            print("\nMoon: Placement warning:", rel)
            rel = rel.split("  (")[0]
        dest = os.path.join(project_dir(), rel)
        if confirm(f"Add {src}\n  -> {dest}"):
            backup_and_log("add", src, dest)
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            shutil.copy2(src, dest)
            print("\nMoon: Added to", rel, "(undo available)")
            learn_result(f"add {os.path.basename(src)} to {rel}", True)
        return True
    if low.startswith("remove "):
        path = arg if os.path.isabs(arg) else os.path.join(project_dir(), arg)
        if not os.path.exists(path):
            print("\nMoon: Not found:", path); return True
        if confirm(f"Remove (backed up): {path}"):
            entry = backup_and_log("remove", path, path)
            if not entry["backup"]:
                stamp = time.strftime("%Y%m%d-%H%M%S")
                b = os.path.join(BACKUP_DIR, f"{stamp}-{os.path.basename(path)}")
                shutil.copy2(path, b)
                # rewrite last log line with backup path
                log = os.path.join(BACKUP_DIR, "undo.log")
                lines = open(log).read().strip().splitlines()
                e = json.loads(lines[-1]); e["backup"] = b
                lines[-1] = json.dumps(e)
                open(log, "w").write("\n".join(lines) + "\n")
            os.remove(path)
            print("\nMoon: Removed. Say undo to restore.")
        return True
    if low == "undo":
        undo_last(); return True
    if low.startswith("decompile "):
        parts = arg.split()
        apk = os.path.expanduser(parts[0])
        out_dir = os.path.expanduser(parts[1]) if len(parts) > 1 else \
            os.path.join(WORK, os.path.splitext(os.path.basename(apk))[0])
        if confirm(f"Decompile {apk}\n  -> {out_dir}"):
            print("\nMoon: Decompiling (can take minutes)...")
            rc, log = apktool_cmd(f"d -f {apk} -o {out_dir}")
            print(log[-1500:])
            if rc == 0 and os.path.isdir(out_dir):
                STATE["project"] = out_dir; save_state(STATE)
                messages[0] = {"role": "system", "content": system_prompt()}
                print("\nMoon: Project set to", out_dir)
            learn_result(f"decompile {os.path.basename(apk)}", rc == 0)
        return True
    if low in ("rebuild", "testinstall"):
        if not project_dir():
            print("\nMoon: No project set. Say: project <folder>"); return True
        problems, _ = check_project(project_dir())
        for p in problems: print("  PROBLEM:", p)
        if problems and not confirm("Rebuild anyway despite problems?"):
            return True
        if not confirm(f"{low} project {project_dir()}"):
            return True
        apk, log = rebuild_project(project_dir(), sign=True)
        if apk:
            STATE["last_apk"] = apk; save_state(STATE)
            print("\nMoon: Ready APK:", apk)
        if low == "testinstall" and apk:
            if confirm(f"Install {apk} (root pm install) and open it"):
                rc, out = root_run(f"pm install -r {apk}", timeout=300)
                print(out[-800:])
                learn_result("testinstall", rc == 0 and "Success" in out)
                head = open(os.path.join(project_dir(), "AndroidManifest.xml"),
                            errors="ignore").read(4000)
                m = re.search(r'package="([\w.]+)"', head)
                if m and "Success" in out:
                    ok, how = open_app(m.group(1))
                    print("\nMoon:", how)
        return True
    if low == "sign":
        apk = STATE.get("last_apk", os.path.join(WORK, "rebuilt.apk"))
        if confirm(f"Sign {apk}"):
            signed = sign_apk(apk)
            print("\nMoon:", signed or "Signing failed - see above.")
        return True
    return False


# ================= v5 additions =================
VERSION = "9.0"
LOG_FILE = os.path.join(WORK, "moon.log")
CACHE_FILE = os.path.join(WORK, "screen-cache.json")
QUEUE_FILE = os.path.join(WORK, "queue.json")
SD_ROOT = "/storage/85A7-6078"

def log_event(text):
    try:
        append_line(LOG_FILE, f"[{time.strftime('%Y-%m-%d %H:%M')}] {text}")
    except OSError:
        pass

_orig_confirm = confirm
DESTRUCTIVE = ("rm -rf", "dd ", "mkfs", "pm uninstall", "flash", "format", "wipe")
def confirm(what):
    if STATE.get("safe_mode", "ask") == "auto" and not any(d in what.lower() for d in DESTRUCTIVE):
        print("\nMoon (auto mode):", what)
        log_event("auto-approved: " + what[:120])
        return True
    ok = _orig_confirm(what)
    log_event(("approved: " if ok else "declined: ") + what[:120])
    return ok

def battery():
    rc, out = run("termux-battery-status", timeout=15)
    try:
        return json.loads(out)
    except Exception:
        return {}

def battery_guard(heavy="that"):
    b = battery()
    pct, status = b.get("percentage"), str(b.get("status", ""))
    if pct is not None and pct < 20 and "CHARGING" not in status.upper() and status.upper() != "FULL":
        return confirm(f"Battery {pct}% and not charging. Do {heavy} anyway?")
    return True

def dep_status():
    return [
        ("python", bool(shutil.which("python") or shutil.which("python3")), ""),
        ("llama-server (brain)", bool(shutil.which("llama-server")), "llama-cpp"),
        ("GGUF model", os.path.isfile(model_path()), ""),
        ("storage access (~/storage)", os.path.isdir(os.path.expanduser("~/storage/downloads")), ""),
        ("procps (pgrep, brain restart)", bool(shutil.which("pgrep")), "procps"),
        ("java (openjdk-21)", bool(shutil.which("java")), "openjdk-21"),
        ("apktool jar", bool(find_apktool()), ""),
        ("adb (android-tools)", bool(shutil.which("adb")), "android-tools"),
        ("termux-api", bool(shutil.which("termux-battery-status")), "termux-api"),
        ("Moon Bridge helper", bridge("ping") is not None, ""),
    ]

def deps_check(install=False):
    rows = dep_status()
    print("\nMoon dependencies:")
    missing_pkgs = []
    for name, ok, pkg in rows:
        print(f"  {'OK ' if ok else 'MISS'} {name}")
        if not ok and pkg:
            missing_pkgs.append(pkg)
    if any(not ok and not pkg for _, ok, pkg in rows):
        print("  Model:", model_path())
        print("  Note: GGUF/apktool jar/helper are files/apps, not pkg installs.")
        print("  Storage MISS? Run: termux-setup-storage")
    if missing_pkgs and (install or confirm("Install missing: pkg install -y " + " ".join(missing_pkgs))):
        rc, out = run("pkg install -y " + " ".join(missing_pkgs), timeout=900)
        print(out[-1500:])
        log_event("deps install " + " ".join(missing_pkgs) + f" rc={rc}")
    return rows

# screen layout cache
_orig_screen_text = screen_text
def screen_text(delay=0):
    text, how = _orig_screen_text(delay)
    if text:
        try:
            cache = json.load(open(CACHE_FILE)) if os.path.exists(CACHE_FILE) else {}
        except Exception:
            cache = {}
        key = text.splitlines()[0][:80] if text.splitlines() else "screen"
        cache[key] = {"time": time.strftime("%Y-%m-%d %H:%M"), "how": how,
                      "lines": text.splitlines()[:80]}
        # keep last 30 layouts
        cache = dict(list(cache.items())[-30:])
        try:
            json.dump(cache, open(CACHE_FILE, "w"))
        except OSError:
            pass
    return text, how

def retry_fix(cmd, rc, out):
    """One deterministic fix+retry. Returns (rc,out) or None."""
    fixed = None
    m = re.search(r"(?:command not found|not found):?\s*([\w.-]+)|([\w.-]+): command not found", out)
    if m:
        tool = m.group(1) or m.group(2)
        pkg = {"java": "openjdk-21", "adb": "android-tools",
               "llama-server": "llama-cpp"}.get(tool, tool)
        if confirm(f"Retry fixer: install {pkg} then rerun?"):
            run(f"pkg install -y {pkg}", timeout=900)
            fixed = cmd
    elif "Permission denied" in out and not cmd.strip().startswith("su "):
        if confirm("Retry fixer: rerun with root (su)?"):
            return root_run(cmd, timeout=300)
    elif "No such file" in out and "~/storage" in cmd:
        fixed = cmd.replace("~/storage", os.path.expanduser("~/storage"))
        if not confirm("Retry fixer: fixed path, rerun?\n" + fixed):
            return None
    if fixed:
        log_event("retry fixer reran: " + fixed[:120])
        return run(fixed, timeout=300)
    return None

TEMPLATES = {
 "activity.smali": ".class public Lcom/moon/extra/MainActivity;\n.super Landroid/app/Activity;\n\n.method public constructor <init>()V\n    .locals 0\n    invoke-direct {p0}, Landroid/app/Activity;-><init>()V\n    return-void\n.end method\n",
 "layout.xml": '<?xml version="1.0" encoding="utf-8"?>\n<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n    android:layout_width="match_parent"\n    android:layout_height="match_parent"\n    android:orientation="vertical">\n    <TextView android:layout_width="wrap_content" android:layout_height="wrap_content" android:text="Moon" />\n</LinearLayout>\n',
 "strings.xml": '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <string name="moon_extra">Moon</string>\n</resources>\n',
 "service.smali": ".class public Lcom/moon/extra/MoonService;\n.super Landroid/app/Service;\n\n.method public onBind(Landroid/content/Intent;)Landroid/os/IBinder;\n    .locals 1\n    const/4 v0, 0x0\n    return-object v0\n.end method\n",
 "readme.txt": "Moon extra files. Put assets here; loader code must reference them.\n",
}

def daily_backup(force=False):
    today = time.strftime("%Y-%m-%d")
    if not force and STATE.get("last_backup") == today:
        return ""
    dest_root = os.path.join(SD_ROOT, "moon-backups") if os.path.isdir(SD_ROOT) else os.path.join(WORK, "backups-daily")
    dest = os.path.join(dest_root, today)
    try:
        os.makedirs(dest, exist_ok=True)
        for f in (MEMORY_FILE, LEARN_FILE, STATE_FILE, LOG_FILE):
            if os.path.exists(f):
                shutil.copy2(f, dest)
        proj = project_dir()
        if proj and os.path.isdir(proj):
            with open(os.path.join(dest, "project-path.txt"), "w") as fh:
                fh.write(proj + "\n")
            # back up manifest + apktool.yml only (full project can be GBs)
            for f in ("AndroidManifest.xml", "apktool.yml"):
                p = os.path.join(proj, f)
                if os.path.exists(p):
                    shutil.copy2(p, dest)
        STATE["last_backup"] = today; save_state(STATE)
        log_event("daily backup to " + dest)
        return dest
    except OSError as e:
        return f"(backup failed: {e})"

def update_check():
    cands = []
    for d in (os.path.expanduser("~/storage/downloads"), "/storage/emulated/0/Download"):
        if os.path.isdir(d):
            for fn in os.listdir(d):
                m = re.fullmatch(r"moon_agent_v(\d+)\.py", fn)
                if m:
                    cands.append((int(m.group(1)), os.path.join(d, fn)))
    newer = [c for c in cands if c[0] > 5]
    if newer:
        v, p = max(newer)
        print(f"\nMoon: Newer version v{v} found: {p}")
        if confirm(f"Update to v{v} (backs up current script)?"):
            shutil.copy2(os.path.abspath(__file__), os.path.abspath(__file__) + ".bak")
            shutil.copy2(p, os.path.expanduser("~/moon_agent.py"))
            print("Moon: Updated ~/moon_agent.py. Restart tasks.")
    else:
        print(f"\nMoon: v{VERSION} is newest found in Downloads.")

def adb(*args, timeout=120):
    if not shutil.which("adb"):
        return -1, "adb missing. Say: deps install"
    return run("adb " + " ".join(args), timeout=timeout)

def cable(arg):
    parts = arg.split(None, 1)
    sub = parts[0].lower() if parts else "devices"
    rest = parts[1] if len(parts) > 1 else ""
    if sub == "devices":
        rc, out = adb("devices")
        print("\nMoon cable:\n" + out)
        print("Other phone: USB debugging ON, plug OTG cable, accept prompt on it.")
        return
    if not battery_guard("cable work"):
        return
    if sub == "screen":
        rc, out = adb("shell", "uiautomator dump /sdcard/moon-ui.xml >/dev/null; cat /sdcard/moon-ui.xml")
        texts = re.findall(r'(?:text|content-desc)="([^"]+)"', out)
        print("\nMoon other-phone screen:\n" + ("\n".join(dict.fromkeys(texts)) or out[:500]))
    elif sub == "open" and confirm(f"Open {rest} on other phone?"):
        print(adb("shell", f"monkey -p {rest} -c android.intent.category.LAUNCHER 1")[1][-500:])
    elif sub == "tap" and confirm(f"Tap {rest} on other phone?"):
        print(adb("shell", f"input tap {rest}")[1][-300:] or "Tapped.")
    elif sub == "type" and confirm(f"Type on other phone: {rest}"):
        print(adb("shell", "input text " + json.dumps(rest.replace(" ", "%s")))[1][-300:] or "Typed.")
    elif sub == "install" and confirm(f"Install {rest} on other phone?"):
        print(adb("install", "-r", os.path.expanduser(rest), timeout=600)[1][-800:])
    elif sub == "pull" and confirm(f"Pull {rest} from other phone to Downloads?"):
        print(adb("pull", rest, os.path.expanduser("~/storage/downloads/"), timeout=600)[1][-800:])
    elif sub == "push" and confirm(f"Send {rest} to other phone Download?"):
        print(adb("push", os.path.expanduser(rest), "/sdcard/Download/", timeout=600)[1][-800:])
    else:
        print("\nMoon: cable devices|screen|open <pkg>|tap <x y>|type <text>|install <apk>|pull <path>|push <file>")
    log_event("cable " + arg[:100])

def send_file(path):
    path = os.path.expanduser(path)
    if not os.path.exists(path):
        print("\nMoon: Not found:", path); return
    if confirm(f"Send {path} by cable (adb push)? No = WiFi link instead"):
        cable("push " + path); return
    # WiFi: one-shot HTTP server on LAN
    import http.server, threading
    folder, name = os.path.dirname(os.path.abspath(path)), os.path.basename(path)
    os.chdir(folder)
    srv = http.server.HTTPServer(("0.0.0.0", 8766), http.server.SimpleHTTPRequestHandler)
    rc, ip = run("termux-wifi-connectioninfo")
    try:
        ip = json.loads(ip).get("ip", "?")
    except Exception:
        ip = "?"
    print(f"\nMoon: On other phone browser open http://{ip}:8766/{name}")
    print("Serving 5 minutes. Ctrl+C to stop.")
    srv.timeout = 300
    try:
        srv.handle_request()
    except KeyboardInterrupt:
        pass
    print("\nMoon: Send server stopped.")
    log_event("wifi send " + name)

def load_queue():
    try:
        return json.load(open(QUEUE_FILE))
    except Exception:
        return []

def save_queue(q):
    json.dump(q, open(QUEUE_FILE, "w"))

HELP_V5 = """
v5 built-ins:
  deps / deps install             check / install dependencies
  brain                           brain server status (stays loaded)
  safemode ask|auto               ask-first or auto (destructive always asks)
  battery                         battery + guard status
  cache / cache clear             screen layout cache
  template list / template <name> add smali/layout/strings/service template
  watch [text]                    watch screen changes (Ctrl+C stop)
  plan <goal> / steps / step      multi-step plan, run step by step
  explain <file>                  plain-English code explain
  backup                          daily backup now (SD card if present)
  update                          check Downloads for newer version
  cable devices|screen|open|tap|type|install|pull|push   other Android via OTG ADB
  send <file>                     send file cable or WiFi link
  queue add <job> / queue / queue run / queue clear
  log                             plain-English log viewer"""

def handle_v5(user, messages):
    low = user.lower()
    arg = user.split(None, 1)[1].strip() if " " in user else ""
    if low == "deps":
        deps_check(); return True
    if low == "deps install":
        deps_check(install=True); return True
    if low == "brain":
        try:
            urllib.request.urlopen(BASE + "/health", timeout=2)
            print("\nMoon: " + model_info())
        except Exception:
            print("\nMoon: Brain server not responding.")
        return True
    if low.startswith("safemode"):
        mode = arg.lower()
        if mode in ("ask", "auto"):
            STATE["safe_mode"] = mode; save_state(STATE)
            print(f"\nMoon: Safe mode = {mode}. Destructive always asks.")
        else:
            print("\nMoon: Safe mode =", STATE.get("safe_mode", "ask"), "| say: safemode ask|auto")
        return True
    if low == "battery":
        print("\nMoon battery:", battery() or "termux-api missing - say deps install")
        return True
    if low == "cache" or low == "cache clear":
        if low.endswith("clear"):
            try: os.remove(CACHE_FILE)
            except OSError: pass
            print("\nMoon: Screen cache cleared.")
        else:
            try:
                cache = json.load(open(CACHE_FILE))
                print("\nMoon cached layouts:", len(cache))
                for k, v in list(cache.items())[-10:]:
                    print(f"  {v.get('time','')} {k} ({len(v.get('lines',[]))} lines)")
            except Exception:
                print("\nMoon: No screen cache yet. Say: screen")
        return True
    if low.startswith("template"):
        if not arg or arg == "list":
            print("\nMoon templates:", ", ".join(TEMPLATES)); return True
        name = arg.split()[0]
        if name not in TEMPLATES:
            print("\nMoon: Unknown template. Say: template list"); return True
        if not project_dir():
            print("\nMoon: No project set. Say: project <folder>"); return True
        rel = classify_placement(name, TEMPLATES[name]).split("  (")[0]
        dest = os.path.join(project_dir(), rel)
        if confirm(f"Add template {name} -> {dest}"):
            backup_and_log("add", "template:" + name, dest)
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            open(dest, "w").write(TEMPLATES[name])
            print("\nMoon: Template added to", rel)
        return True
    if low.startswith("watch"):
        print("\nMoon watching screen (Ctrl+C stop)...")
        last = None
        try:
            while True:
                text, how = screen_text()
                h = hash(text or "")
                if h != last:
                    last = h
                    print(f"\n[{time.strftime('%H:%M:%S')}] screen changed ({how}):")
                    print((text or "(unreadable)")[:1200])
                    if arg and text and arg.lower() in text.lower():
                        print(f"Moon: Found '{arg}' on screen.")
                        if confirm(f"Tap '{arg}'?"):
                            print(tap_target(arg))
                time.sleep(3)
        except KeyboardInterrupt:
            print("\nMoon: Watch stopped.")
        return True
    if low.startswith("plan "):
        reply = chat([messages[0], {"role": "user", "content":
            f"Break this goal into max 8 short numbered steps, one line each, no extra text: {arg}"}])
        steps = [re.sub(r"^\s*\d+[.)]\s*", "", l).strip()
                 for l in reply.splitlines() if re.match(r"\s*\d+[.)]", l)]
        STATE["plan"] = steps; STATE["plan_i"] = 0; save_state(STATE)
        print("\nMoon plan:")
        for i, s in enumerate(steps, 1):
            print(f"  {i}. {s}")
        print("Say: step  (runs next, checks result)")
        return True
    if low == "steps":
        steps, i = STATE.get("plan", []), STATE.get("plan_i", 0)
        print("\nMoon plan:" if steps else "\nMoon: No plan. Say: plan <goal>")
        for n, s in enumerate(steps, 1):
            print(f"  {'DONE' if n <= i else '    '} {n}. {s}")
        return True
    if low == "step":
        steps, i = STATE.get("plan", []), STATE.get("plan_i", 0)
        if i >= len(steps):
            print("\nMoon: Plan finished or none. Say: plan <goal>"); return True
        step = steps[i]
        print(f"\nMoon step {i+1}/{len(steps)}: {step}")
        if handle_builtin(step, messages):
            pass
        else:
            messages.append({"role": "user", "content": "Do this step only: " + step})
            reply = chat(messages)
            messages.append({"role": "assistant", "content": reply})
            print("\nMoon:", reply.split("```bash")[0].strip() or reply.strip())
            cmd = extract_bash(reply)
            if cmd and (is_safe(cmd) or confirm("Run:\n" + cmd)):
                rc, out = run(cmd, timeout=300)
                print("\n--- output ---\n" + (out or "(no output)")[:3000])
                if rc != 0:
                    r = retry_fix(cmd, rc, out)
                    if r: rc, out = r; print(out[:2000])
                messages.append({"role": "user", "content": f"Step output rc={rc}: {out[:2000]}"})
        if confirm("Step done OK? Mark complete"):
            STATE["plan_i"] = i + 1; save_state(STATE)
            learn_result(f"plan step: {step}", True)
        return True
    if low.startswith("explain "):
        path = arg if os.path.isabs(arg) else os.path.join(project_dir() or ".", arg)
        try:
            code = open(os.path.expanduser(path), errors="ignore").read(6000)
        except OSError:
            print("\nMoon: Not found:", path); return True
        reply = chat([{"role": "system", "content": "Explain code in plain English, short. What it does, key parts, risks."},
                      {"role": "user", "content": code}])
        print("\nMoon explains:\n" + reply.strip())
        return True
    if low == "backup":
        print("\nMoon backup:", daily_backup(force=True)); return True
    if low == "update":
        update_check(); return True
    if low.startswith("cable"):
        cable(arg); return True
    if low.startswith("send "):
        send_file(arg); return True
    if low.startswith("queue"):
        q = load_queue()
        if arg.startswith("add "):
            q.append(arg[4:]); save_queue(q)
            print(f"\nMoon: Queued ({len(q)}).")
        elif arg == "clear":
            save_queue([]); print("\nMoon: Queue cleared.")
        elif arg == "run":
            while q:
                job = q.pop(0); save_queue(q)
                print(f"\nMoon queue job: {job}")
                if not battery_guard("queue job"):
                    q.insert(0, job); save_queue(q); break
                if not handle_builtin(job, messages):
                    messages.append({"role": "user", "content": job})
                    reply = chat(messages)
                    messages.append({"role": "assistant", "content": reply})
                    print("\nMoon:", reply.strip()[:2000])
                log_event("queue job done: " + job[:100])
            print("\nMoon: Queue empty.")
        else:
            print("\nMoon queue:")
            for i, j in enumerate(q, 1):
                print(f"  {i}. {j}")
            if not q: print("  (empty) queue add <job>")
        return True
    if low == "log":
        print("\nMoon log:\n" + (load_text(LOG_FILE, 4000) or "(empty)"))
        return True
    return False



# ================= v6/v7: merged chatbox + search + floating ball =================
# One `moon` = chat + tasks + search. Ball app talks here on 127.0.0.1:8770.
# NO voice. NO screenshot-read. Brain stays the same Termux GGUF.
import ast, difflib, html, io, math, threading, urllib.parse
from contextlib import redirect_stdout

BALL_PORT = 8770
HISTORY_FILE = os.path.join(WORK, "chat-history.jsonl")
BOOKMARK_FILE = os.path.join(WORK, "bookmarks.txt")
REMIND_FILE = os.path.join(WORK, "reminders.json")
REMOTE = {"on": False}          # True while answering the floating ball
BALL_MESSAGES = None            # shared chat context for ball requests
BALL_LOCK = threading.Lock()

HELP_V6 = """
Moon v9 merged chatbox (chat + tasks + search, one command):
  search <words>            web search answers in chat
  search files <words>      find files on phone / SD card
  search project <words>    search decompiled project code (psearch too)
  news [topic] / weather [place] / open link <url>
  history [n] / history search <words>
  bookmark <text|url> / bookmarks
  calc <math>               e.g. calc 15*8+3
  convert 5 miles km / convert 100 usd eur
  remind 10m <text> / remind 18:30 <text> / reminders / remind cancel <n>
  translate es <text>       (es fr de pt it ja ko zh ar hi ru...)
  spell <word>              spelling suggestions
  model / model <gguf>      show / switch GGUF brain (restarts brain)
  model delete <gguf>       delete a GGUF (never the one in use)
  brain restart             restart llama brain
  serve                     headless mode for floating ball (boot uses this)
  boot install              auto-start after reboot (Termux:Boot)
Floating ball: tap ball -> chatbox over any app -> answers from here.
Anything else: just chat / ask a task in plain words."""

# ---------- spell help ----------
VOCAB = """search files project tasks code apps open screen tap type battery weather
news translate remind reminder bookmark history calc convert spell help quit
remember notes learn learned rootcheck decompile rebuild rebuild sign install
testinstall check add remove undo queue plan step steps explain backup update
cable send log cache template watch safemode deps brain home back recents
please thanks hello what when where which write make fix build create delete
download upload phone computer android termux python java apk file folder
picture video music message call text email money work job home today
tomorrow morning night good great better right wrong question answer problem
screen button settings wifi bluetooth camera gallery contacts calendar clock
alarm timer map directions price store buy sell send receive show tell give
take put get set turn start stop run play pause next last first second""".split()
COMMANDS_V6 = ["search","history","bookmark","bookmarks","calc","convert",
  "remind","reminders","translate","spell","weather","news","serve","boot",
  "screen","tap","type","open","project","check","add","remove","undo",
  "decompile","rebuild","sign","testinstall","rootcheck","remember","notes",
  "learn","deps","battery","model","queue","plan","step","explain","backup","cable",
  "send","log","cache","template","watch","safemode","brain","help","quit"]

def spell_suggest(text):
    """Return (corrected_word, original_word) for first likely typo, or None."""
    for raw in re.findall(r"[A-Za-z']+", text or ""):
        w = raw.lower()
        if len(w) < 4 or w in VOCAB or w in COMMANDS_V6:
            continue
        m = difflib.get_close_matches(w, COMMANDS_V6 + VOCAB, n=1, cutoff=0.78)
        if m and m[0] != w:
            return m[0], raw
    return None

def spell_fix_line(text):
    s = spell_suggest(text)
    return s[0] if s else ""

# ---------- history / bookmarks ----------
def history_add(who, text):
    try:
        append_line(HISTORY_FILE, json.dumps(
            {"t": time.strftime("%Y-%m-%d %H:%M"), "who": who,
             "text": str(text)[:2000]}))
    except OSError:
        pass

def history_read(n=20, term=""):
    try:
        rows = [json.loads(l) for l in open(HISTORY_FILE) if l.strip()]
    except Exception:
        return "(no history yet)"
    if term:
        rows = [r for r in rows if term.lower() in r.get("text", "").lower()]
    rows = rows[-n:]
    return "\n".join(f"[{r.get('t','')}] {r.get('who','')}: {r.get('text','')}"
                     for r in rows) or "(no matches)"

# ---------- calculator / convert ----------
def calc(expr):
    expr = expr.replace("^", "**").replace("x", "*").replace(",", "")
    tree = ast.parse(expr, mode="eval")
    ok = (ast.Expression, ast.BinOp, ast.UnaryOp, ast.Constant, ast.Load,
          ast.Add, ast.Sub, ast.Mult, ast.Div, ast.FloorDiv, ast.Mod,
          ast.Pow, ast.USub, ast.UAdd, ast.Call, ast.Name)
    for node in ast.walk(tree):
        if not isinstance(node, ok):
            raise ValueError("only math allowed")
        if isinstance(node, ast.Name) and node.id not in (
                "pi", "e", "sqrt", "abs", "round", "sin", "cos", "tan", "log"):
            raise ValueError("unknown name " + node.id)
    env = {"pi": math.pi, "e": math.e, "sqrt": math.sqrt, "abs": abs,
           "round": round, "sin": math.sin, "cos": math.cos,
           "tan": math.tan, "log": math.log10}
    return eval(compile(tree, "<calc>", "eval"), {"__builtins__": {}}, env)

UNITS = {  # to base: metre, kilogram, litre, celsius handled apart
 "mm":("m",.001),"cm":("m",.01),"m":("m",1),"km":("m",1000),
 "in":("m",.0254),"inch":("m",.0254),"inches":("m",.0254),
 "ft":("m",.3048),"foot":("m",.3048),"feet":("m",.3048),
 "yd":("m",.9144),"yard":("m",.9144),"yards":("m",.9144),
 "mi":("m",1609.344),"mile":("m",1609.344),"miles":("m",1609.344),
 "g":("kg",.001),"kg":("kg",1),"lb":("kg",.453592),"lbs":("kg",.453592),
 "oz":("kg",.0283495),"ton":("kg",907.185),
 "ml":("l",.001),"l":("l",1),"liter":("l",1),"liters":("l",1),
 "gal":("l",3.78541),"gallon":("l",3.78541),"gallons":("l",3.78541),
 "mph":("kmh",1.60934),"kmh":("kmh",1),"kph":("kmh",1)}
CURR = {"usd","eur","gbp","jpy","cad","aud","mxn","inr","cny","krw","brl"}

def convert(arg):
    m = re.match(r"([\d.]+)\s*([a-z]+)\s+(?:to\s+)?([a-z]+)", arg.lower())
    if not m:
        return "Say: convert 5 miles km  |  convert 100 usd eur  |  convert 72 f c"
    val, a, b = float(m.group(1)), m.group(2), m.group(3)
    if a in ("f", "c") and b in ("f", "c"):
        out = (val - 32) * 5 / 9 if a == "f" else val * 9 / 5 + 32
        return f"{val:g}°{a.upper()} = {out:.1f}°{b.upper()}"
    if a in CURR and b in CURR:
        try:
            u = (f"https://api.frankfurter.app/latest?amount={val}"
                 f"&from={a.upper()}&to={b.upper()}")
            with urllib.request.urlopen(u, timeout=10) as r:
                rate = json.load(r)["rates"][b.upper()]
            return f"{val:g} {a.upper()} = {rate:,.2f} {b.upper()} (live rate)"
        except Exception:
            return "Currency needs internet - could not reach rate service."
    if a in UNITS and b in UNITS and UNITS[a][0] == UNITS[b][0]:
        out = val * UNITS[a][1] / UNITS[b][1]
        return f"{val:g} {a} = {out:,.4g} {b}"
    return f"Don't know {a} -> {b}. Try miles/km, lb/kg, gal/l, f/c, usd/eur."

# ---------- web search / news / weather / translate ----------
def _get(url, timeout=15):
    ua = "curl/8.0" if "wttr.in" in url else "Mozilla/5.0"
    req = urllib.request.Request(url, headers={"User-Agent": ua})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode("utf-8", "ignore")

def web_search(query, news=False):
    q = urllib.parse.quote_plus(("news " if news else "") + query)
    clean = lambda s: html.unescape(re.sub(r"<[^>]+>", "", s)).strip()
    try:
        page = _get(f"https://lite.duckduckgo.com/lite/?q={q}")
    except Exception as e:
        return f"Web search failed ({e}). Internet on?"
    links = re.findall(r'href="([^"]+)" class=\'result-link\'>(.*?)</a>', page)
    snips = re.findall(r"class='result-snippet'[^>]*>(.*?)</td>", page, re.S)
    lines = []
    links = [(u, t) for u, t in links if "y.js" not in u and "ad_" not in u]
    for i, (url, title) in enumerate(links[:6]):
        real = urllib.parse.unquote(url.split("uddg=")[-1].split("&")[0]) \
            if "uddg=" in url else url
        snip = clean(snips[i])[:180] if i < len(snips) else ""
        lines.append(f"- {clean(title)}\n  {snip}\n  {real}")
    return "\n".join(lines) or "(no results)"

def weather(place="Little Rock"):
    try:
        return _get("https://wttr.in/" + urllib.parse.quote(place) +
                    "?format=%l:+%C+%t,+feels+%f,+wind+%w,+humidity+%h",
                    timeout=12).strip()
    except Exception as e:
        return f"Weather failed ({e}). Internet on?"

def translate(lang, text):
    try:
        u = ("https://api.mymemory.translated.net/get?q=" +
             urllib.parse.quote(text) + f"&langpair=en|{lang}")
        with urllib.request.urlopen(u, timeout=12) as r:
            out = json.load(r)["responseData"]["translatedText"]
        if out and "INVALID" not in out.upper():
            return out
    except Exception:
        pass
    try:  # brain fallback, offline
        return chat([{"role": "system", "content":
                      f"Translate to language code {lang}. Reply with translation only."},
                     {"role": "user", "content": text}]).strip()
    except Exception:
        return "Translate failed - internet off and brain not loaded."

def search_files(term):
    roots = [os.path.expanduser("~/storage/shared"),
             os.path.expanduser("~/storage/downloads"),
             os.path.expanduser("~"), "/storage/85A7-6078"]
    seen, hits = set(), []
    for root in roots:
        if not os.path.isdir(root):
            continue
        for dirpath, dirs, files in os.walk(root):
            dirs[:] = [d for d in dirs if not d.startswith(".")
                       and d not in ("Android", "node_modules")]
            if dirpath.count(os.sep) - root.count(os.sep) > 5:
                dirs[:] = []
            for f in files:
                if term.lower() in f.lower():
                    p = os.path.join(dirpath, f)
                    if p not in seen:
                        seen.add(p); hits.append(p)
                        if len(hits) >= 30:
                            return "\n".join(hits)
    return "\n".join(hits) or "(no files match)"

# ---------- reminders ----------
def load_reminders():
    try:
        return json.load(open(REMIND_FILE))
    except Exception:
        return []

def save_reminders(r):
    json.dump(r, open(REMIND_FILE, "w"))

def add_reminder(arg):
    m = re.match(r"(\d+)\s*(m|min|mins|h|hr|hrs|s|sec)\s+(.+)", arg, re.I)
    if m:
        n, unit, text = int(m.group(1)), m.group(2).lower(), m.group(3)
        secs = n * (3600 if unit.startswith("h") else
                    1 if unit.startswith("s") else 60)
        when = time.time() + secs
    else:
        m = re.match(r"(\d{1,2}):(\d{2})\s+(.+)", arg)
        if not m:
            return "Say: remind 10m call Mom  |  remind 18:30 dinner"
        now = time.localtime()
        when = time.mktime((now.tm_year, now.tm_mon, now.tm_mday,
                            int(m.group(1)), int(m.group(2)), 0, 0, 0, -1))
        if when <= time.time():
            when += 86400
        text = m.group(3)
    r = load_reminders(); r.append({"when": when, "text": text})
    save_reminders(r)
    return (f"Reminder set {time.strftime('%a %I:%M %p', time.localtime(when))}"
            f": {text}")

def reminders_thread():
    while True:
        try:
            r, now, keep = load_reminders(), time.time(), []
            for item in r:
                if item["when"] <= now:
                    run(f"termux-notification --title Moon --content "
                        f"{json.dumps(item['text'])}", timeout=15)
                    run(f"termux-toast {json.dumps('Moon: ' + item['text'])}",
                        timeout=15)
                    log_event("reminder fired: " + item["text"][:80])
                else:
                    keep.append(item)
            if len(keep) != len(r):
                save_reminders(keep)
        except Exception:
            pass
        time.sleep(20)

_remind_started = False
def start_reminders():
    global _remind_started
    if not _remind_started:
        _remind_started = True
        threading.Thread(target=reminders_thread, daemon=True).start()

# ---------- boot autostart ----------
def boot_install():
    d = os.path.expanduser("~/.termux/boot")
    os.makedirs(d, exist_ok=True)
    path = os.path.join(d, "moon-v9.sh")
    script = os.path.abspath(__file__)
    open(path, "w").write(
        "#!/data/data/com.termux/files/usr/bin/sh\n"
        "termux-wake-lock\n"
        f"python {script} serve >> ~/moon-serve.log 2>&1 &\n")
    os.chmod(path, 0o755)
    return ("Boot autostart written: " + path +
            "\nNeeds Termux:Boot app installed + opened once. "
            "Ball app also auto-starts after reboot (Settings toggle). "
            "Old moon-v6.sh/moon-v7.sh/moon-v8.sh boot files: delete so he starts once: "
            "rm -f ~/.termux/boot/moon-v6.sh ~/.termux/boot/moon-v7.sh ~/.termux/boot/moon-v8.sh")

# ---------- v6 built-ins (intercept before v5 search=project) ----------
_handle_builtin_v5 = handle_builtin
_confirm_v5 = confirm

# v9: root/task approval popup inside Moon Ball chatbox.
# confirm() while answering the ball registers a pending approval and waits;
# the ball polls cmd=pending_approval, shows Allow/Deny in the chatbox, and
# answers with cmd=approve arg="<id>:1|0". No Termux trip needed.
PENDING_APPROVAL = {"id": "", "what": "", "event": None, "result": False}
_APPROVAL_SEQ = [0]

def confirm(what):
    if REMOTE["on"]:
        if STATE.get("safe_mode", "ask") == "auto" and \
                not any(d in what.lower() for d in DESTRUCTIVE):
            log_event("ball auto-approved: " + what[:120]); return True
        _APPROVAL_SEQ[0] += 1
        aid = f"a{int(time.time())}-{_APPROVAL_SEQ[0]}"
        ev = threading.Event()
        PENDING_APPROVAL.update(id=aid, what=what, event=ev, result=False)
        log_event("ball approval asked: " + what[:120])
        ok = ev.wait(150) and bool(PENDING_APPROVAL["result"])
        if PENDING_APPROVAL["id"] == aid:
            PENDING_APPROVAL.update(id="", what="", event=None, result=False)
        log_event(("ball approved: " if ok else "ball denied/timeout: ") + what[:120])
        return ok
    return _confirm_v5(what)

def pending_approval_resp():
    return {"reply": "", "online": True, "suggestion": "",
            "approval_id": PENDING_APPROVAL["id"],
            "approval_what": PENDING_APPROVAL["what"]}

def resolve_approval(arg):
    aid, _, val = (arg or "").partition(":")
    if aid and aid == PENDING_APPROVAL["id"] and PENDING_APPROVAL["event"]:
        PENDING_APPROVAL["result"] = val.strip() in ("1", "true", "yes", "allow")
        PENDING_APPROVAL["event"].set()
        return "Allowed." if PENDING_APPROVAL["result"] else "Denied."
    return "No pending approval (already answered or timed out)."

def handle_builtin(user, messages):
    low = user.lower().strip()
    arg = user.split(None, 1)[1].strip() if " " in user.strip() else ""
    if low == "help":
        print(HELP_V6 + HELP + HELP_V5); return True
    if low.startswith("search files ") or low.startswith("files "):
        term = re.sub(r"^(search files|files)\s+", "", user, flags=re.I)
        print("\nMoon files:\n" + search_files(term)); return True
    if low.startswith("search project ") or low.startswith("psearch "):
        term = re.sub(r"^(search project|psearch)\s+", "", user, flags=re.I)
        return _handle_builtin_v5("search " + term, messages)
    if low.startswith("search web "):
        print("\nMoon web:\n" + web_search(arg[4:])); return True
    if low.startswith("search "):
        print("\nMoon web:\n" + web_search(arg)); return True
    if low == "news" or low.startswith("news "):
        print("\nMoon news:\n" + web_search(arg or "top stories", news=True))
        return True
    if low == "weather" or low.startswith("weather "):
        print("\nMoon weather: " + weather(arg or "Little Rock")); return True
    if low.startswith("open link ") or low.startswith("link "):
        url = arg.split()[-1]
        if not url.startswith("http"):
            url = "https://" + url
        rc, out = run(f"termux-open-url {json.dumps(url)}", timeout=15)
        print("\nMoon:", "Opened " + url if rc == 0 else
              "Could not open (termux-api?): " + out[:200]); return True
    if low == "history" or re.match(r"history \d+$", low):
        n = int(arg) if arg.isdigit() else 20
        print("\nMoon history:\n" + history_read(n)); return True
    if low.startswith("history search "):
        print("\nMoon history:\n" + history_read(30, arg[7:])); return True
    if low.startswith("bookmark "):
        append_line(BOOKMARK_FILE, f"- [{time.strftime('%Y-%m-%d')}] {arg}")
        print("\nMoon: Bookmarked."); return True
    if low == "bookmarks":
        print("\nMoon bookmarks:\n" +
              (load_text(BOOKMARK_FILE, 4000) or "(none yet)")); return True
    if low.startswith("calc "):
        try:
            print(f"\nMoon: {arg} = {calc(arg):,.10g}")
        except Exception as e:
            print("\nMoon: Calc error:", e)
        return True
    if low.startswith("convert "):
        print("\nMoon: " + convert(arg)); return True
    if low.startswith("remind cancel"):
        r = load_reminders()
        try:
            gone = r.pop(int(arg.split()[-1]) - 1); save_reminders(r)
            print("\nMoon: Cancelled:", gone["text"])
        except Exception:
            print("\nMoon: Say reminders, then remind cancel <number>")
        return True
    if low.startswith("remind "):
        print("\nMoon: " + add_reminder(arg)); start_reminders(); return True
    if low == "reminders":
        r = load_reminders()
        print("\nMoon reminders:")
        for i, item in enumerate(r, 1):
            print(f"  {i}. {time.strftime('%a %I:%M %p', time.localtime(item['when']))}"
                  f" - {item['text']}")
        if not r:
            print("  (none) remind 10m <text>")
        return True
    if low.startswith("translate "):
        parts = arg.split(None, 1)
        if len(parts) == 2 and len(parts[0]) <= 5:
            print("\nMoon: " + translate(parts[0].lower(), parts[1]))
        else:
            print("\nMoon: Say translate es <text>  (es fr de ja ko zh...)")
        return True
    if low.startswith("spell "):
        s = spell_suggest(arg)
        print("\nMoon:", f"Did you mean: {s[0]}?" if s else
              f"'{arg}' looks spelled right.")
        return True
    if low == "model" or low == "models":
        print("\nMoon: " + model_info()); return True
    if low.startswith("model delete "):
        print("\nMoon: " + delete_model(arg[7:])); return True
    if low.startswith("model "):
        print("\nMoon: " + set_model(arg)); return True
    if low == "brain restart" or low == "restart brain":
        start_server(force_restart=True)
        print("\nMoon: Brain restarted. " + model_info()); return True
    if low == "boot install":
        print("\nMoon: " + boot_install()); return True
    if low == "serve":
        print("\nMoon: Ball server already runs with moon. "
              "Headless: python ~/moon_agent.py serve"); return True
    return _handle_builtin_v5(user, messages)

# ---------- floating-ball localhost server ----------
def ball_reply(text, mode="chat"):
    """One ball message -> reply text. Reuses merged chat/tasks/search."""
    global BALL_MESSAGES
    text = (text or "").strip()
    if not text:
        return "Ask me something, Professor."
    if mode == "search" and not re.match(
            r"(search|news|weather|history|bookmark)", text, re.I):
        text = "search " + text
    if mode == "apps" and not re.match(
            r"(open|screen|tap|type|back|home|recents)\b", text, re.I):
        text = "open " + text
    if mode == "code" and not re.match(
            r"(project|check|search|add|remove|undo|decompile|rebuild|sign|"
             r"testinstall|explain|template|psearch)\b", text, re.I):
        text = "Code task: " + text
    if mode == "tasks" and not re.match(r"(queue|plan|step|remind|backup|"
                                        r"cable|send|deps|battery|log)\b",
                                        text, re.I):
        text = "Task: " + text
    history_add("Professor", text)
    with BALL_LOCK:
        if BALL_MESSAGES is None:
            BALL_MESSAGES = [{"role": "system", "content": system_prompt()}]
        buf = io.StringIO()
        REMOTE["on"] = True
        try:
            with redirect_stdout(buf):
                handled = handle_builtin(text, BALL_MESSAGES)
            out = buf.getvalue().strip()
            if handled:
                reply = re.sub(r"^Moon( \w+)?:\s*", "", out, flags=re.M)
                reply = reply.strip() or "Done."
            else:
                BALL_MESSAGES.append({"role": "user", "content": text})
                if len(BALL_MESSAGES) > 24:
                    BALL_MESSAGES = [BALL_MESSAGES[0]] + BALL_MESSAGES[-20:]
                reply = chat(BALL_MESSAGES).strip()
                BALL_MESSAGES.append({"role": "assistant", "content": reply})
                cmd = extract_bash(reply)
                shown = reply.split("```bash")[0].strip()
                if cmd:
                    if is_safe(cmd):
                        rc, result = run(cmd, timeout=120)
                        reply = (shown + "\n" + (result or "(no output)")[:2500]).strip()
                    elif confirm("Run:\n" + cmd):
                        rc, result = run(cmd, timeout=300)
                        reply = (shown + "\n" + (result or "(no output)")[:2500]).strip()
                    else:
                        reply = (shown + "\nNot run \u2014 you denied it in Moon Ball:\n"
                                 + cmd).strip()
                    BALL_MESSAGES.append({"role": "user", "content":
                                          "Ball result shown to Professor."})
                elif shown:
                    reply = shown
        except Exception as e:
            reply = f"Brain error: {e}. Is llama-server up? Say deps in Termux."
        finally:
            REMOTE["on"] = False
    history_add("Moon", reply)
    return reply[:6000]

def _ball_client(conn):
    try:
        conn.settimeout(600)
        data = b""
        while not data.endswith(b"\n"):
            chunk = conn.recv(65536)
            if not chunk:
                break
            data += chunk
        req = json.loads(data.decode() or "{}")
        cmd = req.get("cmd", "")
        if cmd == "pending_approval":
            resp = pending_approval_resp()
        elif cmd == "approve":
            resp = {"reply": resolve_approval(req.get("arg", "")),
                    "online": True, "suggestion": ""}
        elif cmd == "ping":
            resp = {"reply": "online - " + os.path.basename(model_path()),
                    "online": True, "suggestion": ""}
        elif cmd == "model_info":
            resp = {"reply": model_info(), "online": True, "suggestion": ""}
        elif cmd == "restart":
            start_server(force_restart=True)
            resp = {"reply": "Brain restarted. " + model_info(),
                    "online": True, "suggestion": ""}
        elif cmd == "list_models":
            resp = {"reply": list_models_text(), "online": True, "suggestion": ""}
        elif cmd == "delete_model":
            resp = {"reply": delete_model(req.get("arg", "")),
                    "online": True, "suggestion": ""}
        elif cmd == "set_model":
            resp = {"reply": set_model(req.get("arg", "")),
                    "online": True, "suggestion": ""}
        else:
            text = req.get("text", "")
            resp = {"reply": ball_reply(text, req.get("mode", "chat")),
                    "online": True, "suggestion": spell_fix_line(text)}
        conn.sendall((json.dumps(resp) + "\n").encode())
    except Exception as e:
        try:
            conn.sendall((json.dumps(
                {"reply": f"Ball link error: {e}", "online": True,
                 "suggestion": ""}) + "\n").encode())
        except Exception:
            pass
    finally:
        conn.close()

_ball_started = False
def start_ball_server():
    global _ball_started
    if _ball_started:
        return True
    try:
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind(("127.0.0.1", BALL_PORT)); srv.listen(5)
    except OSError as e:
        print(f"Ball server not started ({e}) - already running?")
        return False
    _ball_started = True
    def loop():
        while True:
            try:
                conn, _ = srv.accept()
                threading.Thread(target=_ball_client, args=(conn,),
                                 daemon=True).start()
            except OSError:
                break
    threading.Thread(target=loop, daemon=True).start()
    print(f"Floating ball link up: 127.0.0.1:{BALL_PORT}")
    return True

def serve_forever():
    """Headless for Termux:Boot: brain + ball server + reminders, no typing."""
    print(f"Moon v{VERSION} serve - brain + ball link, no chatbox needed.")
    deps_check()
    start_server()
    start_ball_server()
    start_reminders()
    log_event("Moon v9 serve started")
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        print("Moon serve off.")


def main():
    print(f"Moon v{VERSION} - deps/battery/backup check...")
    deps_check()
    b=battery()
    if b.get("percentage") is not None: print("Battery:", b.get("percentage"), "%", b.get("status",""))
    bk=daily_backup()
    if bk: print("Daily backup:", bk)
    log_event("Moon v9 started")
    server = start_server()
    start_ball_server()
    start_reminders()
    messages = [{"role": "system", "content": system_prompt()}]
    try:
        while True:
            try:
                user = input("\nProfessor> ").strip()
            except (EOFError, KeyboardInterrupt):
                break
            if user.lower() in ("quit", "exit"):
                break
            if not user:
                continue
            history_add("Professor", user)
            if handle_builtin(user, messages):
                continue
            messages.append({"role": "user", "content": user})
            # keep context bounded for 4096 ctx
            if len(messages) > 24:
                messages = [messages[0]] + messages[-20:]
            for _ in range(8):
                reply = chat(messages)
                messages.append({"role": "assistant", "content": reply})
                cmd = extract_bash(reply)
                shown = reply.split("```bash")[0].strip()
                if shown:
                    print("\nMoon:", shown)
                if not cmd:
                    if not shown:
                        print("\nMoon:", reply.strip())
                    break
                if is_safe(cmd):
                    print("\nMoon running (safe):", cmd)
                elif not confirm("Run:\n" + cmd):
                    messages.append({"role": "user", "content":
                        "Professor declined that command. Suggest another way or stop."})
                    continue
                if not battery_guard("that command"):
                    messages.append({"role": "user", "content": "Professor paused for battery."})
                    continue
                rc, result = run(cmd, timeout=300)
                if rc != 0:
                    r = retry_fix(cmd, rc, result)
                    if r: rc, result = r
                log_event(f"ran rc={rc}: {cmd[:100]}")
                result = (result or "(no output)")[:4000]
                print("\n--- output ---\n" + result)
                if rc != 0:
                    fixes = analyze_build_error(result)
                    for fix in fixes:
                        print("Fix idea:", fix)
                messages.append({"role": "user", "content":
                    f"Command output (rc={rc}):\n{result}\nContinue or confirm done."})
    finally:
        # v5 faster brain: leave llama-server loaded for next tasks run
        print("\nMoon off. Brain stays loaded for fast restart (say brain to check).")

if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "serve":
        serve_forever(); sys.exit(0)
    _tries = 0
    while True:
        try:
            main(); break
        except KeyboardInterrupt:
            break
        except Exception as e:
            _tries += 1
            print(f"\nMoon crashed ({e}). Restart {_tries}/3...")
            log_event(f"crash restart {_tries}: {e}")
            if _tries >= 3:
                raise
            time.sleep(2)

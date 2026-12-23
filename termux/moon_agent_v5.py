#!/usr/bin/env python3
"""Moon agent v5 for Termux (Boston): merged chat + tasks + app control + APK work.
Same Qwen3 heretic GGUF / llama-server as v3. NO voice. NO screenshot-read.
Merges into existing setup: keep `moon` = fast plain llama, point `tasks` at this.
  python ~/moon_agent.py
Helper app (Moon Bridge, accessibility) listens on 127.0.0.1:8765 for app
control; without it, root uiautomator/input fallback is used.
Safe read-only commands auto-run. Changes/deletes/root ask y/N first.
Built-ins (no model round-trip): help, remember, notes, learn, screen, tap,
type, open, back, home, search, project, check, add, remove, undo,
decompile, rebuild, sign, testinstall, rootcheck
"""
import json, os, re, shutil, socket, subprocess, sys, time, urllib.request

MODEL = os.path.expanduser("~/models/p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf")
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

def start_server():
    try:
        urllib.request.urlopen(BASE + "/health", timeout=2)
        return None
    except Exception:
        pass
    if not os.path.exists(MODEL):
        print("Model not found:", MODEL); sys.exit(1)
    print("Starting Moon brain... (first load takes a bit)")
    p = subprocess.Popen(["llama-server", "-m", MODEL, "-c", "4096",
                          "--port", str(PORT), "--temp", "0.9"],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    for _ in range(180):
        try:
            urllib.request.urlopen(BASE + "/health", timeout=2)
            print("Moon is up. Type a task, 'help', or 'quit'.")
            return p
        except Exception:
            time.sleep(1)
    print("Server did not start. Is llama-cpp installed?")
    sys.exit(1)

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
VERSION = "5.0"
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
        ("GGUF model", os.path.exists(MODEL), ""),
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
        print("  Note: GGUF/apktool jar/helper are files/apps, not pkg installs.")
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
            print("\nMoon: Brain loaded and reused (no reload each task).")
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


def main():
    print(f"Moon v{VERSION} - deps/battery/backup check...")
    deps_check()
    b=battery()
    if b.get("percentage") is not None: print("Battery:", b.get("percentage"), "%", b.get("status",""))
    bk=daily_backup()
    if bk: print("Daily backup:", bk)
    log_event("Moon v5 started")
    server = start_server()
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

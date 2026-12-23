# Moon Termux Project — Complete Rebuild Notes v6 (Professor, 2026-12-22)

If you lose it, rebuild in this exact order. Phone: Moto G Stylus 5G 2024
(Boston, XT2419-1), 8 GB RAM, Android 15, KernelSU root. No voice.
Brain = local GGUF in Termux. Ball = floating chatbox. Bridge = app control.

## The whole project, in order

| # | Piece | File | Size | Package / where |
|---|-------|------|------|-----------------|
| 1 | Brain model | `p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf` | ~1.93 GB | Termux `~/models/` |
| 2 | Merged script v6 | `moon_agent_v6.py` | 73,045 B | Termux `~/moon_agent.py` |
| 3 | Script zip | `moon-termux-upgrade-v6.zip` | 23,548 B | Downloads (script+README+boot.sh) |
| 4 | Floating ball | `moon-ball-v6.apk` | 45,521 B | `com.moon.ball` 6.0/code 6 |
| 5 | Bridge helper | `moon-bridge-helper-v1.apk` | 16,857 B | `com.moon.bridge` 1.0/code 1 |
| 6 | ApkTool app (context) | `moon-apktool-v2.apk` | 72,782,842 B (70 MB) | `com.moon.apktool` 2.0/code 2 |

Source locations (Moon's workspace, rebuild from these):
- Script: `~/workspace/proactivity/termux-moon/moon_agent_v6.py`
  (older: v5 50,512 B, v4 30,259 B, v3, moon_face.py in same folder)
- Ball: `~/workspace/moon-ball/` (src/, res/, AndroidManifest.xml, build.sh, README.md)
- Bridge: `~/workspace/moon-bridge-helper/` (src/, res/, manifest, build.sh, debug.keystore)
- ApkTool: `~/workspace/apktool-app/` (build.sh, assets/, deps/, debug.keystore)
- Deliverables: `~/workspace/your_files/` (all files in table above)
- Preview pic: `~/workspace/your_files/moon-floating-ball-chatbox-preview.webp` 210,192 B
- Old notes: `~/workspace/your_files/moon-termux-rebuild-notes.md` (v3 era)

How they connect (localhost = phone talking to itself, no internet):
- Ball chatbox → script server `127.0.0.1:8770` (newline JSON)
- Script → llama-server brain `127.0.0.1:8080`
- Script → Bridge accessibility `127.0.0.1:8765` (screen/tap/type any app)
- Script fallback: root `uiautomator`/`input` if bridge off

## Step 1 — Termux basics + dependencies
Install Termux + Termux:API + Termux:Boot (F-Droid versions, same source).
In Termux:
```
termux-setup-storage
pkg update && pkg upgrade -y
pkg install -y python termux-api llama-cpp openjdk-21 android-tools
pip install -U "huggingface_hub[cli]"
termux-battery-status
```
- `openjdk-21` + `android-tools` (adb) are the two that showed MISS on
  2026-12-22; script asks y/N and installs them itself (`deps` command).
- `apktool_3.0.3.jar` (~15 MB) is a file, not a pkg: put it in `~/`
  for Termux rebuilds, or just use Moon ApkTool app instead.

## Step 2 — Brain model (GGUF)
```
HF_HUB_DISABLE_XET=1 hf download bartowski/p-e-w_Qwen3-4B-Instruct-2507-heretic-GGUF p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf --local-dir ~/models
ls -lh ~/models/
llama-cli -m ~/models/p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf -c 4096
```
- Heretic = refusal-cut, not guaranteed uncensored. Q3_K_M ~1.93 GB,
  ctx 4096, ~5.3 tok/s on Boston. Ctrl+C once stops typing, again exits.
- Keep model INTERNAL storage. SD card = storage only; bigger model =
  slower + RAM-tight. Keep brains 2–4 GB each (20 GB SD idea dropped).
- Work/memory folder: physical SD `/storage/85A7-6078/moon`
  (memory.txt, learnings.txt, state.json, backups/), fallback `~/moon-work`.
  "sdcard" = physical card 85A7-6078, not internal `/sdcard`.

## Step 3 — Script v6 (merged chatbox + tasks + search)
Download `moon-termux-upgrade-v6.zip` to Downloads, then paste:
```
cd ~/storage/downloads && unzip -o moon-termux-upgrade-v6.zip && cp moon_agent_v6.py ~/moon_agent.py
```
Zip contains: moon_agent_v6.py (73,045 B), moon-v6-README.md (2,174 B),
moon-v6-boot.sh (187 B).
One `moon` = chat + tasks + search together. No separate typing.
Features: web/file/project search, news, weather, open link, history,
bookmarks, calc, convert, reminders, translate, spell suggestions,
app control, decompiled APK read/add/remove (right placement: smali/,
res/layout/, assets/, lib/arm64-v8a/, manifest checks), rebuild/sign/
testinstall, root ask-first, undo/backups, error fixer, queue, plan,
watch, cable OTG ADB to another Android, phone-to-phone send, SD backup,
crash guard, plain log, learning memory file (not retraining).
Safe read-only auto-runs; changes/deletes/root ask y/N first.

## Step 4 — Clean bashrc (IMPORTANT — this broke on 2026-12-22)
Old stacked `moon()`/`tasks()` functions + duplicate aliases caused
`syntax error near unexpected token '('`. Clean version only:
```
cp ~/.bashrc ~/.bashrc.bak
printf "alias moon='python ~/moon_agent.py'\nalias tasks='python ~/moon_agent.py'\n" > ~/.bashrc
source ~/.bashrc && moon
```
WARNING: `> ~/.bashrc` wipes it — backup first line saves the old one.
Both `moon` and `tasks` point at the merged script. If `moon` still
opens plain llama, ball shows Offline — aliases are wrong, redo this step.

## Step 5 — Moon Bridge helper (app control)
1. Install `moon-bridge-helper-v1.apk` (16,857 B, com.moon.bridge).
2. Open once → button 1 → enable Moon Bridge accessibility.
3. Restricted-setting block? Settings → Apps → Moon Bridge → ⋮ →
   **Allow restricted settings** → back → Accessibility ON.
   (Proven working 2026-12-22: ON, listening, screen read worked.)
After that: background only, you never open it again. Just Termux/ball.

## Step 6 — Floating ball (his own chatbox)
1. Install `moon-ball-v6.apk` (45,521 B, com.moon.ball, beside Moon Face,
   does not replace it).
2. Open Moon Ball once: Allow overlay → Start ball → Test Termux link.
   Restricted block? Same fix: Settings → Apps → Moon Ball → ⋮ →
   Allow restricted settings.
3. Tap ball → floating dark chatbox over any app, text right there,
   no opening Termux/app. Green Online = script running.
Ball: glossy black, silver rim/ears/eyes/smile, blink/look/bounce/
squash/tilt/breathe, sleep 25s, drag, edge-peek. Spell bar
"Did you mean: search?" tap-to-fix. Search/Tasks/Code/Apps buttons.

## Step 7 — Always-on after reboot
1. Termux:Boot installed + opened once.
2. In Moon chat type: `boot install`
3. Ball auto-starts after reboot if overlay granted.
Exit Termux = ball goes Offline unless serve/boot running.
Restart anytime: open Termux, type `moon` → back Online.
Headless: `python ~/moon_agent.py serve`

## Step 8 — First tests (in order)
1. Termux `moon` → deps check: python/llama/GGUF/termux-api/bridge OK;
   java/adb MISS → answer y to install, wait (big download, not stuck).
2. Ball tap → green Online dot.
3. In ball chatbox: `calc 6*7` → 42. Then `weather`. Then `serch my files`
   (spell help offers search).
4. In Termux Moon: `rootcheck`, then `screen`, then `help`, `deps`, `log`.
5. Chat plain: `hey` → brain answers (first load 30–60s).

## Troubleshooting Offline
- Ball Offline / "Termux brain offline — open Termux, run: moon serve":
  script not running. Open Termux → `moon`. That's the fix 9/10 times.
- Still offline: check aliases (Step 4), check `~/moon_agent.py` is v6,
  Termux not killed by battery saver (allow background / wake lock:
  `termux-wake-lock`), reboot then `boot install` again.
- App control dead: Bridge accessibility got turned off — Step 5 again.
- Ball gone: overlay permission off, or Start ball in Moon Ball app.
- bashrc syntax error: Step 4 clean version, restore from ~/.bashrc.bak
  only if you need something from it.
- Slow/hot: plug in, battery guard pauses heavy work under 20%.

## Rebuild APKs from source (Moon's machine)
Needs Android SDK build-tools 34.0.0, platform android-34, JDK 17 at
`~/jdk17`, SDK at `~/Android`.
```
cd ~/workspace/moon-ball && ./build.sh          # -> your_files/moon-ball-v6.apk
cd ~/workspace/moon-bridge-helper && ./build.sh # -> your_files/moon-bridge-helper-v1.apk
cd ~/workspace/apktool-app && ./build.sh        # -> your_files/moon-apktool-v2.apk
```
Ball signs with `~/workspace/moon-face/debug.keystore` (same cert as
Moon Face); bridge/apktool use their own debug.keystore. Pure Java,
aapt2 → javac → d8 → zipalign → apksigner v2+v3, verified in build.sh.
Script needs no build: copy moon_agent_v6.py, done.

## ApkTool context (separate app, same project family)
Moon ApkTool v2 (70 MB, com.moon.apktool): pick APK → decompile →
read/edit smali/XML with search → add/remove files → rebuild + sign →
export. Bundles OpenJDK 21 + apktool_3.0.3.jar + in-process engine
fallback. Decompile proven on Boston 2026-12-22. Termux script does the
same jobs by chat; ApkTool is the visual way. Brain-folder v3 previewed
(~90 MB, assets/moon-brain/) — not built, waiting on Professor's Go.

## Rules that keep it working
- Preview + size before building anything new. No voice. No screenshot-read.
- Root/changes/deletes always ask first (safemode ask; `safemode auto`
  only loosens non-destructive).
- Never fake tool output; real command or say it failed.
- Back up memory/projects to SD (`backup` command) before big changes.

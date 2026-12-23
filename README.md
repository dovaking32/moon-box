# Moon Box

Moon Box is a floating black Moon ball for Android with its own chatbox,
powered by a local GGUF brain running in Termux on the same phone.
No cloud brain, no API key: the model runs on-device.

**Current pair: Moon Ball v11 + Termux script v9.**
Ball v11 and script v9 go together (root Allow popup in the chatbox
needs both). Typing `moon` in Termux starts him online.

## Pieces, in order

1. **Termux** (F-Droid build) — runs the brain and the agent script.
2. **GGUF model** in Termux `~/models/` — current brain:
   `p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf` (~1.93 GB, ctx 4096).
   Picked GGUFs should land in Termux `~/models`, not Download.
   The model file is NOT in this repo (too big); download it yourself.
3. **Termux script** `termux/moon_agent_v9.py` — one merged `moon`
   command: chat + tasks + search. Localhost servers: ball link
   `127.0.0.1:8770`, llama brain `127.0.0.1:8080`, bridge `127.0.0.1:8765`.
4. **Moon Bridge helper v1** (`moon-bridge/`, `com.moon.bridge`) —
   accessibility helper so the agent can read/tap/type in apps.
   Open once, allow restricted settings if Android blocks it, enable
   Moon Bridge in Accessibility. Then just use Termux / the ball.
5. **Moon Ball v11** (`moon-ball/`, `com.moon.ball`) — floating ball +
   chatbox over other apps. Tabs: Home / Connect / GGUF / Settings.

## Install order (fresh phone)

1. Install Termux, run `termux-setup-storage`.
2. Termux deps: `pkg install -y python llama-cpp openjdk-21 android-tools termux-api procps`
   (script `deps` command checks; `deps install` installs. apktool jar is a
   separate file in `~/` if you want Termux-side APK rebuilds.)
3. Put your GGUF in `~/models/`.
4. Copy script: `cp moon_agent_v9.py ~/moon_agent.py`
   Clean aliases in `~/.bashrc` (back it up first):
   `alias moon='python ~/moon_agent.py'` and `alias tasks='python ~/moon_agent.py'`
5. Install Moon Bridge helper APK, enable its accessibility service.
6. Install Moon Ball APK, allow overlay, tap Start ball.
7. In Termux run `moon` — ball dot goes green Online.
8. Optional boot: type `boot install` inside Moon (Termux:Boot),
   delete old `moon-v6/v7/v8.sh` boot files if present.

Upgrade paste (script): 
`cd ~/storage/downloads && unzip -o moon-termux-upgrade-v9.zip && cp moon_agent_v9.py ~/moon_agent.py && moon`
If an old Moon is still running: `pkill -f moon_agent.py` first.

## What v11 + script v9 added

- **Root/task permission popup inside the chatbox**: ask a task/root
  thing in the ball, Allow/Deny pops up in the chatbox, Allow runs it.
  No trip back to Termux. No answer in ~2.5 min = denied.
- **Hold to copy**: hold a word/sentence/paragraph in any chat bubble,
  drag selection handles, tap Copy.
- **Chatbox higher**: panel near top, shorter, keyboard does not cover
  the text you are typing.
- Script banner fixed (says Moon v9.0). Boot file `moon-v9.sh`.

## Version history (correct order)

- Ball v6: first floating ball + own chatbox, localhost to Termux.
- Ball v7: realer icon, expressions, notebook, peek, mood rim.
- Ball v8: less sleep, 16 little idle activities.
- Ball v9 + script v7: Home/Connect/Settings tabs, settings switches,
  easy Connect-to-Termux, pick your own GGUF, `model` switch.
- Ball v10 + script v8: GGUF tab, pick GGUF or zip (unzips inside),
  Use/Delete models, offline-brain badge, in-use delete locked.
- Ball v11 + script v9: root Allow popup in chatbox, hold-to-copy,
  chatbox higher. **Current.**
- Script v4: merged tasks agent + Moon Bridge. v5: deps/brain-loaded/
  cache/templates/watch/plans/cable ADB/queue (no voice, no screenshot).
  v6: merged chat+tasks+search, spell help, ball server, boot.
  v7: model switch. v8: list/delete models. v9: ball approval popup.

APK/zip release files (Ball v6-v11, Bridge v1, script zips v4-v9) are
binary and are NOT in this repo snapshot; see `docs/RELEASES.md` for the
list + SHA-256. Attach them as GitHub Release assets.

## Build from source

Needs JDK 17 + Android SDK build-tools 34 + platform android-34.
Your own signing keystore (not in repo):
`keytool -genkeypair -keystore ~/.moon-debug.keystore -alias moon -keyalg RSA -keysize 2048 -validity 10000`
Then `cd moon-ball && ./build.sh` and `cd moon-bridge && ./build.sh`.
Env overrides: `MOON_KEYSTORE`, `MOON_KS_PASS`, `MOON_OUT`,
`JAVA_HOME`, SDK at `~/Android`. Note: repo manifest uses the vector
`@drawable/ic_moon` icon so it builds without binary PNGs; release APKs
used rendered PNG launcher icons from the same ball constants.
Same signing cert across Ball versions = installs over, keeps settings.

## Safety notes

- Root/destructive actions ask first (ball Allow popup or Termux y/N).
  Small local models hallucinate code: read before Allow, say Deny/No
  to kill/restart/delete code you did not check.
- No GGUF, keys, passwords, or signing key in this repo.
- Own devices/lab only for root, cable ADB, and APK work.

## How to start it up (every time)

1. Open Termux.
2. Type: `moon`
   (Same thing: `tasks`, or `python ~/moon_agent.py`.)
3. Wait for deps check + `Moon is up` + `Floating ball link up: 127.0.0.1:8770`.
   First brain load takes a bit; after that brain stays loaded for fast restart.
4. Tap the floating ball — dot green Online, chat in the chatbox.
   Chatbox sits high so keyboard does not cover your typing.
5. Stop: type `quit` (or `exit`) in Termux, Ctrl+C stops generation,
   Ctrl+C again exits. Exiting Termux = ball Offline. Type `moon` = Online again.
6. Headless (ball only, no Termux typing): `python ~/moon_agent.py serve`
   Boot auto-start: inside Moon type `boot install` (needs Termux:Boot app),
   delete old `moon-v6/v7/v8.sh` boot files. Reboot test: ball Online by itself.
7. Ball Offline fix: Termux running? `moon` typed? Old Moon stuck:
   `pkill -f moon_agent.py; pkill llama-server` then `moon`.
   Termux closing: plug in, Termux battery Unrestricted / Allow background,
   `termux-wake-lock`, stop heavy apps. Do NOT flash firmware from Termux
   if it keeps closing.

First-time setup commands (Termux shell, once):
```
termux-setup-storage
pkg update && pkg upgrade -y
pkg install -y python llama-cpp openjdk-21 android-tools termux-api procps
mkdir -p ~/models   # put GGUF here, e.g. p-e-w_Qwen3-4B-Instruct-2507-heretic-Q3_K_M.gguf
cp ~/storage/downloads/moon_agent_v9.py ~/moon_agent.py
cp ~/.bashrc ~/.bashrc.bak
printf "alias moon='python ~/moon_agent.py'\nalias tasks='python ~/moon_agent.py'\n" > ~/.bashrc
source ~/.bashrc && moon
```
Upgrade script paste:
`cd ~/storage/downloads && unzip -o moon-termux-upgrade-v9.zip && cp moon_agent_v9.py ~/moon_agent.py && moon`

## ALL Termux commands (inside Moon, type at Professor> prompt)

Chat/search/everyday:
- `help` — all commands. `quit` / `exit` — stop.
- Plain words — chat or ask a task; Moon writes/runs code, asks Allow/y/N first.
- `search <words>` web search in chat. `search web <words>` same.
- `search files <words>` / `files <words>` find files phone/SD.
- `search project <words>` / `psearch <words>` search decompiled project.
- `news [topic]` / `weather [place]` (default Little Rock)
- `open link <url>` / `link <url>`
- `history [n]` / `history search <words>`
- `bookmark <text|url>` / `bookmarks`
- `calc <math>` e.g. `calc 15*8+3`
- `convert 5 miles km` / `convert 100 usd eur`
- `remind 10m <text>` / `remind 18:30 <text>` / `reminders` / `remind cancel <n>`
- `translate es <text>` (es fr de pt it ja ko zh ar hi ru...)
- `spell <word>` spelling help (chatbox also shows Did you mean)

Brain/model:
- `model` show/list GGUFs. `model <name-or-path>` switch brain (restarts).
- `model delete <gguf>` delete GGUF, never the one in use.
- `brain` brain status. `brain restart` restart llama brain.
- `deps` check dependencies. `deps install` install missing.
- `battery` battery + guard. `safemode ask|auto` (destructive always asks).
- `serve` headless ball mode note. `boot install` Termux:Boot auto-start.
- `update` check Downloads for newer script. `log` plain-English log.
- `backup` backup now (SD card if present).

Memory/learning (memory file, not retraining):
- `remember <thing>` / `notes`
- `learn <correction>` / `learned`

App control (Moon Bridge helper, else root fallback):
- `screen [in N]` read foreground app text. `cache` / `cache clear`
- `tap <text|x y>` / `type <text>` / `open <package|name>`
- `back` / `home` / `recents`
- `watch [text]` watch screen changes, Ctrl+C stop.
- `rootcheck` test root permission.

APK project work:
- `project <folder>` set decompiled project. `check` structure check.
- `search <term> [folder]` search project code.
- `add <file> [dest]` right-place add, backed up. `remove <path>` / `undo`
- `decompile <apk> [folder]` / `rebuild` / `sign` / `testinstall`
- `template list` / `template <name>` (activity/service/layout/strings/readme)
- `explain <file>` plain-English code explain.

Plans/queue/cable:
- `plan <goal>` / `steps` / `step` run next step.
- `queue add <job>` / `queue` / `queue run` / `queue clear`
- `cable devices|screen|open <pkg>|tap <x y>|type <text>|install <apk>|pull <path>|push <file>`
  other Android via OTG ADB (USB debugging on, accept prompt on it).
- `send <file>` send file by cable or WiFi link.

Ball chatbox: same commands work typed in the ball. Root/task Allow/Deny
popup appears in chatbox (v11+v9). Hold word/sentence/paragraph to copy.
Search/Tasks/Code/Apps buttons set mode; tap again = plain chat.

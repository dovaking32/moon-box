# Moon Box startup + all Termux commands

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

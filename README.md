# OSRS MCP

A RuneLite plugin that lets Claude, Codex or any other MCP client answer questions about **your** Old School RuneScape
account. It runs a small read-only server inside RuneLite, on your computer only.

Things to ask:

- "What's the best melee setup I own for my Slayer task?"
- "Which quests can I do right now, and which should I do first?"
- "What am I missing for Barrows gloves?"
- "What's the quickest path for our group to finish Song of the Elves?"
- "How far am I from the hard Ardougne diary?"

## Install on Windows

You need [RuneLite](https://runelite.net) installed already; setup stops if it is not.

1. Download **OSRS-MCP-Setup.exe** from the [latest release](https://github.com/jdawsondev/osrs-mcp/releases/latest)
   and run it. It needs no administrator rights. The installer is not code-signed, so Windows may warn about an unknown
   publisher; choose **More info > Run anyway** if you trust this project. To check your download, compare its SHA-256
   hash with the `.sha256` file in the release.
2. Leave the apps you use ticked. Setup connects them for you and keeps a copy of any settings file it changes.
3. Fully quit Claude (from the system tray) or Codex, and reopen it.
4. Start **RuneLite with OSRS MCP** from the desktop and log in. For a Jagex account, open the Jagex account panel in
   RuneLite's sidebar, choose **Add Jagex Account**, pick your character, then click **Play Now**.
5. In RuneLite's **OSRS MCP** settings, turn on **OSRS Wiki lookups**, and **Group member lookups** if you are in an
   ironman group. Both are off by default because they contact third-party servers.
6. Open your bank once. The game only sends its contents while it is open, so the plugin remembers them from then on.

Your normal RuneLite shortcut still works, but starts without this plugin. The new shortcut uses the
RuneLite you already have; nothing downloads another copy. After a RuneLite update it asks you to open the normal RuneLite
once, which updates itself. The only extra download is RuneLite's small Jagex account sign-in helper, which the normal
RuneLite leaves out. The shortcut starts RuneLite in developer mode, which is what allows a plugin from outside the
Plugin Hub.

If you install Claude or Codex later, run **Connect Claude and Codex** from the Start menu. To update, quit RuneLite and
Claude, then run the newer installer. To remove everything, including the connections, uninstall **OSRS MCP** in Windows
Settings.

## Set up from source

You need a Java Development Kit (JDK) 17 or newer to run Gradle.

1. In this folder, start RuneLite with the plugin loaded:

   ```powershell
   .\gradlew.bat run
   ```

2. Log in. For a Jagex account, open the Jagex account panel in RuneLite's sidebar, choose **Add Jagex Account**, pick
   your character, then click **Play Now**.
3. In the plugin's settings, turn on **OSRS Wiki lookups** if you want answers to use wiki guides. It is off by default
   because it contacts a third-party server.
4. Open your bank once. The game only sends its contents while it is open, so the plugin remembers them from then on.
5. Connect your assistant. You only do this once.

   Claude Code:

   ```powershell
   claude mcp add --transport http --scope user osrs http://127.0.0.1:8787/mcp
   ```

   Claude Desktop: in **Settings > Developer**, choose **Edit Config** and add this next to the
   other settings, with the real path on your computer. Then quit Claude fully, from the system tray, and reopen it.

   ```json
   "mcpServers": {
     "osrs": {
       "command": "java",
       "args": ["C:\\path\\to\\osrs-mcp\\ClaudeDesktopBridge.java"]
     }
   }
   ```

   If you changed the plugin's port, add the server's URL as a second entry in `args`.

   Codex:

   ```powershell
   codex mcp add osrs --url http://127.0.0.1:8787/mcp
   ```

6. Start a new chat and ask away. RuneLite must be running.

The **OSRS MCP** button in RuneLite's sidebar shows whether the server is running and copies these commands for you.

## What the assistant can see

| Tool | What it returns |
| - | - |
| `get_player` | Name, account type, combat and total level, quest points, world, location, hitpoints, prayer |
| `get_skills` | Level, boost, XP and XP to the next level for every skill |
| `get_equipment` | Worn items and combined bonuses |
| `get_inventory` | Carried items and rune pouch |
| `get_owned_gear` | All gear you own, by slot, sorted by any combat stat |
| `search_storage` | Bank, seed vault and group storage, with values |
| `get_quests` | Quests and miniquests by state |
| `get_achievements` | Achievement Diary tiers and Combat Achievements |
| `get_slayer` | Task, kills left, points and streak |
| `get_grand_exchange_offers` | Your current offers |
| `get_item_prices` | Market price, high alchemy value and buy limit |
| `get_group` | Your ironman group's members |
| `get_group_progress` | Each member's levels, quest totals and diary tiers |
| `compare_group_quests` | Who has finished, started or not started each quest |
| `wiki_search`, `wiki_page` | OSRS Wiki guides, requirements, stats and drops |

`get_item_prices` and the wiki tools also work while you are logged out. So does `search_storage`, once you have logged in
since starting RuneLite.

## Ironman groups

Turn on **Group member lookups** in the plugin's settings. It is off by default because it sends your group members' names
to the official hiscores and the OSRS Wiki.

Levels come from the hiscores. Quests and diaries are only known for members who run the **WikiSync** plugin from
RuneLite's Plugin Hub and have logged in since installing it.

## Privacy and safety

- Read-only: no tool can click, type, chat or do anything in the game, and the only other
  players it can look up are members of your own ironman group.
- The server listens on `127.0.0.1` only and refuses requests from web pages. It has no password, so other programs
  running on your computer can read the same data.
- What a tool returns goes to the AI service you connected.
- Your password never reaches this plugin. You sign in through RuneLite and Jagex, and RuneLite stores the session
  encrypted on your computer.
- The Windows shortcut checks RuneLite's signature on its file list, every file's hash, and a fixed hash for the sign-in
  helper before starting.
- RuneLite's developer mode also loads any plugin placed in `.runelite\sideloaded-plugins`. Do not put files there that
  you do not trust.
- Plugin settings control bank sharing, wiki lookups, group lookups and the port.

## Limits

- Diaries are reported per tier, not per task, and there is no collection log or boss kill count.
- This is not on the RuneLite Plugin Hub, so it only loads in a client started as described above. The Hub does not
  accept plugins that [expose player information over HTTP](https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features),
  which is how this one works.

## Development

```powershell
.\gradlew.bat test
```

To try a client with a made-up account, without the game, run this and connect to `http://127.0.0.1:8799/mcp`:

```powershell
.\gradlew.bat demo
```

GitHub Actions builds the Windows installer on every push, then installs, runs and removes it on a clean machine. To publish
a release, set `version` in `build.gradle`, describe it in `CHANGELOG.md`, and push a matching tag, such as `v1.2.3`.

## License

BSD 2-Clause. See [LICENSE](LICENSE). Not affiliated with Jagex or RuneLite.

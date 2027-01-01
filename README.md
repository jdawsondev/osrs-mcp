# OSRS MCP

OSRS MCP is a RuneLite plugin. It lets Claude or Codex answer questions about **your** Old School RuneScape account.

You can ask questions such as:

- "What is the best melee setup I own for my Slayer task?"
- "Which quests can I do now, and which quest should I do first?"
- "What do I still need for Barrows gloves?"
- "What is the quickest path for our group to finish Song of the Elves?"
- "Which tasks do I still need for the hard Ardougne diary?"
- "Which Zulrah items are missing from my collection log?"
- "Which easy combat tasks can I do with the gear that I own?"
- "Make me a loadout for Vorkath from the gear that I own."

The plugin reads your data and can show a [loadout](#loadouts) in RuneLite. It cannot click, type, chat, or do anything in
the game.

## How it works

```mermaid
flowchart TB
    ai["<b>AI online service</b><br/>Claude or OpenAI"]
    subgraph pc["Your computer"]
        desktop["<b>Claude Desktop</b>"]
        other["<b>Claude Code</b> or <b>Codex</b>"]
        bridge["<b>Bridge</b><br/>small helper program"]
        subgraph rl["RuneLite"]
            plugin["<b>OSRS MCP plugin</b>"]
            game["<b>Your game data</b><br/>levels, gear, bank, quests"]
        end
    end
    web["<b>OSRS Wiki</b> and <b>hiscores</b>"]

    ai <-->|"questions, game data<br/>and answers"| desktop
    ai <--> other
    desktop <--> bridge
    bridge <--> plugin
    other <--> plugin
    plugin ---|"reads"| game
    plugin <-.->|"only if you turn it on"| web
```

When you ask a question, this occurs:

1. You type a question in Claude or Codex.
2. The AI decides which data it needs. For example, it can ask for your skills and your bank.
3. Claude or Codex sends the request to the plugin. The request stays on your computer.
4. The plugin reads the data from RuneLite and sends it back.
5. Claude or Codex sends that data to its online service. The AI uses the data to write your answer.

**MCP** (Model Context Protocol) is the standard that AI apps use to get data from other programs.

Claude Desktop cannot connect to the plugin directly. It uses a small helper program, the **bridge**, which passes messages
between the two. Claude Code and Codex connect directly.

## Common questions

**Can it play the game for me?**
No. The plugin has no function that controls the game.

**Can it see my password?**
No. You log in through RuneLite and Jagex. The plugin does not receive your password.

**Who can see my game data?**
The AI service that you use receives the data that it needs for each answer. Other programs on your computer can also read
the data from the plugin. Websites and other computers cannot.

**Must RuneLite be open?**
Yes. Start RuneLite with the **RuneLite with OSRS MCP** shortcut. Without it, Claude and Codex cannot read your account.

**Is it official?**
No. RuneLite and Jagex did not make or review this plugin.

## Install on Windows

Before you start, install [RuneLite](https://runelite.net) and open it one time. The setup program stops if RuneLite is not
installed.

1. Download **OSRS-MCP-Setup.exe** from the [latest release](https://github.com/jdawsondev/osrs-mcp/releases/latest).
2. Open the file. If Windows shows a warning, select **More info**, then **Run anyway**.
3. Select the apps that you use, then finish the setup.
4. Quit Claude or Codex fully, then open it again. For Claude Desktop, quit from the system tray.
5. Open **RuneLite with OSRS MCP** from your desktop.
6. Log in. For a Jagex account:
   1. Open the Jagex account panel in the RuneLite sidebar.
   2. Select **Add Jagex Account**.
   3. Select your character, then select **Play Now**.
7. Open the **OSRS MCP** settings in RuneLite. Turn on **OSRS Wiki lookups**.
8. If you play in an ironman group, also turn on **Group member lookups**.
9. Open your bank one time. The plugin can read your bank only after you open it.
10. Open your collection log one time and select **Search**. See [Collection log](#collection-log).
11. Start a new chat in Claude or Codex and ask a question.

Windows shows the warning because the installer does not have a code signature. To make sure that your download is correct,
compare its SHA-256 hash with the `.sha256` file in the release.

### About the shortcut

- Your usual RuneLite shortcut still works, but it does not load this plugin.
- The new shortcut uses the RuneLite that you already have. It does not download a second copy.
- After a RuneLite update, the shortcut can ask you to open the usual RuneLite one time. RuneLite then updates itself.
- On first use, the shortcut downloads one small file from RuneLite. This file is necessary to log in with a Jagex account.

### Update

When a new version is available, the shortcut shows a message with the release notes.

1. Read the notes, then select **Update now**.
2. If RuneLite with OSRS MCP is open, close it. Then select **Continue**.
3. Wait. The shortcut downloads the new version, checks the download, and installs it. Then RuneLite starts.
4. If Claude was open, quit it fully from the system tray, then open it again.

The update keeps your settings.

Versions 1.2.0 and older cannot do this. For those versions, download **OSRS-MCP-Setup.exe** from the
[latest release](https://github.com/jdawsondev/osrs-mcp/releases/latest). Quit Claude, close RuneLite, then run the file.

If you select **Not now**, RuneLite starts as usual. RuneLite installs its own updates separately.

### Reconnect or remove

- **To connect an app that you installed later:** open **Connect Claude and Codex** from the Start menu.
- **To remove:** uninstall **OSRS MCP** in Windows Settings. This also removes the connections to Claude and Codex.

## Loadouts

Ask for a loadout for an activity. For example: "Make me a loadout for Vorkath from the gear that I own."

1. The AI selects items that you own. It uses your levels and the OSRS Wiki to choose.
2. The loadout appears in the **OSRS MCP** sidebar.
3. Your bank shows only the items in the loadout. Worn gear is on the left and the inventory is on the right.
4. To change the loadout, tell the AI what you want. For example: "Use more prayer potions."

The icons at the top of the loadout:

- **Circular arrow:** filters the bank to the loadout again. Use it after you open another bank tab or setup.
- **Back arrow:** closes the loadout and shows the whole bank. To see the loadout again, select **Open loadout**.

The loadout is temporary. RuneLite forgets it when you close RuneLite or ask for a different loadout.

**To keep a loadout**, use the **Inventory Setups** plugin from the RuneLite Plugin Hub:

1. Select **Copy for Inventory Setups** in the OSRS MCP sidebar.
2. In the Inventory Setups sidebar, select the import button, then **Import setup..**
3. Paste the text and select **OK**.

Notes:

- A loadout contains only items that you own. The plugin refuses other items.
- Each loadout suggests a spellbook. Ancient and Lunar are possible only if you finished the quest that unlocks them.
- Items in your group storage count as items that you own. The AI tells you which items to take from there.
- Open your bank before you ask, so that the plugin knows what you have now.
- The bank view uses RuneLite's **Bank Tags** plugin. That plugin must be on.
- When you show a loadout, your open setup in Inventory Setups closes. It is not deleted.
- The AI can make mistakes. Examine the loadout before you go to a dangerous place.
- The AI does not calculate damage. For the highest damage, a plugin such as **Best Gear Setup** is more accurate.
- To stop this function, turn off **Show loadouts** in the plugin settings.

## Collection log

The plugin can always read your totals and your 12 latest items. The game sends the full list of your items only when you
search the log. To let the plugin read the list:

1. Open your collection log in the game.
2. Select **Search**. You do not have to type anything.
3. Wait a few seconds, then close the log.

Do this one time for each character. RuneLite remembers the list, and the plugin adds new items from your 12 latest items.
If some items are still not in the list, Claude tells you to select **Search** again.

The plugin ignores the collection logs of other players.

## Ironman groups

The plugin can compare the members of your ironman group. Turn on **Group member lookups** to use this function.

- Levels come from the official hiscores.
- Quests, diaries and combat tasks come from the OSRS Wiki. They are available only for members who use the **WikiSync** plugin.

Ask each member to install **WikiSync** from the RuneLite Plugin Hub and to log in one time. If a member does not do this,
Claude tells you that their quests are unknown.

## Privacy and safety

**What leaves your computer**

- The AI service that you use receives your questions and the game data for each answer.
- If you turn on **OSRS Wiki lookups**, the OSRS Wiki receives the searches and page names.
- If you turn on **Group member lookups**, the hiscores and the OSRS Wiki receive the names of your group members.

- When you open the shortcut, it asks GitHub for the latest versions and their release notes. It does not send game data.
- The shortcut downloads and installs an update only if you select **Update now**. It uses only files from this project's
  releases page, and it checks each download against the hash that GitHub gives.

The two lookup settings are off by default. You can also stop the plugin from sharing your bank.

**What protects you**

- The plugin accepts connections only from your own computer. It refuses requests from websites.
- The plugin can look up only the members of your own group, not other players.
- RuneLite encrypts your login session and keeps it on your computer.
- The shortcut makes sure that RuneLite's files are genuine before it starts them.
- Setup makes a copy of each settings file before it changes the file.

**What to be careful about**

- The connection has no password. Any program on your computer can read the same game data, or show a loadout.
- The shortcut starts RuneLite in developer mode. RuneLite requires this mode for a plugin that is not on the Plugin Hub.
- In developer mode, RuneLite loads all plugins in the `.runelite\sideloaded-plugins` folder. Do not put files there unless
  you trust them.
- Download OSRS MCP only from this project's releases page.

## What the AI can use

| Tool | Data |
| - | - |
| `get_player` | Name, account type, combat level, total level, quest points, spellbooks, world, location, hitpoints and prayer |
| `get_skills` | Level, boost, XP, and XP to the next level for each skill |
| `get_equipment` | Items that you wear, and their total bonuses |
| `get_inventory` | Items that you carry, and your rune pouch |
| `get_owned_gear` | All the gear that you own, by slot. It can be sorted by combat stat |
| `search_storage` | Items and values in your bank, seed vault and group storage |
| `get_quests` | Quests and miniquests that are finished, started or not started |
| `get_achievements` | Achievement Diary tiers and Combat Achievements |
| `get_diary_tasks` | Each Achievement Diary task that you did or did not do, by region and tier |
| `get_combat_tasks` | Each Combat Achievement task that you did or did not do, by tier, type and monster |
| `get_collection_log` | Collection log totals, latest items, and the items that you have or do not have on each page |
| `get_slayer` | Slayer task, kills left, points and streak |
| `get_grand_exchange_offers` | Your current Grand Exchange offers |
| `get_item_prices` | Market price, high alchemy value and buy limit |
| `get_group` | The members of your ironman group |
| `get_group_progress` | Levels, quest totals and diary tiers for each group member. For one member, also boss kills |
| `compare_group_quests` | Which group members finished, started or did not start each quest |
| `compare_group_diary_tasks` | Which group members did each Achievement Diary task in a region |
| `compare_group_combat_tasks` | Which group members did each Combat Achievement task |
| `wiki_search`, `wiki_page` | Guides, requirements, stats and drops from the OSRS Wiki |
| `show_loadout`, `clear_loadout` | Shows or removes a loadout in the sidebar and the bank view. Does not read more data |

Most tools need you to be logged in. The item price and wiki tools also work when you are logged out. `search_storage` works
after you log in one time in the same RuneLite session.

## Limits

- The plugin does not show the requirements of diary tasks. The AI reads them from the OSRS Wiki.
- The plugin shows a diary task or combat task as done or not done. It does not show partial progress, such as 15 of 25 kills.
- The plugin cannot read your full collection log until you [select Search](#collection-log) in the game.
- The plugin is not on the RuneLite Plugin Hub. The Hub does not accept plugins that
  [share player information over HTTP](https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features), and
  this plugin does that.

## Run it from the source code

Most people do not need this section. Use it if you want to change the code, or if you do not use Windows.

You need a Java Development Kit (JDK), version 17 or newer.

1. In this folder, start RuneLite with the plugin. On macOS or Linux, use `./gradlew run`.

   ```powershell
   .\gradlew.bat run
   ```

2. Do steps 6 to 10 of [Install on Windows](#install-on-windows).
3. Connect your AI app. You do this only one time.

   For Claude Code:

   ```powershell
   claude mcp add --transport http --scope user osrs http://127.0.0.1:8787/mcp
   ```

   For Codex:

   ```powershell
   codex mcp add osrs --url http://127.0.0.1:8787/mcp
   ```

   For Claude Desktop, open **Settings > Developer** and select **Edit Config**. Add the text below to the other settings.
   Use the correct path for your computer. Then quit Claude fully and open it again.

   ```json
   "mcpServers": {
     "osrs": {
       "command": "java",
       "args": ["C:\\path\\to\\osrs-mcp\\ClaudeDesktopBridge.java"]
     }
   }
   ```

   If you change the port in the plugin settings, use the new port in these addresses. For Claude Desktop, add the full
   address as a second item in `args`.

The **OSRS MCP** button in the RuneLite sidebar shows if the plugin is ready. It can also copy these commands.

### Test the code

```powershell
.\gradlew.bat test
```

You can also try an AI app with a made-up account. The game is not necessary. Run this command, then connect to
`http://127.0.0.1:8799/mcp`:

```powershell
.\gradlew.bat demo
```

### Check the code style

GitHub Actions also checks each change for mistakes, code style, compiler warnings and problems in the workflows. To do the
Java checks on your computer, run this command:

```powershell
.\gradlew.bat lint -PfailOnWarnings --warning-mode fail
```

The code style rules are in `config/checkstyle/checkstyle.xml`.

### Security scans

GitHub Actions scans each pull request and each change to `main`. It also scans the project one time each week:

- **CodeQL** examines the Java code and the workflows. Its results are in the **Security** tab on GitHub. Only people who
  can change this project can see them.
- **OSV-Scanner** looks for known security problems in the libraries that the installer includes. The scan fails if it finds
  one.

The scans do not include RuneLite's own libraries or the Java runtime. RuneLite updates its libraries. Each new installer
includes the Java 17 runtime that GitHub's setup step supplies.

**Dependabot** opens at most two pull requests each month: one to update the GitHub Actions and one to update Gson.

If you change an `installerLibs` version in `build.gradle`, update the list that OSV-Scanner reads:

```powershell
.\gradlew.bat dependencies --configuration installerLibs --write-locks
```

### Publish a release

GitHub Actions builds the Windows installer for each pull request and each change to `main`. It then installs, runs and removes the plugin on a clean
computer.

1. Set the version in `build.gradle`, `runelite-plugin.properties` and `OsrsMcpPlugin.java`.
2. Add a section for that version to `CHANGELOG.md`. This section becomes the release notes.
3. Push a tag that matches the version, such as `v1.2.3`.

GitHub publishes the release only if all the tests pass and the release adds no known vulnerability. To find this, GitHub
compares the included libraries with those of the previous release. If a vulnerability was already in the previous release,
GitHub shows a warning but does not stop the release.

If a vulnerability does not affect this project, add its ID and a reason to
[`osv-scanner.toml`](https://google.github.io/osv-scanner/configuration/).

## License

BSD 2-Clause. See [LICENSE](LICENSE). This project is not affiliated with Jagex or RuneLite.

The names of the diary tasks come from the [OSRS Wiki](https://oldschool.runescape.wiki). The places where the game records
them were compared with the [WikiSync](https://github.com/weirdgloop/WikiSync) and
[Quest Helper](https://github.com/Zoinkwiz/quest-helper) projects.

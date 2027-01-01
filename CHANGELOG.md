# Changelog

The section for each version becomes its release notes.

## 1.4.0

**New: diary tasks, combat tasks and collection log**

- Claude can now see each Achievement Diary task, and not only complete tiers. For example: "Which tasks do I still need for the hard Ardougne diary?"
- Claude can now see each Combat Achievement task and what it asks for. For example: "Which easy combat tasks can I do with the gear that I own?"
- Claude can compare the diary tasks and combat tasks of your ironman group. This uses **Group member lookups**.
- Claude can now read your collection log. For example: "Which Zulrah items are missing from my collection log?" First, open your collection log in the game one time and select **Search**.
- If some of a group member's data is missing, Claude still shows the rest of it.

**To update:** open **RuneLite with OSRS MCP** and select **Update now**. Then quit Claude from the system tray and open it again, so that it finds the new tools. From version 1.2.0 or older, quit Claude from the system tray, close RuneLite, then download and run **OSRS-MCP-Setup.exe** below. Your settings are kept.

## 1.3.2

- Group questions now work when the data of one member cannot be read. Before, one problem stopped the answer for the whole group.
- Claude now sees an error when it asks for a quest status or a storage place that does not exist. Before, it saw an empty answer and could tell you that you have nothing.
- A loadout with more than 40 extra items now gives a clear message. Before, some items were left out without a message.
- Very large amounts, such as billions of coins, are now counted correctly.

**To update:** open **RuneLite with OSRS MCP** and select **Update now**. From version 1.2.0 or older, quit Claude from the system tray, close RuneLite, then download and run **OSRS-MCP-Setup.exe** below. Your settings are kept.

## 1.3.1

- The OSRS MCP sidebar now shows the plugin's name and version at the top.
- Updated Gson, the library that the shortcut and setup use to read data, because the old version had a known security problem.
- GitHub now scans the code and the included libraries for security problems, and stops a release that adds a known one.

**To update:** open **RuneLite with OSRS MCP** and select **Update now**. From version 1.2.0 or older, quit Claude from the system tray, close RuneLite, then download and run **OSRS-MCP-Setup.exe** below. Your settings are kept.

## 1.3.0

**New: update with one click**

- When a new version is available, the shortcut shows what is new. Select **Update now** to install it, or **Not now** to play.
- The shortcut downloads the update from the releases page, checks it, installs it, and starts RuneLite again.
- It never updates without asking you.

**To update:** this time, quit Claude from the system tray, close RuneLite, then download and run **OSRS-MCP-Setup.exe** below. Your settings are kept. Later versions can update from the shortcut.

## 1.2.0

**New: loadouts**

- Ask for a loadout, such as "Make me a Vorkath setup from what I own." It appears in the OSRS MCP sidebar, and your bank shows only those items, in order.
- It uses only items that you own, and suggests a spellbook that you have unlocked.
- It is temporary. Use the back arrow to see your whole bank again. When you close RuneLite, the loadout is gone.
- To keep one, select **Copy for Inventory Setups** and paste it into that plugin's import box.
- It only changes what RuneLite shows. It cannot withdraw or wear items. You can turn it off with **Show loadouts** in the plugin settings.

**To update:** quit Claude from the system tray, close RuneLite, then download and run **OSRS-MCP-Setup.exe** below. Your settings are kept.

## 1.1.0

The first release. Ask Claude or Codex about your own Old School RuneScape account.

**What it does**

- Answers questions using your real levels, gear, bank, quests, diaries, Slayer task and Grand Exchange offers.
- Looks up guides, requirements and drops on the OSRS Wiki.
- Compares your ironman group's levels, quests and diaries, for questions like "What's the quickest path for our group to finish Song of the Elves?"
- Tells you when a new version is available.
- Only reads. It cannot click, type, chat or do anything in the game.

**Install**

1. Install [RuneLite](https://runelite.net) and open it once, if you have not already.
2. Download **OSRS-MCP-Setup.exe** below and run it.
3. Fully quit Claude (from the system tray) or Codex, and reopen it.
4. Start **RuneLite with OSRS MCP** from your desktop and log in.

Windows may warn about an unknown publisher, because the installer is not code-signed. Choose **More info > Run anyway**. Only download it from this page. The [README](https://github.com/jdawsondev/osrs-mcp#install-on-windows) covers the settings to turn on and how to uninstall.

This is an unofficial plugin that has not been reviewed by RuneLite or Jagex.

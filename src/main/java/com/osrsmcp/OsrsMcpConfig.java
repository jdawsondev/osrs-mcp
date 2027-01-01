package com.osrsmcp;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup(OsrsMcpConfig.GROUP)
public interface OsrsMcpConfig extends Config
{
	String GROUP = "osrsmcp";
	int DEFAULT_PORT = 8787;

	@Range(min = 1024, max = 65535)
	@ConfigItem(
		keyName = "port",
		name = "Port",
		description = "Local port the MCP server listens on. Re-add the server in Claude/Codex after changing it.",
		position = 1
	)
	default int port()
	{
		return DEFAULT_PORT;
	}

	@ConfigItem(
		keyName = "shareStorage",
		name = "Share bank and storage",
		description = "Let the assistant see your bank, seed vault and group storage",
		position = 2
	)
	default boolean shareStorage()
	{
		return true;
	}

	@ConfigItem(
		keyName = "wikiLookups",
		name = "OSRS Wiki lookups",
		description = "Let the assistant search and read the OSRS Wiki. Sends the search text to oldschool.runescape.wiki",
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		position = 3
	)
	default boolean wikiLookups()
	{
		return false;
	}

	@ConfigItem(
		keyName = "groupLookups",
		name = "Group member lookups",
		description = "Let the assistant look up your ironman group's levels, quests and diaries. Sends their names to the official hiscores and to sync.runescape.wiki",
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		position = 4
	)
	default boolean groupLookups()
	{
		return false;
	}

	@ConfigItem(
		keyName = "loadouts",
		name = "Show loadouts",
		description = "Let the assistant show a loadout in the sidebar and filter your bank to it. It cannot move or withdraw items",
		position = 5
	)
	default boolean loadouts()
	{
		return true;
	}
}

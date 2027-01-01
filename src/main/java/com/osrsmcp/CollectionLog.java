package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ToolException;
import com.osrsmcp.StorageCache.Snapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.StructComposition;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;

/**
 * The player's collection log. The totals and the latest items are always available, but the game sends the list of
 * obtained items only when the player selects Search in the log. That list is remembered per character, like the bank.
 */
class CollectionLog
{
	/** The game runs this script once for each obtained item, with the item and quantity as arguments. */
	private static final int ITEM_SCRIPT = 4100;

	private static final int TABS_ENUM = 2102;
	private static final int TAB_NAME = 682;
	private static final int TAB_PAGES_ENUM = 683;
	private static final int PAGE_NAME = 689;
	private static final int PAGE_ITEMS_ENUM = 690;
	/** Items that the log shows under a different id from the one in the page list. */
	private static final int REPLACED_ITEMS_ENUM = 3721;

	private static final int LATEST_ITEMS = 12;
	private static final String KEY = "collection_log";

	private final Client client;
	private final ItemManager itemManager;
	private final ConfigManager config;
	private final AccountTools account;

	/** What the game has sent so far, and the character and tick of the last item. */
	private final Map<Integer, Integer> receiving = new LinkedHashMap<>();
	private String receivingFor;
	private int lastReceived;

	CollectionLog(Client client, ItemManager itemManager, ConfigManager config, AccountTools account)
	{
		this.client = client;
		this.itemManager = itemManager;
		this.config = config;
		this.account = account;
	}

	List<McpTool> tools()
	{
		return List.of(account.tool("get_collection_log", "Collection log",
			"The player's collection log: totals, the latest items, and progress on each page. Give a page or an item to see "
				+ "exactly which items the player has and is missing. Drop rates are on the wiki.", this::read)
			.param("page", "string", "Only pages whose name contains this, such as 'Zulrah', or a whole tab, such as 'Raids'")
			.param("item", "string", "Only items whose name contains this"));
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		// The same script fills another player's log when it is read from the adventure log in their house.
		if (event.getScriptId() != ITEM_SCRIPT || client.getVarbitValue(VarbitID.COLLECTION_POH_HOST_BOOK_OPEN) == 1)
		{
			return;
		}
		String profile = config.getRSProfileKey();
		if (profile == null)
		{
			return;
		}
		if (!profile.equals(receivingFor))
		{
			receiving.clear();
			receivingFor = profile;
		}
		Object[] args = event.getScriptEvent().getArguments();
		if ((int) args[2] > 0)
		{
			receiving.put((int) args[1], (int) args[2]);
		}
		lastReceived = client.getTickCount();
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (!receiving.isEmpty() && client.getTickCount() > lastReceived + 2)
		{
			Snapshot before = saved(receivingFor);
			Map<Integer, Integer> items = new LinkedHashMap<>();
			if (before != null && before.items.size() > receiving.size())
			{
				items.putAll(before.items); // items never leave the log, so this list must be incomplete
			}
			items.putAll(receiving);
			save(receivingFor, new Snapshot(Instant.now(), items));
			receiving.clear();
		}
	}

	private Snapshot saved(String profile)
	{
		return StorageCache.parse(config.getConfiguration(OsrsMcpConfig.GROUP, profile, KEY));
	}

	private void save(String profile, Snapshot snapshot)
	{
		config.setConfiguration(OsrsMcpConfig.GROUP, profile, KEY, StorageCache.format(snapshot));
	}

	private JsonElement read(Args args) throws ToolException
	{
		account.requireLogin();
		String page = args.string("page", null);
		String item = args.string("item", null);

		JsonObject o = new JsonObject();
		int obtained = client.getVarpValue(VarPlayerID.COLLECTION_COUNT);
		o.addProperty("obtained", obtained);
		o.addProperty("total", client.getVarpValue(VarPlayerID.COLLECTION_COUNT_MAX));

		Map<Integer, Integer> latest = latest();
		JsonArray latestNames = new JsonArray();
		latest.keySet().forEach(id -> latestNames.add(name(id)));
		o.add("latest_items_newest_first", latestNames);

		Snapshot list = savedWith(latest);
		if (list == null && obtained == 0 && client.getVarpValue(VarPlayerID.COLLECTION_COUNT_MAX) > 0)
		{
			list = new Snapshot(Instant.now(), Map.of()); // Search sends nothing if the log is empty
		}
		if (list == null)
		{
			o.addProperty("item_list", "Not seen yet, so only the totals and latest items are known. Ask the player to open "
				+ "their collection log in the game and select Search once. RuneLite then remembers it.");
		}
		else
		{
			o.addProperty("item_list_as_of", list.seen.toString());
			if (list.items.size() < obtained)
			{
				o.addProperty("note", (obtained - list.items.size()) + " obtained items are newer than the saved list, so "
					+ "they are wrongly shown as missing. To fix this, ask the player to open their collection log in the game "
					+ "and select Search.");
			}
		}

		Map<Integer, Integer> have = list == null ? latest : list.items;
		JsonObject tabs = new JsonObject();
		boolean found = false;
		for (Map.Entry<String, Map<String, List<Integer>>> tab : pages().entrySet())
		{
			JsonObject shown = new JsonObject();
			for (Map.Entry<String, List<Integer>> p : tab.getValue().entrySet())
			{
				if (page != null && !contains(p.getKey(), page) && !tab.getKey().equalsIgnoreCase(page))
				{
					continue;
				}
				JsonElement described = page == null && item == null ? progress(p.getValue(), list)
					: items(p.getValue(), have, item, list != null);
				if (described != null)
				{
					shown.add(p.getKey(), described);
					found = true;
				}
			}
			if (shown.size() > 0)
			{
				tabs.add(tab.getKey(), shown);
			}
		}
		if (!found)
		{
			throw new ToolException("Nothing in the collection log matches that. Try part of the name, or leave out the page "
				+ "and item to see every page.");
		}
		o.add("pages", tabs);
		return o;
	}

	/** The latest items, newest first, each counted as one because the game does not give quantities here. */
	private Map<Integer, Integer> latest()
	{
		Map<Integer, Integer> latest = new LinkedHashMap<>();
		for (int i = 0; i < LATEST_ITEMS; i++)
		{
			int id = client.getVarpValue(VarPlayerID.COLLECTION_OVERVIEW_LAST_ITEM0 + 2 * i); // each is followed by its date
			if (id > 0)
			{
				latest.put(id, 1);
			}
		}
		return latest;
	}

	/** The saved list, after adding the latest items to it. Null if there is no saved list. */
	private Snapshot savedWith(Map<Integer, Integer> latest)
	{
		String profile = config.getRSProfileKey();
		Snapshot list = profile == null ? null : saved(profile);
		if (list != null && !list.items.keySet().containsAll(latest.keySet()))
		{
			latest.forEach(list.items::putIfAbsent);
			save(profile, list);
		}
		return list;
	}

	private static JsonElement progress(List<Integer> items, Snapshot list)
	{
		JsonObject o = new JsonObject();
		if (list != null)
		{
			o.addProperty("obtained", items.stream().filter(list.items::containsKey).count());
		}
		o.addProperty("total", items.size());
		return o;
	}

	/** The items of a page that match the filter, or null if there are none. */
	private JsonElement items(List<Integer> items, Map<Integer, Integer> have, String filter, boolean known)
	{
		JsonArray obtained = new JsonArray();
		JsonArray missing = new JsonArray();
		for (int id : items)
		{
			String name = name(id);
			if (filter != null && !contains(name, filter))
			{
				continue;
			}
			if (have.containsKey(id))
			{
				obtained.add(have.get(id) > 1 ? name + " x" + have.get(id) : name);
			}
			else
			{
				missing.add(name);
			}
		}
		if (obtained.size() == 0 && missing.size() == 0)
		{
			return null;
		}
		JsonObject o = new JsonObject();
		if (known || obtained.size() > 0)
		{
			o.add("obtained", obtained);
		}
		o.add(known ? "missing" : "obtained_or_missing_unknown", missing);
		return o;
	}

	/** Tab to page to items, from the game's own data, so that new pages appear without an update. */
	private Map<String, Map<String, List<Integer>>> pages()
	{
		EnumComposition replaced = client.getEnum(REPLACED_ITEMS_ENUM);
		Map<Integer, Integer> replacements = new LinkedHashMap<>();
		for (int id : replaced.getKeys())
		{
			replacements.put(id, replaced.getIntValue(id));
		}
		Map<String, Map<String, List<Integer>>> tabs = new LinkedHashMap<>();
		for (int tabId : client.getEnum(TABS_ENUM).getIntVals())
		{
			StructComposition tab = client.getStructComposition(tabId);
			Map<String, List<Integer>> pages = new LinkedHashMap<>();
			for (int pageId : client.getEnum(tab.getIntValue(TAB_PAGES_ENUM)).getIntVals())
			{
				StructComposition page = client.getStructComposition(pageId);
				List<Integer> items = new ArrayList<>();
				for (int id : client.getEnum(page.getIntValue(PAGE_ITEMS_ENUM)).getIntVals())
				{
					items.add(replacements.getOrDefault(id, id));
				}
				pages.put(page.getStringValue(PAGE_NAME), items);
			}
			tabs.put(tab.getStringValue(TAB_NAME), pages);
		}
		return tabs;
	}

	private String name(int id)
	{
		return itemManager.getItemComposition(id).getMembersName();
	}

	private static boolean contains(String text, String part)
	{
		return text.toLowerCase().contains(part.toLowerCase());
	}
}

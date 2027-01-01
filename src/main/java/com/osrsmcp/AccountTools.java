package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.osrsmcp.Loadout.Spellbook;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ToolException;
import com.osrsmcp.StorageCache.Snapshot;
import com.osrsmcp.StorageCache.Storage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import net.runelite.api.Client;
import net.runelite.api.EnumID;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Experience;
import net.runelite.api.GameState;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Player;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.clan.ClanID;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.DBTableID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.util.Text;
import net.runelite.http.api.item.ItemPrice;

/** Tools that read the player's own account. Nothing here can act in the game. */
class AccountTools
{
	private static final String[] ACCOUNT_TYPES = {
		"normal", "ironman", "ultimate ironman", "hardcore ironman",
		"group ironman", "hardcore group ironman", "unranked group ironman"
	};

	private static final String[] SLOTS = {
		"head", "cape", "amulet", "weapon", "body", "shield", "legs", "gloves", "boots", "ring", "ammo"
	};

	/** Stats gear can be sorted by, matching the keys written by {@link #stats}. */
	private static final String[] GEAR_STATS = {
		"stab_attack", "slash_attack", "crush_attack", "magic_attack", "ranged_attack",
		"stab_defence", "slash_defence", "crush_defence", "magic_defence", "ranged_defence",
		"melee_strength", "ranged_strength", "magic_damage_percent", "prayer"
	};

	private static final String[] QUEST_STATES = {"not_started", "in_progress", "finished"};

	/** Completion varbits per region, in the order of {@link DiaryTasks#TIERS}. */
	private static final Map<String, int[]> DIARIES = new LinkedHashMap<>();

	static
	{
		DIARIES.put("Ardougne", new int[]{VarbitID.ARDOUGNE_DIARY_EASY_COMPLETE, VarbitID.ARDOUGNE_DIARY_MEDIUM_COMPLETE, VarbitID.ARDOUGNE_DIARY_HARD_COMPLETE, VarbitID.ARDOUGNE_DIARY_ELITE_COMPLETE});
		DIARIES.put("Desert", new int[]{VarbitID.DESERT_DIARY_EASY_COMPLETE, VarbitID.DESERT_DIARY_MEDIUM_COMPLETE, VarbitID.DESERT_DIARY_HARD_COMPLETE, VarbitID.DESERT_DIARY_ELITE_COMPLETE});
		DIARIES.put("Falador", new int[]{VarbitID.FALADOR_DIARY_EASY_COMPLETE, VarbitID.FALADOR_DIARY_MEDIUM_COMPLETE, VarbitID.FALADOR_DIARY_HARD_COMPLETE, VarbitID.FALADOR_DIARY_ELITE_COMPLETE});
		DIARIES.put("Fremennik", new int[]{VarbitID.FREMENNIK_DIARY_EASY_COMPLETE, VarbitID.FREMENNIK_DIARY_MEDIUM_COMPLETE, VarbitID.FREMENNIK_DIARY_HARD_COMPLETE, VarbitID.FREMENNIK_DIARY_ELITE_COMPLETE});
		DIARIES.put("Kandarin", new int[]{VarbitID.KANDARIN_DIARY_EASY_COMPLETE, VarbitID.KANDARIN_DIARY_MEDIUM_COMPLETE, VarbitID.KANDARIN_DIARY_HARD_COMPLETE, VarbitID.KANDARIN_DIARY_ELITE_COMPLETE});
		// Karamja's first three tiers predate the shared diary system and only record the claimed reward.
		DIARIES.put("Karamja", new int[]{VarbitID.ATJUN_EASY_REWARD, VarbitID.ATJUN_MED_REWARD, VarbitID.ATJUN_HARD_REWARD, VarbitID.KARAMJA_DIARY_ELITE_COMPLETE});
		DIARIES.put("Kourend & Kebos", new int[]{VarbitID.KOUREND_DIARY_EASY_COMPLETE, VarbitID.KOUREND_DIARY_MEDIUM_COMPLETE, VarbitID.KOUREND_DIARY_HARD_COMPLETE, VarbitID.KOUREND_DIARY_ELITE_COMPLETE});
		DIARIES.put("Lumbridge & Draynor", new int[]{VarbitID.LUMBRIDGE_DIARY_EASY_COMPLETE, VarbitID.LUMBRIDGE_DIARY_MEDIUM_COMPLETE, VarbitID.LUMBRIDGE_DIARY_HARD_COMPLETE, VarbitID.LUMBRIDGE_DIARY_ELITE_COMPLETE});
		DIARIES.put("Morytania", new int[]{VarbitID.MORYTANIA_DIARY_EASY_COMPLETE, VarbitID.MORYTANIA_DIARY_MEDIUM_COMPLETE, VarbitID.MORYTANIA_DIARY_HARD_COMPLETE, VarbitID.MORYTANIA_DIARY_ELITE_COMPLETE});
		DIARIES.put("Varrock", new int[]{VarbitID.VARROCK_DIARY_EASY_COMPLETE, VarbitID.VARROCK_DIARY_MEDIUM_COMPLETE, VarbitID.VARROCK_DIARY_HARD_COMPLETE, VarbitID.VARROCK_DIARY_ELITE_COMPLETE});
		DIARIES.put("Western Provinces", new int[]{VarbitID.WESTERN_DIARY_EASY_COMPLETE, VarbitID.WESTERN_DIARY_MEDIUM_COMPLETE, VarbitID.WESTERN_DIARY_HARD_COMPLETE, VarbitID.WESTERN_DIARY_ELITE_COMPLETE});
		DIARIES.put("Wilderness", new int[]{VarbitID.WILDERNESS_DIARY_EASY_COMPLETE, VarbitID.WILDERNESS_DIARY_MEDIUM_COMPLETE, VarbitID.WILDERNESS_DIARY_HARD_COMPLETE, VarbitID.WILDERNESS_DIARY_ELITE_COMPLETE});
	}

	private final Client client;
	private final ClientThread clientThread;
	private final ItemManager itemManager;
	private final StorageCache storage;
	private final OsrsMcpConfig config;

	AccountTools(Client client, ClientThread clientThread, ItemManager itemManager, StorageCache storage,
		OsrsMcpConfig config)
	{
		this.client = client;
		this.clientThread = clientThread;
		this.itemManager = itemManager;
		this.storage = storage;
		this.config = config;
	}

	List<McpTool> tools()
	{
		List<McpTool> tools = new ArrayList<>(Arrays.asList(
			tool("get_player", "Player overview",
				"The player's name, account type (normal or a kind of ironman), combat level, total level, quest points, spellbook, "
					+ "world, location and current hitpoints, prayer and run energy. A good first call.", this::player),
			tool("get_skills", "Skill levels",
				"Real and boosted level, XP and XP to the next level for every skill.", this::skills),
			tool("get_equipment", "Worn equipment",
				"What the player is wearing, with each item's stats and the combined bonuses.", this::equipment),
			tool("get_inventory", "Inventory",
				"Items the player is carrying, including runes in a rune pouch.", this::inventory),
			tool("get_owned_gear", "Owned gear",
				"Equippable items the player owns (worn, carried and in storage) with combat stats. Use it to find "
					+ "their best available setup. Level and quest requirements are not included; check the wiki.",
				this::ownedGear)
				.param("slot", "string", "Only this equipment slot", SLOTS)
				.param("sort_by", "string", "Show the highest of this stat first", GEAR_STATS)
				.param("limit", "integer", "Items to return, 1-200 (default 40)"),
			tool("get_quests", "Quests",
				"Quests and miniquests with their state, and the totals for each state.", this::quests)
				.param("status", "string", "Only quests in this state", QUEST_STATES)
				.param("query", "string", "Only quests whose name contains this"),
			tool("get_achievements", "Diaries and combat achievements",
				"Completed Achievement Diary tiers by region, and Combat Achievement points and tiers.",
				this::achievements),
			tool("get_diary_tasks", "Diary tasks",
				"The individual Achievement Diary tasks that the player has or has not done, by region and tier. Use it to "
					+ "find what is left for a diary. Requirements are not included; read the wiki page '<Region> Diary' "
					+ "and compare them with the player's skills and quests.", this::diaryTasks)
				.param("region", "string", "Only this region", DiaryTasks.regions())
				.param("tier", "string", "Only this tier", DiaryTasks.TIERS)
				.param("status", "string", "Which tasks to list (default not_done)", "not_done", "done"),
			CombatTasks.withFilters(tool("get_combat_tasks", "Combat tasks",
				"The individual Combat Achievement tasks that the player has or has not done, with what each one asks for. "
					+ "Without a filter it gives totals by tier and monster. Partial progress, such as 15 of 25 kills, is not "
					+ "available. Strategies are on the wiki.", args ->
				{
					requireLogin();
					return CombatTasks.describe(client, args);
				}))
				.param("status", "string", "Which tasks to list (default not_done)", "not_done", "done"),
			tool("get_slayer", "Slayer",
				"Current Slayer task, kills remaining, points and task streak.", this::slayer),
			tool("get_grand_exchange_offers", "Grand Exchange offers",
				"The player's own Grand Exchange offers and their progress.", this::offers),
			tool("get_item_prices", "Item prices",
				"Current market prices and Grand Exchange buy limits for tradeable items matching a name.", this::prices)
				.param("query", "string", "Item name or part of it").require("query")));

		if (config.shareStorage())
		{
			tools.add(tool("search_storage", "Bank and storage",
				"Search the player's bank, seed vault and group storage, most valuable stacks first, with the total value. "
					+ "Contents are from the last time each was opened; the time is given.", this::searchStorage)
				.param("query", "string", "Only items whose name contains this")
				.param("location", "string", "Only this storage", Storage.keys())
				.param("offset", "integer", "Items to skip, for paging")
				.param("limit", "integer", "Items to return, 1-500 (default 100)"));
		}
		return tools;
	}

	/** Wraps a handler so that it runs on the client thread, the only place game state may be read. */
	McpTool tool(String name, String title, String description, McpTool.Handler handler)
	{
		return new McpTool(name, title, description, false, args -> onClientThread(() -> handler.call(args)));
	}

	private <T> T onClientThread(Callable<T> read) throws Exception
	{
		CompletableFuture<T> future = new CompletableFuture<>();
		clientThread.invokeLater(() ->
		{
			try
			{
				future.complete(read.call());
			}
			catch (Throwable t)
			{
				future.completeExceptionally(t);
			}
		});
		try
		{
			return future.get(10, TimeUnit.SECONDS);
		}
		catch (ExecutionException e)
		{
			if (e.getCause() instanceof ToolException)
			{
				throw (ToolException) e.getCause();
			}
			throw e;
		}
		catch (TimeoutException e)
		{
			throw new ToolException("RuneLite did not respond in time. It may be loading; try again.");
		}
	}

	/** The player's ironman group. Members are listed whether or not they are online. */
	GroupTools.Group group() throws Exception
	{
		return onClientThread(() ->
		{
			requireLogin();
			ClanSettings settings = client.getClanSettings(ClanID.GROUP_IRONMAN);
			if (settings == null)
			{
				throw new ToolException("The player is not in an ironman group, or the game has not sent it yet. "
					+ "If they are in one, try again in a few seconds.");
			}
			List<String> members = new ArrayList<>();
			settings.getMembers().forEach(m -> members.add(Text.toJagexName(m.getName())));
			return new GroupTools.Group(settings.getName(), Text.toJagexName(client.getLocalPlayer().getName()), members);
		});
	}

	/** The player's own progress, live from the game. */
	Progress progress() throws Exception
	{
		return onClientThread(() ->
		{
			requireLogin();
			Progress p = new Progress();
			p.source = "live from the game";
			p.level("Overall", client.getTotalLevel());
			trainableSkills().forEach(skill -> p.level(skill.getName(), client.getRealSkillLevel(skill)));
			p.quests = Progress.questMap();
			for (Quest quest : Quest.values())
			{
				QuestState state = quest.getState(client);
				p.quests.put(quest.getName(), state == QuestState.FINISHED ? Progress.FINISHED
					: state == QuestState.IN_PROGRESS ? Progress.IN_PROGRESS : Progress.NOT_STARTED);
			}
			p.diaries = diaries();
			p.diaryTasks = DiaryTasks.read(client);
			p.combatTasks = CombatTasks.done(client);
			return p;
		});
	}

	List<CombatTasks.Task> combatTasks() throws Exception
	{
		return onClientThread(() ->
		{
			requireLogin();
			return CombatTasks.read(client);
		});
	}

	/** Region to tier to whether it is complete. */
	private Map<String, Map<String, Boolean>> diaries()
	{
		Map<String, Map<String, Boolean>> diaries = new LinkedHashMap<>();
		DIARIES.forEach((region, varbits) ->
		{
			Map<String, Boolean> tiers = new LinkedHashMap<>();
			for (int i = 0; i < DiaryTasks.TIERS.length; i++)
			{
				tiers.put(DiaryTasks.TIERS[i], client.getVarbitValue(varbits[i]) >= 1);
			}
			diaries.put(region, tiers);
		});
		return diaries;
	}

	@SuppressWarnings("deprecation") // RuneLite still lists the total as a skill
	private static List<Skill> trainableSkills()
	{
		return Arrays.stream(Skill.values()).filter(s -> s != Skill.OVERALL).collect(Collectors.toList());
	}

	void requireLogin() throws ToolException
	{
		GameState state = client.getGameState();
		if ((state != GameState.LOGGED_IN && state != GameState.LOADING) || client.getLocalPlayer() == null)
		{
			throw new ToolException("The player is not logged in to the game. Ask them to log in, then try again.");
		}
	}

	private JsonElement player(Args args) throws ToolException
	{
		requireLogin();
		Player me = client.getLocalPlayer();
		JsonObject o = new JsonObject();
		o.addProperty("name", me.getName());
		int type = client.getVarbitValue(VarbitID.IRONMAN);
		o.addProperty("account_type", type >= 0 && type < ACCOUNT_TYPES.length ? ACCOUNT_TYPES[type] : "unknown");
		o.addProperty("combat_level", me.getCombatLevel());
		o.addProperty("total_level", client.getTotalLevel());
		o.addProperty("total_xp", client.getOverallExperience());
		o.addProperty("quest_points", client.getVarpValue(VarPlayerID.QP));
		Spellbook current = spellbook();
		o.addProperty("spellbook", current == null ? "unknown" : current.key());
		JsonArray unlocked = new JsonArray();
		for (Spellbook book : Spellbook.values())
		{
			if (isUnlocked(book))
			{
				unlocked.add(book.key());
			}
		}
		o.add("unlocked_spellbooks", unlocked);
		o.addProperty("world", client.getWorld());
		o.addProperty("members_world", client.getWorldType().contains(WorldType.MEMBERS));
		JsonArray worldTypes = new JsonArray();
		client.getWorldType().forEach(t -> worldTypes.add(t.name().toLowerCase()));
		o.add("world_types", worldTypes);
		o.addProperty("hitpoints", ratio(Skill.HITPOINTS));
		o.addProperty("prayer", ratio(Skill.PRAYER));
		o.addProperty("run_energy_percent", client.getEnergy() / 100);
		o.addProperty("weight_kg", client.getWeight());

		// In an instance this maps back to the real place it was copied from.
		WorldPoint at = WorldPoint.fromLocalInstance(client, me.getLocalLocation());
		if (at != null)
		{
			JsonObject location = new JsonObject();
			location.addProperty("x", at.getX());
			location.addProperty("y", at.getY());
			location.addProperty("plane", at.getPlane());
			location.addProperty("region_id", at.getRegionID());
			o.add("location", location);
		}
		return o;
	}

	/** The spellbook in use, or null if the game reports one that is not known here. */
	Spellbook spellbook()
	{
		int book = client.getVarbitValue(VarbitID.SPELLBOOK);
		return book >= 0 && book < Spellbook.values().length ? Spellbook.values()[book] : null;
	}

	boolean isUnlocked(Spellbook book)
	{
		return book.quest == null || book.quest.getState(client) == QuestState.FINISHED;
	}

	private String ratio(Skill skill)
	{
		return client.getBoostedSkillLevel(skill) + "/" + client.getRealSkillLevel(skill);
	}

	private JsonElement skills(Args args) throws ToolException
	{
		requireLogin();
		JsonObject o = new JsonObject();
		for (Skill skill : trainableSkills())
		{
			int level = client.getRealSkillLevel(skill);
			int xp = client.getSkillExperience(skill);
			JsonObject s = new JsonObject();
			s.addProperty("level", level);
			if (client.getBoostedSkillLevel(skill) != level)
			{
				s.addProperty("boosted", client.getBoostedSkillLevel(skill));
			}
			s.addProperty("xp", xp);
			if (level < Experience.MAX_REAL_LEVEL)
			{
				s.addProperty("xp_to_next_level", Experience.getXpForLevel(level + 1) - xp);
			}
			o.add(skill.getName(), s);
		}
		return o;
	}

	private JsonElement equipment(Args args) throws ToolException
	{
		requireLogin();
		JsonObject worn = new JsonObject();
		Map<String, Double> totals = new LinkedHashMap<>();
		ItemContainer container = client.getItemContainer(InventoryID.WORN);
		for (EquipmentInventorySlot slot : EquipmentInventorySlot.values())
		{
			Item item = container == null ? null : container.getItem(slot.getSlotIdx());
			if (item == null || item.getId() <= 0)
			{
				continue;
			}
			JsonObject o = describe(item.getId(), item.getQuantity());
			ItemEquipmentStats equipment = equipmentStats(item.getId());
			if (equipment != null)
			{
				Map<String, Double> stats = stats(equipment);
				o.add("stats", toJson(stats));
				stats.forEach((k, v) -> totals.merge(k, v, Double::sum));
			}
			worn.add(slot.name().toLowerCase(), o);
		}
		JsonObject o = new JsonObject();
		o.add("worn", worn);
		o.add("total_bonuses", toJson(totals));
		return o;
	}

	private JsonElement inventory(Args args) throws ToolException
	{
		requireLogin();
		JsonArray items = new JsonArray();
		int used = 0;
		ItemContainer container = client.getItemContainer(InventoryID.INV);
		if (container != null)
		{
			Map<Integer, Integer> counts = new LinkedHashMap<>();
			for (Item item : container.getItems())
			{
				if (item.getId() > 0)
				{
					used++;
					counts.merge(item.getId(), item.getQuantity(), Integer::sum);
				}
			}
			counts.forEach((id, qty) -> items.add(describe(id, qty)));
		}
		JsonObject o = new JsonObject();
		o.addProperty("free_slots", Loadout.INVENTORY_SIZE - used);
		o.add("items", items);

		JsonArray pouch = new JsonArray();
		runePouch().forEach((id, qty) -> pouch.add(describe(id, qty)));
		if (pouch.size() > 0)
		{
			o.add("rune_pouch", pouch);
		}
		return o;
	}

	private Map<Integer, Integer> runePouch()
	{
		int[] types = {VarbitID.RUNE_POUCH_TYPE_1, VarbitID.RUNE_POUCH_TYPE_2, VarbitID.RUNE_POUCH_TYPE_3,
			VarbitID.RUNE_POUCH_TYPE_4, VarbitID.RUNE_POUCH_TYPE_5, VarbitID.RUNE_POUCH_TYPE_6};
		int[] amounts = {VarbitID.RUNE_POUCH_QUANTITY_1, VarbitID.RUNE_POUCH_QUANTITY_2, VarbitID.RUNE_POUCH_QUANTITY_3,
			VarbitID.RUNE_POUCH_QUANTITY_4, VarbitID.RUNE_POUCH_QUANTITY_5, VarbitID.RUNE_POUCH_QUANTITY_6};
		Map<Integer, Integer> runes = new LinkedHashMap<>();
		for (int i = 0; i < types.length; i++)
		{
			int type = client.getVarbitValue(types[i]);
			int amount = client.getVarbitValue(amounts[i]);
			if (type > 0 && amount > 0)
			{
				runes.merge(client.getEnum(EnumID.RUNEPOUCH_RUNE).getIntValue(type), amount, Integer::sum);
			}
		}
		return runes;
	}

	/**
	 * How many of each item the player can use: first worn, then carried, then in the bank, then in group storage.
	 * Leaves out storage if the player does not share it. Totals can be more than one stack, and so more than an int, can hold.
	 */
	Map<Integer, Long> ownedItems(boolean groupStorage)
	{
		Map<Integer, Long> owned = new LinkedHashMap<>();
		for (int container : new int[]{InventoryID.WORN, InventoryID.INV})
		{
			ItemContainer items = client.getItemContainer(container);
			if (items != null)
			{
				for (Item item : items.getItems())
				{
					if (item.getId() > 0)
					{
						owned.merge(itemManager.canonicalize(item.getId()), (long) item.getQuantity(), Long::sum);
					}
				}
			}
		}
		runePouch().forEach((id, qty) -> owned.merge(id, (long) qty, Long::sum));
		if (config.shareStorage())
		{
			for (Storage s : groupStorage ? new Storage[]{Storage.BANK, Storage.GROUP_STORAGE} : new Storage[]{Storage.BANK})
			{
				Snapshot snapshot = storage.get(s);
				if (snapshot != null)
				{
					snapshot.items.forEach((id, qty) ->
					{
						if (!isPlaceholder(id))
						{
							owned.merge(itemManager.canonicalize(id), (long) qty, Long::sum);
						}
					});
				}
			}
		}
		return owned;
	}

	boolean isBankUnknown()
	{
		return !config.shareStorage() || storage.get(Storage.BANK) == null;
	}

	private JsonElement ownedGear(Args args) throws ToolException
	{
		requireLogin();
		String slotName = args.choice("slot", SLOTS);
		String sortBy = args.choice("sort_by", GEAR_STATS);

		// Item id to the places it is kept.
		Map<Integer, List<String>> owned = new LinkedHashMap<>();
		addOwned(owned, client.getItemContainer(InventoryID.WORN), "worn");
		addOwned(owned, client.getItemContainer(InventoryID.INV), "inventory");
		JsonArray notes = new JsonArray();
		if (config.shareStorage())
		{
			for (Storage s : new Storage[]{Storage.BANK, Storage.GROUP_STORAGE})
			{
				Snapshot snapshot = storage.get(s);
				if (snapshot != null)
				{
					snapshot.items.keySet().forEach(id -> addOwned(owned, id, s.label));
				}
				else if (s == Storage.BANK)
				{
					notes.add("The bank has not been opened since the plugin was installed, so banked gear is missing. "
						+ "Ask the player to open their bank.");
				}
			}
		}
		else
		{
			notes.add("The player has turned off sharing their bank, so banked gear is missing.");
		}

		class Gear
		{
			final JsonObject json;
			final double sort;

			Gear(JsonObject json, double sort)
			{
				this.json = json;
				this.sort = sort;
			}
		}
		List<Gear> gear = new ArrayList<>();
		owned.forEach((id, places) ->
		{
			ItemEquipmentStats equipment = equipmentStats(id);
			if (equipment == null)
			{
				return;
			}
			String slot = slotName(equipment.getSlot());
			if (slotName != null && !slotName.equals(slot))
			{
				return;
			}
			Map<String, Double> stats = stats(equipment);
			JsonObject o = new JsonObject();
			o.addProperty("id", id);
			o.addProperty("name", itemManager.getItemComposition(id).getMembersName());
			o.addProperty("slot", slot);
			o.addProperty("location", String.join(", ", places));
			o.add("stats", toJson(stats));
			gear.add(new Gear(o, sortBy == null ? 0 : stats.getOrDefault(sortBy, 0d)));
		});
		if (sortBy != null)
		{
			gear.sort(Comparator.comparingDouble((Gear g) -> g.sort).reversed());
		}

		JsonArray items = new JsonArray();
		gear.stream().limit(args.integer("limit", 40, 1, 200)).forEach(g -> items.add(g.json));
		JsonObject o = new JsonObject();
		o.addProperty("matching_items", gear.size());
		o.add("items", items);
		if (notes.size() > 0)
		{
			o.add("notes", notes);
		}
		return o;
	}

	private void addOwned(Map<Integer, List<String>> owned, ItemContainer container, String place)
	{
		if (container != null)
		{
			for (Item item : container.getItems())
			{
				if (item.getId() > 0)
				{
					addOwned(owned, item.getId(), place);
				}
			}
		}
	}

	private void addOwned(Map<Integer, List<String>> owned, int id, String place)
	{
		if (isPlaceholder(id))
		{
			return;
		}
		List<String> places = owned.computeIfAbsent(itemManager.canonicalize(id), k -> new ArrayList<>());
		if (!places.contains(place))
		{
			places.add(place);
		}
	}

	private JsonElement quests(Args args) throws ToolException
	{
		requireLogin();
		String status = args.choice("status", QUEST_STATES);
		String query = args.string("query", "").toLowerCase();
		Map<QuestState, Integer> totals = new LinkedHashMap<>();
		for (QuestState state : QuestState.values())
		{
			totals.put(state, 0);
		}
		JsonObject byState = new JsonObject();
		for (Quest quest : Quest.values())
		{
			QuestState state = quest.getState(client);
			totals.merge(state, 1, Integer::sum);
			String key = state.name().toLowerCase();
			if ((status == null || status.equals(key)) && quest.getName().toLowerCase().contains(query))
			{
				if (!byState.has(key))
				{
					byState.add(key, new JsonArray());
				}
				byState.getAsJsonArray(key).add(quest.getName());
			}
		}
		JsonObject counts = new JsonObject();
		totals.forEach((state, n) -> counts.addProperty(state.name().toLowerCase(), n));
		JsonObject o = new JsonObject();
		o.addProperty("quest_points", client.getVarpValue(VarPlayerID.QP));
		o.add("totals_including_miniquests", counts);
		o.add("quests", byState);
		return o;
	}

	private JsonElement achievements(Args args) throws ToolException
	{
		requireLogin();
		JsonObject diaries = new JsonObject();
		diaries().forEach((region, tiers) ->
		{
			JsonObject o = new JsonObject();
			tiers.forEach(o::addProperty);
			diaries.add(region, o);
		});

		String[] caTiers = {"easy", "medium", "hard", "elite", "master", "grandmaster"};
		int[] caStatus = {VarbitID.CA_TIER_STATUS_EASY, VarbitID.CA_TIER_STATUS_MEDIUM, VarbitID.CA_TIER_STATUS_HARD,
			VarbitID.CA_TIER_STATUS_ELITE, VarbitID.CA_TIER_STATUS_MASTER, VarbitID.CA_TIER_STATUS_GRANDMASTER};
		int[] caNeeded = {VarbitID.CA_THRESHOLD_EASY, VarbitID.CA_THRESHOLD_MEDIUM, VarbitID.CA_THRESHOLD_HARD,
			VarbitID.CA_THRESHOLD_ELITE, VarbitID.CA_THRESHOLD_MASTER, VarbitID.CA_THRESHOLD_GRANDMASTER};
		int[] caDone = {VarbitID.CA_TOTAL_TASKS_COMPLETED_EASY, VarbitID.CA_TOTAL_TASKS_COMPLETED_MEDIUM,
			VarbitID.CA_TOTAL_TASKS_COMPLETED_HARD, VarbitID.CA_TOTAL_TASKS_COMPLETED_ELITE,
			VarbitID.CA_TOTAL_TASKS_COMPLETED_MASTER, VarbitID.CA_TOTAL_TASKS_COMPLETED_GRANDMASTER};
		JsonObject combat = new JsonObject();
		combat.addProperty("points", client.getVarbitValue(VarbitID.CA_POINTS));
		for (int i = 0; i < caTiers.length; i++)
		{
			JsonObject o = new JsonObject();
			o.addProperty("complete", client.getVarbitValue(caStatus[i]) == 2);
			o.addProperty("points_needed", client.getVarbitValue(caNeeded[i]));
			o.addProperty("tasks_done", client.getVarbitValue(caDone[i]));
			combat.add(caTiers[i], o);
		}

		JsonObject o = new JsonObject();
		o.add("achievement_diaries", diaries);
		o.addProperty("diary_note", "Karamja easy, medium and hard only count once the reward has been claimed.");
		o.add("combat_achievements", combat);
		return o;
	}

	private JsonElement diaryTasks(Args args) throws ToolException
	{
		requireLogin();
		String region = args.choice("region", DiaryTasks.regions());
		String tier = args.choice("tier", DiaryTasks.TIERS);
		boolean wanted = "done".equals(args.choice("status", "not_done", "done"));
		JsonObject regions = new JsonObject();
		DiaryTasks.ALL.forEach((r, tiers) ->
		{
			if (region != null && !region.equals(r))
			{
				return;
			}
			JsonObject byTier = new JsonObject();
			tiers.forEach((t, tasks) ->
			{
				if (tier != null && !tier.equals(t))
				{
					return;
				}
				JsonArray listed = new JsonArray();
				tasks.stream().filter(task -> task.isDone(client) == wanted).forEach(task -> listed.add(task.name));
				JsonObject o = new JsonObject();
				o.addProperty("tasks_done", wanted ? listed.size() : tasks.size() - listed.size());
				o.addProperty("tasks_total", tasks.size());
				o.add(wanted ? "done" : "not_done", listed);
				byTier.add(t, o);
			});
			regions.add(r, byTier);
		});
		return regions;
	}

	private JsonElement slayer(Args args) throws ToolException
	{
		requireLogin();
		JsonObject o = new JsonObject();
		int remaining = client.getVarpValue(VarPlayerID.SLAYER_COUNT);
		if (remaining > 0)
		{
			JsonObject task = new JsonObject();
			String name = slayerTaskName();
			task.addProperty("monster", name == null ? "unknown" : name);
			task.addProperty("remaining", remaining);
			task.addProperty("assigned", client.getVarpValue(VarPlayerID.SLAYER_COUNT_ORIGINAL));
			int area = client.getVarpValue(VarPlayerID.SLAYER_AREA);
			if (area > 0)
			{
				List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerArea.ID, DBTableID.SlayerArea.COL_AREA_ID, 0, area);
				if (!rows.isEmpty())
				{
					task.addProperty("required_location", (String) client.getDBTableField(
						rows.get(0), DBTableID.SlayerArea.COL_AREA_NAME_IN_HELPER, 0)[0]);
				}
			}
			o.add("task", task);
		}
		else
		{
			o.addProperty("task", "none");
		}
		o.addProperty("points", client.getVarbitValue(VarbitID.SLAYER_POINTS));
		o.addProperty("streak", client.getVarbitValue(VarbitID.SLAYER_TASKS_COMPLETED));
		o.addProperty("wilderness_streak", client.getVarbitValue(VarbitID.SLAYER_WILDERNESS_TASKS_COMPLETED));
		return o;
	}

	/** Same lookup as RuneLite's own Slayer plugin. */
	private String slayerTaskName()
	{
		int taskId = client.getVarpValue(VarPlayerID.SLAYER_TARGET);
		int row;
		if (taskId == 98) // boss task: the boss itself is stored separately
		{
			List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerTaskSublist.ID,
				DBTableID.SlayerTaskSublist.COL_TASK_SUBTABLE_ID, 0, client.getVarbitValue(VarbitID.SLAYER_TARGET_BOSSID));
			if (rows.isEmpty())
			{
				return null;
			}
			row = (Integer) client.getDBTableField(rows.get(0), DBTableID.SlayerTaskSublist.COL_TASK, 0)[0];
		}
		else
		{
			List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerTask.ID, DBTableID.SlayerTask.COL_ID, 0, taskId);
			if (rows.isEmpty())
			{
				return null;
			}
			row = rows.get(0);
		}
		return (String) client.getDBTableField(row, DBTableID.SlayerTask.COL_NAME_UPPERCASE, 0)[0];
	}

	private JsonElement offers(Args args) throws ToolException
	{
		requireLogin();
		JsonArray offers = new JsonArray();
		GrandExchangeOffer[] slots = client.getGrandExchangeOffers();
		for (int i = 0; slots != null && i < slots.length; i++)
		{
			GrandExchangeOffer offer = slots[i];
			if (offer == null || offer.getState() == GrandExchangeOfferState.EMPTY)
			{
				continue;
			}
			JsonObject o = new JsonObject();
			o.addProperty("slot", i + 1);
			o.addProperty("state", offer.getState().name().toLowerCase());
			o.addProperty("item", itemManager.getItemComposition(offer.getItemId()).getMembersName());
			o.addProperty("price_each", offer.getPrice());
			o.addProperty("quantity", offer.getTotalQuantity());
			o.addProperty("traded_so_far", offer.getQuantitySold());
			o.addProperty("coins_exchanged", offer.getSpent());
			o.addProperty("market_price_each", itemManager.getItemPrice(offer.getItemId()));
			offers.add(o);
		}
		JsonObject o = new JsonObject();
		o.add("offers", offers);
		return o;
	}

	private JsonElement prices(Args args) throws ToolException
	{
		String query = args.requiredString("query");
		List<ItemPrice> matches = new ArrayList<>(itemManager.search(query));
		// Exact name first, then the shortest names, which are the closest matches.
		matches.sort(Comparator.comparing((ItemPrice p) -> !p.getName().equalsIgnoreCase(query))
			.thenComparing(p -> p.getName().length()));
		JsonArray items = new JsonArray();
		matches.stream().limit(15).forEach(p ->
		{
			JsonObject o = new JsonObject();
			o.addProperty("id", p.getId());
			o.addProperty("name", p.getName());
			o.addProperty("price", itemManager.getWikiPrice(p));
			o.addProperty("high_alch", itemManager.getItemComposition(p.getId()).getHaPrice());
			ItemStats stats = itemManager.getItemStats(p.getId());
			if (stats != null && stats.getGeLimit() > 0)
			{
				o.addProperty("ge_buy_limit", stats.getGeLimit());
			}
			items.add(o);
		});
		JsonObject o = new JsonObject();
		o.addProperty("matches", matches.size());
		o.add("items", items);
		return o;
	}

	private JsonElement searchStorage(Args args) throws ToolException
	{
		if (!config.shareStorage())
		{
			throw new ToolException("The player has turned off sharing their bank and storage.");
		}
		if (!storage.isCharacterKnown())
		{
			throw new ToolException("No character has logged in since RuneLite started, so their saved bank and storage "
				+ "are not loaded yet. Ask the player to log in, then try again. They only need to open their bank if "
				+ "they never have with this plugin.");
		}
		String query = args.string("query", "").toLowerCase();
		String only = args.choice("location", Storage.keys());
		int offset = args.integer("offset", 0, 0, Integer.MAX_VALUE);
		int limit = args.integer("limit", 100, 1, 500);

		JsonObject result = new JsonObject();
		for (Storage s : Storage.values())
		{
			if (only != null && !only.equals(s.key()))
			{
				continue;
			}
			Snapshot snapshot = storage.get(s);
			if (snapshot == null)
			{
				if (only != null || s == Storage.BANK)
				{
					result.addProperty(s.key(), "Not seen yet. Ask the player to log in and open their "
						+ s.label + " once.");
				}
				continue;
			}

			long total = 0;
			List<JsonObject> matches = new ArrayList<>();
			for (Map.Entry<Integer, Integer> e : snapshot.items.entrySet())
			{
				if (isPlaceholder(e.getKey()))
				{
					continue;
				}
				JsonObject item = describe(e.getKey(), e.getValue());
				total += item.get("value").getAsLong();
				if (item.get("name").getAsString().toLowerCase().contains(query))
				{
					matches.add(item);
				}
			}
			matches.sort(Comparator.comparingLong((JsonObject i) -> i.get("value").getAsLong()).reversed());

			JsonArray items = new JsonArray();
			matches.stream().skip(offset).limit(limit).forEach(items::add);
			JsonObject o = new JsonObject();
			o.addProperty("as_of", snapshot.seen.toString());
			o.addProperty("total_value", total);
			o.addProperty("matching_stacks", matches.size());
			o.add("items", items);
			result.add(s.key(), o);
		}
		return result;
	}

	private JsonObject describe(int id, int quantity)
	{
		ItemComposition item = itemManager.getItemComposition(id);
		JsonObject o = new JsonObject();
		o.addProperty("id", id);
		o.addProperty("name", item.getMembersName());
		o.addProperty("quantity", quantity);
		if (item.getNote() != -1)
		{
			o.addProperty("noted", true);
		}
		o.addProperty("value", itemManager.getItemPrice(id) * quantity);
		return o;
	}

	private boolean isPlaceholder(int id)
	{
		return itemManager.getItemComposition(id).getPlaceholderTemplateId() != -1;
	}

	ItemEquipmentStats equipmentStats(int id)
	{
		ItemStats stats = itemManager.getItemStats(id);
		return stats == null || !stats.isEquipable() ? null : stats.getEquipment();
	}

	private static String slotName(int slotIdx)
	{
		for (EquipmentInventorySlot slot : EquipmentInventorySlot.values())
		{
			if (slot.getSlotIdx() == slotIdx)
			{
				return slot.name().toLowerCase();
			}
		}
		return "unknown";
	}

	/** Non-zero combat bonuses. Attack speed is left to the wiki, since it does not add up across items. */
	private static Map<String, Double> stats(ItemEquipmentStats e)
	{
		double[] values = {
			e.getAstab(), e.getAslash(), e.getAcrush(), e.getAmagic(), e.getArange(),
			e.getDstab(), e.getDslash(), e.getDcrush(), e.getDmagic(), e.getDrange(),
			e.getStr(), e.getRstr(), e.getMdmg(), e.getPrayer()
		};
		Map<String, Double> stats = new LinkedHashMap<>();
		for (int i = 0; i < values.length; i++)
		{
			if (values[i] != 0)
			{
				stats.put(GEAR_STATS[i], values[i]);
			}
		}
		return stats;
	}

	private static JsonObject toJson(Map<String, Double> stats)
	{
		JsonObject o = new JsonObject();
		stats.forEach((k, v) ->
		{
			double rounded = Math.round(v * 10) / 10d;
			if (rounded == Math.rint(rounded))
			{
				o.addProperty(k, (long) rounded);
			}
			else
			{
				o.addProperty(k, rounded);
			}
		});
		return o;
	}
}

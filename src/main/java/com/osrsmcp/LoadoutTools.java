package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.osrsmcp.Loadout.Slot;
import com.osrsmcp.Loadout.Spellbook;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ItemRequest;
import com.osrsmcp.McpTool.ToolException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ItemComposition;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemManager;

/** Turns a list of item names into a loadout that RuneLite can show. Changes the display only. */
class LoadoutTools
{
	interface Display
	{
		/**
		 * Replaces the loadout that is shown, or removes it if given null. Runs on the client thread.
		 *
		 * @return what the player should know about the bank view
		 */
		String show(Loadout loadout);
	}

	/** Doses and charges, such as the "(4)" in "Prayer potion(4)". */
	private static final Pattern DOSES = Pattern.compile("^(.*?) ?\\((\\d+)\\)$");
	private static final int MAX_EXTRAS = 40;
	private static final String[] SPELLBOOKS = {"standard", "ancient", "lunar", "arceuus"};

	private final AccountTools account;
	private final ItemManager itemManager;
	private final Display display;

	LoadoutTools(AccountTools account, ItemManager itemManager, Display display)
	{
		this.account = account;
		this.itemManager = itemManager;
		this.display = display;
	}

	List<McpTool> tools()
	{
		return Arrays.asList(
			account.tool("show_loadout", "Show a loadout",
				"Shows a loadout in the RuneLite sidebar and filters the player's bank to it, for when they ask for a setup "
					+ "for an activity. First check their owned gear, supplies and levels, and the activity's wiki strategy page. "
					+ "Use only items they own, in quantities they have: anything else is refused, so pick the best owned "
					+ "alternative, and do not recommend items they lack unless they ask. "
					+ "Replaces the loadout that is shown, so to change one, send all of it again. It is temporary: the player can "
					+ "keep it with the sidebar's 'Copy for Inventory Setups' button. It cannot withdraw or equip anything.",
				this::show)
				.changesDisplay()
				.param("name", "string", "Short name, such as 'Vorkath ranged'").require("name")
				.itemList("equipment", "Exact names of items to wear; slots are worked out from the item", false)
				.itemList("inventory", "Items to carry, in slot order, with exact names including doses, such as "
					+ "'Prayer potion(4)'. Items that do not stack take one slot each", true)
				.itemList("rune_pouch", "Up to 4 runes to put in the rune pouch. List the pouch itself in inventory", true)
				.itemList("extras", "Other items to keep visible in the bank, such as swaps and refills", false)
				.param("spellbook", "string", "The best spellbook for the activity that the player has unlocked (see get_player), "
					+ "for its combat, support or teleport spells. Say why in notes, and include the runes it needs if they own "
					+ "them. If magic adds nothing, use their current spellbook", SPELLBOOKS).require("spellbook")
				.param("notes", "string", "Short advice to show with it, such as prayers and when to switch gear"),
			account.tool("clear_loadout", "Remove the loadout",
				"Removes the loadout shown by show_loadout and returns the bank to normal.", args ->
				{
					display.show(null);
					JsonObject o = new JsonObject();
					o.addProperty("cleared", true);
					return o;
				}).changesDisplay());
	}

	private JsonElement show(Args args) throws ToolException
	{
		account.requireLogin();
		String bookName = args.requiredString("spellbook");
		Spellbook spellbook = Arrays.stream(Spellbook.values()).filter(b -> b.label.equalsIgnoreCase(bookName)).findFirst().orElse(null);
		if (spellbook == null)
		{
			throw new ToolException("Unknown spellbook '" + bookName + "'. Use one of: " + String.join(", ", SPELLBOOKS));
		}
		if (!account.isUnlocked(spellbook))
		{
			throw new ToolException("The player has not unlocked the " + spellbook.label + " spellbook, which needs "
				+ spellbook.quest.getName() + ". Choose another spellbook.");
		}
		Loadout loadout = new Loadout(clean(args.requiredString("name"), 50), clean(args.string("notes", ""), 1000), spellbook);
		Map<Integer, Long> owned = account.ownedItems(true);
		Map<Integer, Long> needed = new LinkedHashMap<>();
		Map<Integer, String> names = new LinkedHashMap<>();
		List<String> problems = new ArrayList<>();

		for (ItemRequest request : args.items("equipment"))
		{
			Slot item = find(request, owned, problems);
			if (item == null)
			{
				continue;
			}
			ItemEquipmentStats stats = account.equipmentStats(item.id);
			if (stats == null || stats.getSlot() < 0 || stats.getSlot() >= Loadout.EQUIPMENT_SIZE)
			{
				throw new ToolException(item.name + " cannot be worn. Put it in inventory instead.");
			}
			Slot other = loadout.equipment[stats.getSlot()];
			if (other != null)
			{
				throw new ToolException(other.name + " and " + item.name + " use the same slot. Put one in inventory.");
			}
			loadout.equipment[stats.getSlot()] = item;
			need(item, needed, names);
		}
		Slot weapon = loadout.equipment[EquipmentInventorySlot.WEAPON.getSlotIdx()];
		Slot shield = loadout.equipment[EquipmentInventorySlot.SHIELD.getSlotIdx()];
		if (weapon != null && shield != null && account.equipmentStats(weapon.id).isTwoHanded())
		{
			throw new ToolException(weapon.name + " is two-handed, so " + shield.name + " cannot be worn with it.");
		}

		int used = 0;
		for (ItemRequest request : args.items("inventory"))
		{
			Slot item = find(request, owned, problems);
			if (item == null)
			{
				continue;
			}
			int slots = item.stackable ? 1 : item.quantity;
			if (slots > Loadout.INVENTORY_SIZE - used)
			{
				throw new ToolException("The inventory has only 28 slots, and " + item.name + " does not fit. Use fewer items.");
			}
			for (int i = 0; i < slots; i++)
			{
				loadout.inventory[used++] = item.stackable ? item : new Slot(item.id, item.name, 1, false);
			}
			need(item, needed, names);
		}

		int runes = 0;
		for (ItemRequest request : args.items("rune_pouch"))
		{
			Slot item = find(request, owned, problems);
			if (item == null)
			{
				continue;
			}
			if (runes == Loadout.RUNE_POUCH_SIZE)
			{
				throw new ToolException("The rune pouch holds at most 4 kinds of rune here. Put the others in inventory.");
			}
			loadout.runePouch[runes++] = item;
			need(item, needed, names);
		}

		for (ItemRequest request : args.items("extras"))
		{
			Slot item = find(request, owned, problems);
			if (item != null && loadout.extras.stream().noneMatch(s -> s.id == item.id))
			{
				if (loadout.extras.size() == MAX_EXTRAS)
				{
					throw new ToolException("A loadout can have at most " + MAX_EXTRAS + " extras. Keep only the most useful ones.");
				}
				loadout.extras.add(item);
				if (!needed.containsKey(item.id))
				{
					need(item, needed, names);
				}
			}
		}
		needed.forEach((id, quantity) ->
		{
			if (owned.get(id) < quantity)
			{
				problems.add(names.get(id) + " (has " + owned.get(id) + ", needs " + quantity + ")" + otherDosesHint(names.get(id), owned));
			}
		});
		if (!problems.isEmpty())
		{
			throw new ToolException("Nothing was shown, because the player does not own enough of: " + String.join("; ", problems)
				+ ". Replace these with items they own, using exact names from the other tools, and try again."
				+ (account.isBankUnknown() ? " Their bank is not available, so only worn and carried items count. They may need to "
				+ "open their bank once or turn on sharing it in the plugin settings." : ""));
		}
		if (needed.isEmpty())
		{
			throw new ToolException("The loadout is empty. Give it some equipment or inventory.");
		}

		Map<Integer, Long> withoutGroup = account.ownedItems(false);
		JsonArray inGroupStorage = new JsonArray();
		needed.forEach((id, quantity) ->
		{
			if (withoutGroup.getOrDefault(id, 0L) < quantity)
			{
				inGroupStorage.add(names.get(id));
			}
		});

		JsonObject o = new JsonObject();
		o.addProperty("shown", loadout.name);
		o.addProperty("bank", display.show(loadout));
		o.addProperty("inventory_slots_used", used);
		Spellbook current = account.spellbook();
		if (current != null && current != spellbook)
		{
			o.addProperty("switch_spellbook", "The player is on the " + current.label + " spellbook. Tell them to change to "
				+ spellbook.label + " first.");
		}
		if (inGroupStorage.size() > 0)
		{
			o.add("take_from_group_storage", inGroupStorage);
		}
		return o;
	}

	private static void need(Slot item, Map<Integer, Long> needed, Map<Integer, String> names)
	{
		needed.merge(item.id, (long) item.quantity, Long::sum);
		names.put(item.id, item.name);
	}

	/** Finds an item that the player owns. If there is none, adds the name to the given list. */
	private Slot find(ItemRequest request, Map<Integer, Long> owned, List<String> problems)
	{
		Integer id = owned.keySet().stream().filter(i -> nameOf(i).equalsIgnoreCase(request.name)).findFirst().orElse(null);
		if (id == null && !DOSES.matcher(request.name).matches())
		{
			// A potion or charged item named without its doses: use the fullest one owned.
			id = otherDoses(request.name, owned).keySet().stream().findFirst().orElse(null);
		}
		if (id == null)
		{
			problems.add(request.name + otherDosesHint(request.name, owned));
			return null;
		}
		ItemComposition item = itemManager.getItemComposition(id);
		return new Slot(id, item.getMembersName(), request.quantity, item.isStackable());
	}

	private String otherDosesHint(String name, Map<Integer, Long> owned)
	{
		List<String> others = new ArrayList<>();
		otherDoses(name, owned).forEach((id, quantity) -> others.add(quantity + " x " + nameOf(id)));
		return others.isEmpty() ? "" : " [owns " + String.join(", ", others) + "]";
	}

	/** Owned items with the same name but a different number of doses or charges, fullest first. */
	private Map<Integer, Long> otherDoses(String name, Map<Integer, Long> owned)
	{
		Matcher wanted = DOSES.matcher(name);
		String base = wanted.matches() ? wanted.group(1) : name;
		List<Integer> ids = new ArrayList<>();
		for (int id : owned.keySet())
		{
			Matcher m = DOSES.matcher(nameOf(id));
			if (m.matches() && m.group(1).equalsIgnoreCase(base) && !nameOf(id).equalsIgnoreCase(name))
			{
				ids.add(id);
			}
		}
		ids.sort((a, b) -> Long.compare(doses(b), doses(a)));
		Map<Integer, Long> found = new LinkedHashMap<>();
		ids.forEach(id -> found.put(id, owned.get(id)));
		return found;
	}

	private long doses(int id)
	{
		Matcher m = DOSES.matcher(nameOf(id));
		return m.matches() ? Long.parseLong(m.group(2)) : 0;
	}

	private String nameOf(int id)
	{
		return itemManager.getItemComposition(id).getMembersName();
	}

	/** The game and Swing both treat angle brackets as markup. */
	private static String clean(String text, int maxLength)
	{
		String s = text.replaceAll("[<>]", "").replaceAll("[\\p{Cntrl}&&[^\n]]", " ").trim();
		return s.length() > maxLength ? s.substring(0, maxLength) : s;
	}
}

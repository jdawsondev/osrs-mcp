package com.osrsmcp;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Quest;
import net.runelite.api.gameval.SpriteID;

/** Gear and supplies for one activity. Only ever held in memory. */
class Loadout
{
	static final int EQUIPMENT_SIZE = 14;
	static final int INVENTORY_SIZE = 28;
	static final int RUNE_POUCH_SIZE = 4;

	private static final int BANK_COLUMNS = 8;
	private static final int RUNE_POUCH_START = 40;
	private static final int EXTRAS_START = 56;

	static class Slot
	{
		final int id;
		final String name;
		final int quantity;
		final boolean stackable;

		Slot(int id, String name, int quantity, boolean stackable)
		{
			this.id = id;
			this.name = name;
			this.quantity = quantity;
			this.stackable = stackable;
		}
	}

	/** In the order that the game and Inventory Setups number them. */
	enum Spellbook
	{
		STANDARD("Standard", SpriteID.SideiconsInterface.MAGIC, null),
		ANCIENT("Ancient", SpriteID.SideiconsInterface.SPELLBOOK_ANCIENT_MAGICKS, Quest.DESERT_TREASURE_I),
		LUNAR("Lunar", SpriteID.SideiconsInterface.SPELLBOOK_LUNAR, Quest.LUNAR_DIPLOMACY),
		ARCEUUS("Arceuus", SpriteID.SideiconsInterface.SPELLBOOK_ARCEUUS, null);

		final String label;
		final int sprite;
		/** The quest that unlocks it, or null. */
		final Quest quest;

		Spellbook(String label, int sprite, Quest quest)
		{
			this.quest = quest;
			this.label = label;
			this.sprite = sprite;
		}

		/** What the tools call it. */
		String key()
		{
			return name().toLowerCase();
		}

		static String[] keys()
		{
			return Arrays.stream(values()).map(Spellbook::key).toArray(String[]::new);
		}
	}

	final String name;
	final String notes;
	final Spellbook spellbook;
	/** By {@link EquipmentInventorySlot#getSlotIdx()}; empty slots are null, here and in the other fixed-size arrays. */
	final Slot[] equipment = new Slot[EQUIPMENT_SIZE];
	final Slot[] inventory = new Slot[INVENTORY_SIZE];
	final Slot[] runePouch = new Slot[RUNE_POUCH_SIZE];
	final List<Slot> extras = new ArrayList<>();

	Loadout(String name, String notes, Spellbook spellbook)
	{
		this.spellbook = spellbook;
		this.name = name;
		this.notes = notes;
	}

	Set<Integer> itemIds()
	{
		Set<Integer> ids = new HashSet<>();
		for (int id : bankLayout())
		{
			if (id != -1)
			{
				ids.add(id);
			}
		}
		return ids;
	}

	/** Item ids by bank position: worn gear on the left and the inventory on the right, as Inventory Setups does it. */
	int[] bankLayout()
	{
		int[] layout = new int[EXTRAS_START + extras.size()];
		Arrays.fill(layout, -1);
		place(layout, 1, equipment[EquipmentInventorySlot.HEAD.getSlotIdx()]);
		place(layout, 8, equipment[EquipmentInventorySlot.CAPE.getSlotIdx()]);
		place(layout, 9, equipment[EquipmentInventorySlot.AMULET.getSlotIdx()]);
		place(layout, 10, equipment[EquipmentInventorySlot.AMMO.getSlotIdx()]);
		place(layout, 16, equipment[EquipmentInventorySlot.WEAPON.getSlotIdx()]);
		place(layout, 17, equipment[EquipmentInventorySlot.BODY.getSlotIdx()]);
		place(layout, 18, equipment[EquipmentInventorySlot.SHIELD.getSlotIdx()]);
		place(layout, 25, equipment[EquipmentInventorySlot.LEGS.getSlotIdx()]);
		place(layout, 32, equipment[EquipmentInventorySlot.GLOVES.getSlotIdx()]);
		place(layout, 33, equipment[EquipmentInventorySlot.BOOTS.getSlotIdx()]);
		place(layout, 34, equipment[EquipmentInventorySlot.RING.getSlotIdx()]);
		for (int i = 0; i < inventory.length; i++)
		{
			place(layout, i / 4 * BANK_COLUMNS + 4 + i % 4, inventory[i]);
		}
		for (int i = 0; i < runePouch.length; i++)
		{
			place(layout, RUNE_POUCH_START + i, runePouch[i]);
		}
		for (int i = 0; i < extras.size(); i++)
		{
			place(layout, EXTRAS_START + i, extras.get(i));
		}
		return layout;
	}

	private static void place(int[] layout, int position, Slot slot)
	{
		if (slot != null)
		{
			layout[position] = slot.id;
		}
	}

	/** The text that the Inventory Setups plugin's own "import setup" box accepts. */
	String toInventorySetups(Gson gson)
	{
		JsonObject setup = new JsonObject();
		setup.add("inv", slots(inventory));
		setup.add("eq", slots(equipment));
		if (Arrays.stream(runePouch).anyMatch(s -> s != null))
		{
			setup.add("rp", slots(runePouch));
		}
		if (!extras.isEmpty())
		{
			JsonObject additional = new JsonObject();
			extras.forEach(s -> additional.add(String.valueOf(s.id), slot(s)));
			setup.add("afi", additional);
		}
		setup.addProperty("name", name);
		if (!notes.isEmpty())
		{
			setup.addProperty("notes", notes);
		}
		setup.add("hc", gson.toJsonTree(Color.RED, Color.class));
		setup.addProperty("sb", spellbook.ordinal());
		setup.addProperty("fb", true); // filter the bank

		JsonArray layout = new JsonArray();
		for (int id : bankLayout())
		{
			layout.add(id);
		}
		JsonObject o = new JsonObject();
		o.add("setup", setup);
		o.add("layout", layout);
		return gson.toJson(o);
	}

	private static JsonArray slots(Slot[] slots)
	{
		JsonArray a = new JsonArray();
		for (Slot s : slots)
		{
			a.add(s == null ? JsonNull.INSTANCE : slot(s));
		}
		return a;
	}

	private static JsonObject slot(Slot s)
	{
		JsonObject o = new JsonObject();
		o.addProperty("id", s.id);
		if (s.quantity != 1)
		{
			o.addProperty("q", s.quantity);
		}
		return o;
	}
}

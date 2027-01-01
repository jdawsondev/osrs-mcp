package com.osrsmcp;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.gameval.InventoryID;
import net.runelite.client.config.ConfigManager;

/**
 * Remembers what was in the bank, seed vault and group storage when last opened, because the
 * game only sends their contents while they are open. Kept per character in the RuneLite profile.
 */
class StorageCache
{
	enum Storage
	{
		BANK("bank", InventoryID.BANK),
		SEED_VAULT("seed vault", InventoryID.SEED_VAULT),
		GROUP_STORAGE("group storage", InventoryID.INV_GROUP_TEMP);

		final String label;
		final int containerId;

		Storage(String label, int containerId)
		{
			this.label = label;
			this.containerId = containerId;
		}

		/** What the tools call it. */
		String key()
		{
			return name().toLowerCase();
		}

		static String[] keys()
		{
			return Arrays.stream(values()).map(Storage::key).toArray(String[]::new);
		}
	}

	static class Snapshot
	{
		final Instant seen;
		/** Item id to quantity, in container order. */
		final Map<Integer, Integer> items;

		Snapshot(Instant seen, Map<Integer, Integer> items)
		{
			this.seen = seen;
			this.items = items;
		}
	}

	private final ConfigManager config;
	/** Changes not yet written to the profile, by "character/storage". */
	private final Map<String, Snapshot> unsaved = new HashMap<>();

	StorageCache(ConfigManager config)
	{
		this.config = config;
	}

	synchronized void update(int containerId, ItemContainer container)
	{
		for (Storage s : Storage.values())
		{
			if (s.containerId == containerId && config.getRSProfileKey() != null)
			{
				Map<Integer, Integer> items = new LinkedHashMap<>();
				for (Item item : container.getItems())
				{
					if (item.getId() > 0 && item.getQuantity() > 0)
					{
						items.merge(item.getId(), item.getQuantity(), Integer::sum);
					}
				}
				unsaved.put(config.getRSProfileKey() + "/" + s.name(), new Snapshot(Instant.now(), items));
			}
		}
	}

	/** False until a character logs in after RuneLite starts; before that, nobody's contents can be looked up. */
	boolean isCharacterKnown()
	{
		return config.getRSProfileKey() != null;
	}

	/** Returns the last known contents, or null if this character has not opened that storage yet. */
	synchronized Snapshot get(Storage storage)
	{
		String profile = config.getRSProfileKey();
		if (profile == null)
		{
			return null;
		}
		Snapshot recent = unsaved.get(profile + "/" + storage.name());
		return recent != null ? recent
			: parse(config.getConfiguration(OsrsMcpConfig.GROUP, profile, key(storage)));
	}

	synchronized void save()
	{
		unsaved.forEach((where, snapshot) ->
		{
			int slash = where.lastIndexOf('/');
			config.setConfiguration(OsrsMcpConfig.GROUP, where.substring(0, slash),
				key(Storage.valueOf(where.substring(slash + 1))), format(snapshot));
		});
		unsaved.clear();
	}

	private static String key(Storage storage)
	{
		return "storage_" + storage.key();
	}

	static String format(Snapshot snapshot)
	{
		StringBuilder sb = new StringBuilder().append(snapshot.seen.getEpochSecond()).append(';');
		snapshot.items.forEach((id, qty) -> sb.append(id).append(':').append(qty).append(','));
		return sb.toString();
	}

	static Snapshot parse(String saved)
	{
		if (saved == null)
		{
			return null;
		}
		try
		{
			String[] parts = saved.split(";", 2);
			Map<Integer, Integer> items = new LinkedHashMap<>();
			for (String entry : parts[1].split(","))
			{
				if (!entry.isEmpty())
				{
					String[] pair = entry.split(":");
					items.put(Integer.parseInt(pair[0]), Integer.parseInt(pair[1]));
				}
			}
			return new Snapshot(Instant.ofEpochSecond(Long.parseLong(parts[0])), items);
		}
		catch (RuntimeException e)
		{
			return null; // unreadable; it is rebuilt next time the storage is opened
		}
	}
}

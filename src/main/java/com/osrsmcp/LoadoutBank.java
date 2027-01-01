package com.osrsmcp;

import java.util.HashMap;
import java.util.Set;
import net.runelite.api.Client;
import net.runelite.api.ScriptID;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.banktags.BankTagsPlugin;
import net.runelite.client.plugins.banktags.BankTagsService;
import net.runelite.client.plugins.banktags.TagManager;
import net.runelite.client.plugins.banktags.tabs.Layout;
import net.runelite.client.plugins.banktags.tabs.LayoutManager;

/**
 * Filters the bank to a loadout through RuneLite's Bank Tags plugin, without saving a tag or layout.
 * Everything here runs on the client thread.
 */
class LoadoutBank
{
	/** Fixed, so that it can never be mixed up with one of the player's own tags. */
	static final String TAG = "_osrsmcp_loadout_";
	private static final String INVENTORY_SETUPS = "inventory-setups";

	private final Client client;
	private final ItemManager itemManager;
	private final EventBus eventBus;
	private final PluginManager pluginManager;
	private final BankTagsPlugin bankTags;
	private final TagManager tagManager;
	private final LayoutManager layoutManager;
	private Loadout loadout;
	/** False after the player opens one of their own setups, until they ask for the loadout again. */
	private boolean filtering;

	LoadoutBank(Client client, ItemManager itemManager, EventBus eventBus, PluginManager pluginManager,
		BankTagsService bankTags, TagManager tagManager, LayoutManager layoutManager)
	{
		this.client = client;
		this.itemManager = itemManager;
		this.eventBus = eventBus;
		this.pluginManager = pluginManager;
		this.bankTags = (BankTagsPlugin) bankTags; // the service cannot open a layout that is not saved
		this.tagManager = tagManager;
		this.layoutManager = layoutManager;
	}

	/** @return what the player should know about the bank view */
	String show(Loadout next)
	{
		loadout = next;
		if (next == null)
		{
			filtering = false;
			close();
			tagManager.unregisterTag(TAG);
			// Bank Tags saves a layout if it has to add an item to it. That should not happen, but leave nothing behind.
			layoutManager.removeLayout(TAG);
			return "The bank is back to normal.";
		}
		if (!pluginManager.isPluginActive(bankTags))
		{
			return "Not filtered, because RuneLite's Bank Tags plugin is off. Ask the player to turn it on, then show the loadout again.";
		}
		Set<Integer> ids = next.itemIds();
		tagManager.registerTag(TAG, id -> ids.contains(itemManager.canonicalize(id)));
		filtering = true;
		// Otherwise Inventory Setups would keep switching the bank back to its own active setup.
		eventBus.post(new PluginMessage(INVENTORY_SETUPS, "clear", new HashMap<>()));
		return open() ? "The open bank now shows only this loadout." : "The bank will show only this loadout when the player opens it.";
	}

	/** Shows the whole bank, but keeps the loadout so that it can be shown again. */
	void pause()
	{
		filtering = false;
		close();
	}

	private boolean open()
	{
		if (client.getWidget(InterfaceID.Bankmain.UNIVERSE) == null)
		{
			return false;
		}
		if (!TAG.equals(bankTags.getActiveTag()))
		{
			client.setVarcIntValue(VarClientID.BANK_SCROLLPOS, 0);
		}
		bankTags.openTag(TAG, new Layout(TAG, loadout.bankLayout()), BankTagsService.OPTION_HIDE_TAG_NAME);
		return true;
	}

	private void close()
	{
		if (TAG.equals(bankTags.getActiveTag()))
		{
			bankTags.closeBankTag();
		}
	}

	// Runs after Bank Tags, which restores the last open tab, and after Inventory Setups, which uses -1.
	@Subscribe(priority = -2)
	public void onScriptPreFired(ScriptPreFired event)
	{
		if (event.getScriptId() == ScriptID.BANKMAIN_INIT)
		{
			if (filtering)
			{
				open();
			}
			else
			{
				close(); // Bank Tags may remember our tag from before
			}
		}
		else if (event.getScriptId() == ScriptID.BANKMAIN_FINISHBUILDING && loadout != null
			&& TAG.equals(bankTags.getActiveTag()))
		{
			Widget title = client.getWidget(InterfaceID.Bankmain.TITLE);
			if (title != null)
			{
				title.setText("Loadout <col=ff0000>" + loadout.name + "</col>");
			}
		}
	}

	@Subscribe
	public void onPluginMessage(PluginMessage message)
	{
		if (INVENTORY_SETUPS.equals(message.getNamespace()) && "active-setup-changed".equals(message.getName())
			&& message.getData().get("activeSetup") instanceof String && !"".equals(message.getData().get("activeSetup")))
		{
			filtering = false; // the player chose one of their own setups
		}
	}
}

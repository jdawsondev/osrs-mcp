package com.osrsmcp;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.runelite.api.Item;
import net.runelite.api.ScriptID;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.banktags.BankTag;
import net.runelite.client.plugins.banktags.BankTagsPlugin;
import net.runelite.client.plugins.banktags.TagManager;
import net.runelite.client.plugins.banktags.tabs.Layout;
import net.runelite.client.plugins.banktags.tabs.LayoutManager;
import net.runelite.http.api.RuneLiteAPI;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class LoadoutTest
{
	private final FakeAccount account = new FakeAccount();

	private JsonObject show(String args) throws Exception
	{
		McpTool tool = account.loadouts.tools().get(0);
		JsonObject json = new Gson().fromJson(args, JsonObject.class);
		if (!json.has("spellbook"))
		{
			json.addProperty("spellbook", "standard");
		}
		return tool.handler.call(new McpTool.Args(json)).getAsJsonObject();
	}

	private void bank(Item... items)
	{
		account.storage.update(InventoryID.BANK, FakeAccount.container(items));
	}

	private String error(String args)
	{
		return assertThrows(McpTool.ToolException.class, () -> show(args)).getMessage();
	}

	@Test
	public void placesItemsInSlots() throws Exception
	{
		bank(new Item(FakeAccount.WHIP, 1), new Item(FakeAccount.PRAYER_3, 5), new Item(FakeAccount.COINS, 50_000));
		JsonObject reply = show("{'name':'<b>Demons</b>','equipment':['abyssal WHIP'],'inventory':[{'item':'Coins','quantity':1000},"
			+ "{'item':'Prayer potion(3)','quantity':2},{'item':'Lobster','quantity':2}],'notes':'Pray melee','spellbook':'lunar'}");

		Loadout shown = account.shown;
		assertEquals("bDemons/b", shown.name);
		assertEquals(FakeAccount.WHIP, shown.equipment[3].id);
		assertEquals(1000, shown.inventory[0].quantity);
		assertEquals(Loadout.Spellbook.LUNAR, shown.spellbook);
		assertEquals(FakeAccount.PRAYER_3, shown.inventory[2].id);
		assertEquals(FakeAccount.LOBSTER, shown.inventory[4].id);
		assertNull(shown.inventory[5]);
		assertEquals(5, reply.get("inventory_slots_used").getAsInt());
		assertTrue(reply.get("switch_spellbook").getAsString().contains("change to Lunar"));
		assertFalse(show("{'name':'x','inventory':['Lobster']}").has("switch_spellbook"));
	}

	@Test
	public void refusesSpellbooksThatAreNotUnlocked() throws Exception
	{
		when(account.client.getIntStack()).thenReturn(new int[]{1}); // no quest started
		assertTrue(error("{'name':'x','inventory':['Lobster'],'spellbook':'ancient'}").contains("Desert Treasure I"));
		assertTrue(error("{'name':'x','inventory':['Lobster'],'spellbook':'lunar'}").contains("Lunar Diplomacy"));
		assertTrue(error("{'name':'x','inventory':['Lobster'],'spellbook':'fire'}").contains("Unknown spellbook"));
		assertNull(account.shown);
		show("{'name':'x','inventory':['Lobster'],'spellbook':'arceuus'}");
		assertEquals(Loadout.Spellbook.ARCEUUS, account.shown.spellbook);
	}

	@Test
	public void refusesItemsThatThePlayerDoesNotOwn()
	{
		bank(new Item(FakeAccount.PRAYER_3, 5), new Item(FakeAccount.SHARK_PLACEHOLDER, 1));
		String message = error("{'name':'x','equipment':['Armadyl godsword'],'inventory':[{'item':'Prayer potion(4)','quantity':2},"
			+ "{'item':'Lobster','quantity':3},'Shark'],'extras':['Made up item']}");
		assertTrue(message, message.contains("Armadyl godsword;"));
		assertTrue(message, message.contains("Prayer potion(4) [owns 5 x Prayer potion(3)]"));
		assertTrue(message, message.contains("Lobster (has 2, needs 3)"));
		assertTrue(message, message.contains("Shark"));
		assertTrue(message, message.contains("Made up item"));
		assertFalse(message, message.contains("bank is not available"));
		assertNull(account.shown);
	}

	@Test
	public void explainsWhenTheBankIsUnknown()
	{
		assertTrue(error("{'name':'x','equipment':['Abyssal whip']}").contains("bank is not available"));
	}

	@Test
	public void usesOwnedDosesWhenNoneAreNamed() throws Exception
	{
		bank(new Item(FakeAccount.PRAYER_3, 5));
		show("{'name':'x','inventory':['Prayer potion']}");
		assertEquals(FakeAccount.PRAYER_3, account.shown.inventory[0].id);
	}

	@Test
	public void refusesLoadoutsThatCannotBeWornOrCarried() throws Exception
	{
		bank(new Item(FakeAccount.WHIP, 1), new Item(FakeAccount.DEFENDER, 1), new Item(FakeAccount.GODSWORD, 1));
		assertTrue(error("{'name':'x','equipment':['Abyssal whip','Dragon scimitar']}").contains("same slot"));
		assertTrue(error("{'name':'x','equipment':['Armadyl godsword','Dragon defender']}").contains("two-handed"));
		assertTrue(error("{'name':'x','equipment':['Lobster']}").contains("cannot be worn"));
		assertTrue(error("{'name':'x','inventory':[{'item':'Lobster','quantity':2000000000}]}").contains("28 slots"));
		assertTrue(error("{'name':'x'}").contains("empty"));
		assertNull(account.shown);
	}

	@Test
	public void countsMoreThanOneStackCanHold() throws Exception
	{
		bank(new Item(FakeAccount.COINS, 50_000));
		String twice = "{'name':'x','inventory':[{'item':'Coins','quantity':2000000000},{'item':'Coins','quantity':2000000000}]}";
		assertTrue(error(twice).contains("Coins (has 50000, needs 4000000000)"));

		bank(new Item(FakeAccount.COINS, Integer.MAX_VALUE));
		account.storage.update(InventoryID.INV_GROUP_TEMP, FakeAccount.container(new Item(FakeAccount.COINS, 1000)));
		show("{'name':'x','inventory':[{'item':'Coins','quantity':5}]}");
		assertEquals(5, account.shown.inventory[0].quantity);
	}

	@Test
	public void saysWhenThereAreTooManyExtras() throws Exception
	{
		Item[] items = new Item[41];
		List<String> names = new ArrayList<>();
		for (int i = 0; i < items.length; i++)
		{
			items[i] = new Item(50_000 + i, 1);
			FakeAccount.item(account.items, items[i].getId(), "Thing " + i, 1, -1);
			names.add("'Thing " + i + "'");
		}
		bank(items);
		assertTrue(error("{'name':'x','extras':" + names + "}").contains("at most 40 extras"));
		assertNull(account.shown);
		show("{'name':'x','extras':" + names.subList(0, 40) + "}");
		assertEquals(40, account.shown.extras.size());
	}

	@Test
	public void onlyTheDisplayToolsAreNotReadOnly()
	{
		for (McpTool t : account.loadouts.tools())
		{
			assertFalse(t.describe().getAsJsonObject("annotations").get("readOnlyHint").getAsBoolean());
		}
		for (McpTool t : account.tools.tools())
		{
			assertTrue(t.describe().getAsJsonObject("annotations").get("readOnlyHint").getAsBoolean());
		}
	}

	private Loadout sample()
	{
		Loadout l = new Loadout("Demons", "Pray melee", Loadout.Spellbook.ARCEUUS);
		l.equipment[3] = new Loadout.Slot(FakeAccount.WHIP, "Abyssal whip", 1, false);
		l.inventory[0] = new Loadout.Slot(FakeAccount.COINS, "Coins", 1000, true);
		l.inventory[5] = new Loadout.Slot(FakeAccount.LOBSTER, "Lobster", 1, false);
		l.extras.add(new Loadout.Slot(FakeAccount.SCIMITAR, "Dragon scimitar", 1, false));
		return l;
	}

	@Test
	public void writesTheInventorySetupsImportFormat()
	{
		JsonObject o = new Gson().fromJson(sample().toInventorySetups(RuneLiteAPI.GSON), JsonObject.class);
		JsonObject setup = o.getAsJsonObject("setup");
		assertEquals("Demons", setup.get("name").getAsString());
		assertEquals(3, setup.get("sb").getAsInt());
		assertEquals(14, setup.getAsJsonArray("eq").size());
		assertEquals(FakeAccount.WHIP, setup.getAsJsonArray("eq").get(3).getAsJsonObject().get("id").getAsInt());
		assertEquals(28, setup.getAsJsonArray("inv").size());
		assertEquals(1000, setup.getAsJsonArray("inv").get(0).getAsJsonObject().get("q").getAsInt());
		assertTrue(setup.getAsJsonArray("inv").get(1).isJsonNull());
		assertTrue(setup.getAsJsonObject("afi").has("" + FakeAccount.SCIMITAR));
		assertEquals(FakeAccount.WHIP, o.getAsJsonArray("layout").get(16).getAsInt());
		assertEquals(FakeAccount.LOBSTER, o.getAsJsonArray("layout").get(13).getAsInt());
	}

	@Test
	public void filtersTheBankWithoutSavingAnything()
	{
		EventBus eventBus = mock(EventBus.class);
		PluginManager plugins = mock(PluginManager.class);
		BankTagsPlugin bankTags = mock(BankTagsPlugin.class);
		TagManager tags = mock(TagManager.class);
		LayoutManager layouts = mock(LayoutManager.class);
		LoadoutBank bank = new LoadoutBank(account.client, account.items, eventBus, plugins, bankTags, tags, layouts);

		assertTrue(bank.show(sample()).contains("Bank Tags plugin is off"));
		verify(tags, never()).registerTag(any(), any());

		when(plugins.isPluginActive(bankTags)).thenReturn(true);
		when(account.client.getWidget(InterfaceID.Bankmain.UNIVERSE)).thenReturn(null);
		assertTrue(bank.show(sample()).contains("when the player opens it"));
		verify(bankTags, never()).openTag(any(), any(), anyInt());

		when(account.client.getWidget(InterfaceID.Bankmain.UNIVERSE)).thenReturn(mock(Widget.class));
		ScriptPreFired opened = new ScriptPreFired(ScriptID.BANKMAIN_INIT);
		bank.onScriptPreFired(opened);
		ArgumentCaptor<Layout> layout = ArgumentCaptor.forClass(Layout.class);
		verify(bankTags).openTag(eq(LoadoutBank.TAG), layout.capture(), anyInt());
		assertArrayEquals(sample().bankLayout(), layout.getValue().getLayout());
		ArgumentCaptor<BankTag> tag = ArgumentCaptor.forClass(BankTag.class);
		verify(tags).registerTag(eq(LoadoutBank.TAG), tag.capture());
		assertTrue(tag.getValue().contains(FakeAccount.LOBSTER));
		assertFalse(tag.getValue().contains(FakeAccount.PRAYER_4));

		// The player's own setup takes over.
		bank.onPluginMessage(new PluginMessage("inventory-setups", "active-setup-changed", Map.of("activeSetup", "Mine")));
		bank.onScriptPreFired(opened);
		verify(bankTags, times(1)).openTag(any(), any(), anyInt());

		when(bankTags.getActiveTag()).thenReturn(LoadoutBank.TAG);
		bank.show(sample());
		verify(bankTags, times(2)).openTag(any(), any(), anyInt());
		bank.pause();
		verify(bankTags).closeBankTag();
		bank.onScriptPreFired(opened);
		verify(bankTags, times(2)).openTag(any(), any(), anyInt());
		bank.show(null);
		verify(tags).unregisterTag(LoadoutBank.TAG);
		verify(layouts).removeLayout(LoadoutBank.TAG);
		verify(layouts, never()).saveLayout(any());
		verify(tags, never()).addTag(anyInt(), any(), eq(false));
	}
}

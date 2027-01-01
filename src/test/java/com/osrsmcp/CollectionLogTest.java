package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.runelite.api.EnumComposition;
import net.runelite.api.ScriptEvent;
import net.runelite.api.StructComposition;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import org.junit.Before;
import org.junit.Test;

public class CollectionLogTest
{
	/** The page lists an old id for the defender, which the log itself never sends. */
	private static final int OLD_DEFENDER = 50;

	private final FakeAccount account = new FakeAccount();
	private final CollectionLog log = new CollectionLog(account.client, account.items, account.configManager, account.tools);
	private int tick = 100;

	@Before
	public void start()
	{
		EnumComposition tabs = values(1, 2);
		EnumComposition bosses = values(11, 12);
		EnumComposition other = values(21);
		EnumComposition demons = values(FakeAccount.WHIP, FakeAccount.GODSWORD);
		EnumComposition dragons = values(FakeAccount.SCIMITAR, OLD_DEFENDER);
		EnumComposition food = values(FakeAccount.LOBSTER);
		EnumComposition replaced = values();
		when(replaced.getKeys()).thenReturn(new int[]{OLD_DEFENDER});
		when(replaced.getIntValue(OLD_DEFENDER)).thenReturn(FakeAccount.DEFENDER);
		when(account.client.getEnum(2102)).thenReturn(tabs);
		when(account.client.getEnum(3721)).thenReturn(replaced);
		when(account.client.getEnum(101)).thenReturn(bosses);
		when(account.client.getEnum(102)).thenReturn(other);
		when(account.client.getEnum(111)).thenReturn(demons);
		when(account.client.getEnum(112)).thenReturn(dragons);
		when(account.client.getEnum(121)).thenReturn(food);
		struct(1, 682, "Bosses", 683, 101);
		struct(2, 682, "Other", 683, 102);
		struct(11, 689, "Abyssal Demons", 690, 111);
		struct(12, 689, "Dragons", 690, 112);
		struct(21, 689, "Cooking", 690, 121);
		when(account.client.getTickCount()).thenAnswer(i -> tick);
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_COUNT)).thenReturn(2);
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_COUNT_MAX)).thenReturn(5);
	}

	private static EnumComposition values(int... values)
	{
		EnumComposition e = mock(EnumComposition.class);
		when(e.getIntVals()).thenReturn(values);
		return e;
	}

	private void struct(int id, int nameParam, String name, int enumParam, int enumId)
	{
		StructComposition s = mock(StructComposition.class);
		when(s.getStringValue(nameParam)).thenReturn(name);
		when(s.getIntValue(enumParam)).thenReturn(enumId);
		when(account.client.getStructComposition(id)).thenReturn(s);
	}

	private JsonObject call(String args) throws Exception
	{
		return log.tools().get(0).handler.call(new McpTool.Args(new Gson().fromJson(args, JsonObject.class))).getAsJsonObject();
	}

	/** What the game does when the player selects Search: one script for each item, then quiet. */
	private void search(int... idsAndQuantities)
	{
		for (int i = 0; i < idsAndQuantities.length; i += 2)
		{
			ScriptEvent script = mock(ScriptEvent.class);
			when(script.getArguments()).thenReturn(new Object[]{4100, idsAndQuantities[i], idsAndQuantities[i + 1]});
			ScriptPreFired fired = new ScriptPreFired(4100);
			fired.setScriptEvent(script);
			log.onScriptPreFired(fired);
		}
		for (int i = 0; i < 4; i++)
		{
			tick++;
			log.onGameTick(new GameTick());
		}
	}

	private static JsonObject page(JsonObject result, String tab, String page)
	{
		return result.getAsJsonObject("pages").getAsJsonObject(tab).getAsJsonObject(page);
	}

	@Test
	public void saysWhatIsUnknownUntilTheLogIsSearched() throws Exception
	{
		JsonObject all = call("{}");
		assertEquals(2, all.get("obtained").getAsInt());
		assertEquals(5, all.get("total").getAsInt());
		assertTrue(all.get("item_list").getAsString().contains("select Search"));
		assertEquals("{\"total\":2}", page(all, "Bosses", "Dragons").toString());
		assertEquals("{\"obtained_or_missing_unknown\":[\"Dragon scimitar\",\"Dragon defender\"]}",
			page(call("{'page':'dragon'}"), "Bosses", "Dragons").toString());
	}

	@Test
	public void latestItemsAreKnownBeforeTheLogIsSearched() throws Exception
	{
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_OVERVIEW_LAST_ITEM0)).thenReturn(FakeAccount.SCIMITAR);
		assertEquals("{\"obtained\":[\"Dragon scimitar\"],\"obtained_or_missing_unknown\":[\"Dragon defender\"]}",
			page(call("{'page':'dragon'}"), "Bosses", "Dragons").toString());
	}

	@Test
	public void anEmptyLogIsKnownToBeEmpty() throws Exception
	{
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_COUNT)).thenReturn(0);
		assertFalse(call("{}").has("item_list"));
		assertEquals("{\"obtained\":[],\"missing\":[\"Dragon scimitar\",\"Dragon defender\"]}",
			page(call("{'page':'dragon'}"), "Bosses", "Dragons").toString());
		// Without a total, the game has not sent the log yet.
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_COUNT_MAX)).thenReturn(0);
		assertTrue(call("{}").has("item_list"));
	}

	@Test
	public void showsWhatIsObtainedAndMissing() throws Exception
	{
		search(FakeAccount.WHIP, 3, FakeAccount.DEFENDER, 1, FakeAccount.LOBSTER, 0);
		JsonObject all = call("{}");
		assertFalse(all.has("item_list"));
		assertFalse(all.has("note"));
		assertEquals("{\"obtained\":1,\"total\":2}", page(all, "Bosses", "Dragons").toString());
		assertEquals("{\"obtained\":0,\"total\":1}", page(all, "Other", "Cooking").toString());

		JsonObject bosses = call("{'page':'bosses'}");
		assertEquals("{\"obtained\":[\"Abyssal whip x3\"],\"missing\":[\"Armadyl godsword\"]}",
			page(bosses, "Bosses", "Abyssal Demons").toString());
		assertFalse(bosses.getAsJsonObject("pages").has("Other"));

		JsonObject defender = call("{'item':'DEFENDER'}").getAsJsonObject("pages");
		assertEquals("{\"Bosses\":{\"Dragons\":{\"obtained\":[\"Dragon defender\"],\"missing\":[]}}}", defender.toString());
		assertThrows(McpTool.ToolException.class, () -> call("{'page':'Zulrah'}"));
	}

	@Test
	public void addsLatestItemsAndAdmitsWhenOthersAreMissing() throws Exception
	{
		search(FakeAccount.WHIP, 1, FakeAccount.DEFENDER, 1);
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_COUNT)).thenReturn(4);
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_OVERVIEW_LAST_ITEM0)).thenReturn(FakeAccount.GODSWORD);
		JsonObject all = call("{}");
		assertEquals("[\"Armadyl godsword\"]", all.getAsJsonArray("latest_items_newest_first").toString());
		assertEquals(2, page(all, "Bosses", "Abyssal Demons").get("obtained").getAsInt());
		assertTrue(all.get("note").getAsString().startsWith("1 obtained items"));

		// It is still known after newer items have replaced it.
		when(account.client.getVarpValue(VarPlayerID.COLLECTION_OVERVIEW_LAST_ITEM0)).thenReturn(0);
		assertEquals(2, page(call("{}"), "Bosses", "Abyssal Demons").get("obtained").getAsInt());
	}

	@Test
	public void ignoresAnotherPlayersLogAndKeepsCharactersApart() throws Exception
	{
		when(account.client.getVarbitValue(VarbitID.COLLECTION_POH_HOST_BOOK_OPEN)).thenReturn(1);
		search(FakeAccount.GODSWORD, 1);
		assertTrue(call("{}").has("item_list"));

		when(account.client.getVarbitValue(VarbitID.COLLECTION_POH_HOST_BOOK_OPEN)).thenReturn(0);
		search(FakeAccount.WHIP, 1);
		assertFalse(call("{}").has("item_list"));
		when(account.configManager.getRSProfileKey()).thenReturn("rsprofile.other");
		assertTrue(call("{}").has("item_list"));
	}

	@Test
	public void anIncompleteListDoesNotRemoveItems() throws Exception
	{
		search(FakeAccount.WHIP, 1, FakeAccount.DEFENDER, 1);
		search(FakeAccount.WHIP, 2);
		assertEquals("{\"obtained\":[\"Abyssal whip x2\"],\"missing\":[\"Armadyl godsword\"]}",
			page(call("{'page':'demons'}"), "Bosses", "Abyssal Demons").toString());
		assertEquals(1, page(call("{}"), "Bosses", "Dragons").get("obtained").getAsInt());
	}
}

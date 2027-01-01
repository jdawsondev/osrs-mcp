package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.runelite.api.GameState;
import org.junit.Test;

public class AccountToolsTest
{
	private final FakeAccount account = new FakeAccount();

	private JsonObject call(String tool, String args) throws Exception
	{
		McpTool found = account.tools.tools().stream().filter(t -> t.name.equals(tool)).findFirst().orElseThrow();
		return found.handler.call(new McpTool.Args(new Gson().fromJson(args, JsonObject.class))).getAsJsonObject();
	}

	@Test
	public void reportsPlayerSkillsAndSlayer() throws Exception
	{
		JsonObject player = call("get_player", "{}");
		assertEquals("Test Iron", player.get("name").getAsString());
		assertEquals("ironman", player.get("account_type").getAsString());
		assertEquals(150, player.get("quest_points").getAsInt());
		assertEquals("standard", player.get("spellbook").getAsString());
		assertEquals(4, player.getAsJsonArray("unlocked_spellbooks").size());

		JsonObject attack = call("get_skills", "{}").getAsJsonObject("Attack");
		assertEquals(70, attack.get("level").getAsInt());
		assertEquals(75, attack.get("boosted").getAsInt());
		assertEquals(814_445 - 737_627, attack.get("xp_to_next_level").getAsInt());

		JsonObject task = call("get_slayer", "{}").getAsJsonObject("task");
		assertEquals("Abyssal Demons", task.get("monster").getAsString());
		assertEquals(42, task.get("remaining").getAsInt());
	}

	@Test
	public void reportsEquipmentInventoryAndAchievements() throws Exception
	{
		JsonObject worn = call("get_equipment", "{}");
		assertEquals("Dragon scimitar", worn.getAsJsonObject("worn").getAsJsonObject("weapon").get("name").getAsString());
		assertEquals(67, worn.getAsJsonObject("total_bonuses").get("slash_attack").getAsInt());

		JsonObject inventory = call("get_inventory", "{}");
		assertEquals(26, inventory.get("free_slots").getAsInt());
		assertEquals(2, inventory.getAsJsonArray("items").get(0).getAsJsonObject().get("quantity").getAsInt());

		JsonObject done = call("get_achievements", "{}");
		assertTrue(done.getAsJsonObject("achievement_diaries").getAsJsonObject("Varrock").get("easy").getAsBoolean());
		assertFalse(done.getAsJsonObject("achievement_diaries").getAsJsonObject("Varrock").get("hard").getAsBoolean());
		assertTrue(done.getAsJsonObject("combat_achievements").getAsJsonObject("easy").get("complete").getAsBoolean());
	}

	@Test
	public void bankIsRememberedAcrossSessionsWithoutPlaceholders() throws Exception
	{
		assertTrue(call("search_storage", "{}").get("bank").getAsString().contains("open their bank"));
		account.openBank();
		account.storage.save();
		assertEquals(1, account.saved.size());

		StorageCache.Snapshot reloaded = new StorageCache(account.configManager).get(StorageCache.Storage.BANK);
		assertEquals(50_000, (int) reloaded.items.get(FakeAccount.COINS));

		// Works when logged out, too.
		when(account.client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);
		JsonObject bank = call("search_storage", "{}").getAsJsonObject("bank");
		assertEquals(750_000, bank.get("total_value").getAsLong());
		assertEquals(2, bank.get("matching_stacks").getAsInt());
		assertEquals("Abyssal whip", bank.getAsJsonArray("items").get(0).getAsJsonObject().get("name").getAsString());
		assertEquals(1, call("search_storage", "{\"query\":\"WHIP\"}").getAsJsonObject("bank").get("matching_stacks").getAsInt());
	}

	@Test
	public void ownedGearIsSortedAcrossBankAndWorn() throws Exception
	{
		account.openBank();
		JsonObject gear = call("get_owned_gear", "{\"slot\":\"weapon\",\"sort_by\":\"melee_strength\"}");
		assertEquals(2, gear.get("matching_items").getAsInt());
		JsonObject best = gear.getAsJsonArray("items").get(0).getAsJsonObject();
		assertEquals("Abyssal whip", best.get("name").getAsString());
		assertEquals("bank", best.get("location").getAsString());
		assertEquals(0, call("get_owned_gear", "{\"slot\":\"head\"}").get("matching_items").getAsInt());
	}

	@Test
	public void turningOffStorageSharingHidesTheBankEverywhere() throws Exception
	{
		account.openBank();
		account.shareStorage = false;
		assertTrue(account.tools.tools().stream().noneMatch(t -> t.name.equals("search_storage")));
		assertEquals(1, call("get_owned_gear", "{}").get("matching_items").getAsInt());
	}

	@Test
	public void refusesUnknownFiltersInsteadOfFindingNothing() throws Exception
	{
		account.openBank();
		for (String[] odd : new String[][]{{"get_quests", "status", "complete"}, {"search_storage", "location", "vault"},
			{"get_owned_gear", "slot", "hat"}, {"get_owned_gear", "sort_by", "power"}})
		{
			McpTool.ToolException e = assertThrows(McpTool.ToolException.class,
				() -> call(odd[0], "{'" + odd[1] + "':'" + odd[2] + "'}"));
			assertTrue(e.getMessage(), e.getMessage().startsWith("Unknown " + odd[1] + " '" + odd[2] + "'. Use one of: "));
		}
		assertTrue(call("get_quests", "{'status':'Finished'}").getAsJsonObject("quests").has("finished"));
		assertTrue(call("search_storage", "{'location':'bank'}").has("bank"));
	}

	@Test
	public void explainsWhenLoggedOut()
	{
		when(account.client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);
		McpTool.ToolException e = assertThrows(McpTool.ToolException.class, () -> call("get_player", "{}"));
		assertTrue(e.getMessage().contains("not logged in"));
	}

	@Test
	public void asksForLoginRatherThanTheBankWhenNoCharacterIsKnown()
	{
		when(account.configManager.getRSProfileKey()).thenReturn(null);
		McpTool.ToolException e = assertThrows(McpTool.ToolException.class, () -> call("search_storage", "{}"));
		assertTrue(e.getMessage().contains("log in"));
	}

	@Test
	public void unreadableSavedBankIsIgnored()
	{
		assertNull(StorageCache.parse("nonsense"));
		assertNull(StorageCache.parse(null));
	}
}

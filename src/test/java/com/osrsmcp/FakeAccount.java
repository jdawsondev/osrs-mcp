package com.osrsmcp;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.StructComposition;
import net.runelite.api.WorldType;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import okhttp3.OkHttpClient;

/** A made-up ironman, so the server can be tried without a game login. */
class FakeAccount
{
	static final int WHIP = 4151, SCIMITAR = 4587, COINS = 995, LOBSTER = 379, SHARK_PLACEHOLDER = 14313,
		PRAYER_4 = 2434, PRAYER_3 = 139, GODSWORD = 11802, DEFENDER = 12954;

	final Client client = mock(Client.class, withSettings().defaultAnswer(RETURNS_DEEP_STUBS));
	final ConfigManager configManager = mock(ConfigManager.class);
	final Map<String, String> saved = new HashMap<>();
	final StorageCache storage;
	final AccountTools tools;
	final ItemManager items = mock(ItemManager.class);
	final LoadoutTools loadouts;
	/** The loadout on screen, or null. */
	Loadout shown;
	boolean shareStorage = true;

	FakeAccount()
	{
		ClientThread thread = mock(ClientThread.class);
		doAnswer(i ->
		{
			((Runnable) i.getArgument(0)).run();
			return null;
		}).when(thread).invokeLater(any(Runnable.class));

		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		Player me = mock(Player.class);
		when(me.getName()).thenReturn("Test Iron");
		when(me.getCombatLevel()).thenReturn(87);
		when(me.getLocalLocation()).thenReturn(new LocalPoint(6400, 6400, -1));
		when(client.getLocalPlayer()).thenReturn(me);
		doReturn(EnumSet.of(WorldType.MEMBERS)).when(client).getWorldType();
		when(client.getRealSkillLevel(any(Skill.class))).thenReturn(70);
		when(client.getBoostedSkillLevel(any(Skill.class))).thenReturn(70);
		when(client.getBoostedSkillLevel(Skill.ATTACK)).thenReturn(75);
		when(client.getSkillExperience(any(Skill.class))).thenReturn(737_627);
		when(client.getVarbitValue(VarbitID.IRONMAN)).thenReturn(1);
		when(client.getVarbitValue(VarbitID.VARROCK_DIARY_EASY_COMPLETE)).thenReturn(1);
		when(client.getVarbitValue(VarbitID.CA_TIER_STATUS_EASY)).thenReturn(2);
		when(client.getVarbitValue(VarbitID.SLAYER_POINTS)).thenReturn(120);
		when(client.getIntStack()).thenReturn(new int[]{2}); // every quest finished
		when(client.getVarpValue(VarPlayerID.QP)).thenReturn(150);
		when(client.getVarpValue(VarPlayerID.SLAYER_COUNT)).thenReturn(42);
		when(client.getVarpValue(VarPlayerID.SLAYER_TARGET)).thenReturn(7);
		when(client.getDBRowsByValue(anyInt(), anyInt(), anyInt(), any())).thenReturn(List.of(1));
		when(client.getDBTableField(anyInt(), anyInt(), anyInt())).thenReturn(new Object[]{"Abyssal Demons"});

		item(items, WHIP, "Abyssal whip", 700_000, -1);
		item(items, SCIMITAR, "Dragon scimitar", 60_000, -1);
		item(items, COINS, "Coins", 1, -1);
		item(items, LOBSTER, "Lobster", 150, -1);
		item(items, SHARK_PLACEHOLDER, "Shark", 0, 14401);
		when(items.getItemComposition(COINS).isStackable()).thenReturn(true);
		item(items, PRAYER_4, "Prayer potion(4)", 9_000, -1);
		item(items, PRAYER_3, "Prayer potion(3)", 7_000, -1);
		item(items, GODSWORD, "Armadyl godsword", 9_000_000, -1);
		item(items, DEFENDER, "Dragon defender", 0, -1);
		when(items.canonicalize(anyInt())).thenAnswer(i -> i.getArgument(0));
		when(items.getItemStats(WHIP)).thenReturn(weapon(82, 82));
		when(items.getItemStats(SCIMITAR)).thenReturn(weapon(67, 66));

		when(items.getItemStats(GODSWORD)).thenReturn(new ItemStats(true, 1, 70, ItemEquipmentStats.builder().slot(3).isTwoHanded(true).build()));
		when(items.getItemStats(DEFENDER)).thenReturn(new ItemStats(true, 1, 0, ItemEquipmentStats.builder().slot(5).build()));

		ItemContainer worn = container(new Item(SCIMITAR, 1));
		when(worn.getItem(3)).thenReturn(new Item(SCIMITAR, 1));
		ItemContainer inventory = container(new Item(LOBSTER, 1), new Item(LOBSTER, 1), new Item(-1, 0));
		when(client.getItemContainer(InventoryID.WORN)).thenReturn(worn);
		when(client.getItemContainer(InventoryID.INV)).thenReturn(inventory);

		when(configManager.getRSProfileKey()).thenReturn("rsprofile.test");
		when(configManager.getConfiguration(anyString(), anyString(), anyString()))
			.thenAnswer(i -> saved.get(i.getArgument(1) + "/" + i.getArgument(2)));
		doAnswer(i -> saved.put(i.getArgument(1) + "/" + i.getArgument(2), i.getArgument(3)))
			.when(configManager).setConfiguration(eq(OsrsMcpConfig.GROUP), anyString(), anyString(), anyString());

		storage = new StorageCache(configManager);
		OsrsMcpConfig config = new OsrsMcpConfig()
		{
			@Override
			public boolean shareStorage()
			{
				return shareStorage;
			}
		};
		tools = new AccountTools(client, thread, items, storage, config);
		loadouts = new LoadoutTools(tools, items, loadout ->
		{
			shown = loadout;
			return "shown";
		});
	}

	/** Gives the game three combat tasks. The second one excuses groups of up to three. The last one is too new to read. */
	void addCombatTasks()
	{
		EnumComposition types = mock(EnumComposition.class);
		when(types.getStringValue(3)).thenReturn("Kill Count");
		when(types.getStringValue(6)).thenReturn("Speed");
		EnumComposition monsters = mock(EnumComposition.class);
		when(monsters.getStringValue(1)).thenReturn("Barrows");
		when(monsters.getStringValue(2)).thenReturn("The Nightmare");
		when(client.getEnum(3969)).thenReturn(types);
		when(client.getEnum(3971)).thenReturn(monsters);
		for (int tier = 3981; tier <= 3986; tier++)
		{
			EnumComposition none = mock(EnumComposition.class);
			when(none.getIntVals()).thenReturn(tier == 3981 ? new int[]{501} : tier == 3984 ? new int[]{502, 503} : new int[0]);
			when(client.getEnum(tier)).thenReturn(none);
		}
		combatTask(501, 31, "Barrows Novice", "Open the Barrows chest 10 times.", 3, 1, 0);
		combatTask(502, 32, "Nightmare (5-Scale) Speed-Trialist", "Defeat the Nightmare quickly with five players.", 6, 2, 3);
		combatTask(503, 32 * 21, "Just Like That", "Open the Barrows chest in a new way.", 6, 1, 0);
	}

	private void combatTask(int struct, int id, String name, String description, int type, int monster, int excused)
	{
		StructComposition s = mock(StructComposition.class);
		when(s.getIntValue(1306)).thenReturn(id);
		when(s.getStringValue(1308)).thenReturn(name);
		when(s.getStringValue(1309)).thenReturn(description);
		when(s.getIntValue(1311)).thenReturn(type);
		when(s.getIntValue(1312)).thenReturn(monster);
		when(s.getIntValue(1425)).thenReturn(excused);
		when(client.getStructComposition(struct)).thenReturn(s);
	}

	void openBank()
	{
		storage.update(InventoryID.BANK, container(new Item(COINS, 50_000), new Item(WHIP, 1), new Item(SHARK_PLACEHOLDER, 1)));
	}

	static ItemContainer container(Item... contents)
	{
		ItemContainer c = mock(ItemContainer.class);
		when(c.getItems()).thenReturn(contents);
		return c;
	}

	static void item(ItemManager items, int id, String name, long price, int placeholder)
	{
		ItemComposition c = mock(ItemComposition.class);
		when(c.getMembersName()).thenReturn(name);
		when(c.getNote()).thenReturn(-1);
		when(c.getPlaceholderTemplateId()).thenReturn(placeholder);
		when(items.getItemComposition(id)).thenReturn(c);
		when(items.getItemPrice(id)).thenReturn(price);
	}

	private static ItemStats weapon(int slash, int strength)
	{
		return new ItemStats(true, 1, 70, ItemEquipmentStats.builder().slot(3).aslash(slash).str(strength).build());
	}

	/** Serves the made-up account on a real port, to try with a real MCP client. */
	public static void main(String[] args) throws Exception
	{
		FakeAccount account = new FakeAccount();
		account.openBank();
		Gson gson = new Gson();
		WikiTools wiki = new WikiTools(new OkHttpClient(), gson);
		McpServer server = new McpServer(gson, () ->
		{
			List<McpTool> all = new ArrayList<>(account.tools.tools());
			all.addAll(wiki.tools());
			all.addAll(account.loadouts.tools());
			return all;
		});
		server.start(Integer.parseInt(args[0]));
		System.out.println("Serving a made-up account on " + OsrsMcpPanel.url(server.port()));
		Thread.currentThread().join();
	}
}

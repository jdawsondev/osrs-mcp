package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.runelite.api.clan.ClanID;
import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.client.hiscore.HiscoreEndpoint;
import net.runelite.client.hiscore.HiscoreManager;
import net.runelite.client.hiscore.HiscoreResult;
import net.runelite.client.hiscore.HiscoreSkill;
import net.runelite.client.hiscore.Skill;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class GroupToolsTest
{
	private static final String SYNCED = "{\"timestamp\":\"2026-12-01T00:00:00Z\",\"quests\":{\".\":0,"
		+ "\"Song of the Elves\":0,\"Regicide\":1,\"Cook's Assistant\":2},\"combat_achievements\":[32],\"levels\":{\"Agility\":70,\"Mining\":50},"
		+ "\"achievement_diaries\":{\"Varrock\":{\"Easy\":{\"complete\":true,\"tasks\":["
		+ "true,true,true,true,true,true,true,true,true,true,true,true,true,true]},\"Medium\":{\"complete\":false}}}}";

	private final FakeAccount account = new FakeAccount();
	private final HiscoreManager hiscores = mock(HiscoreManager.class);
	private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
	private boolean allowed = true;
	private String synced = SYNCED;
	private HttpServer wikiSync;
	private GroupTools tools;

	@Before
	public void start() throws Exception
	{
		wikiSync = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		wikiSync.createContext("/", ex ->
		{
			String path = ex.getRequestURI().getPath();
			requests.add(path);
			boolean known = path.equals("/player/Big Dave/STANDARD");
			byte[] body = (known ? synced : "{\"code\":\"NO_USER_DATA\"}").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(known ? 200 : 400, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		wikiSync.start();

		ClanSettings settings = mock(ClanSettings.class);
		List<ClanMember> members = Stream.of("Test Iron", "Big\u00a0Dave", "Shy Guy").map(name ->
		{
			ClanMember m = mock(ClanMember.class);
			when(m.getName()).thenReturn(name);
			return m;
		}).collect(Collectors.toList());
		when(settings.getName()).thenReturn("The Irons");
		when(settings.getMembers()).thenReturn(members);
		when(account.client.getClanSettings(ClanID.GROUP_IRONMAN)).thenReturn(settings);
		when(account.client.getIntStack()).thenReturn(new int[]{2}); // every quest finished

		when(hiscores.lookup(anyString(), eq(HiscoreEndpoint.NORMAL))).thenAnswer(i -> new HiscoreResult(i.getArgument(0),
			Map.of(HiscoreSkill.AGILITY, new Skill(1, 65, 1), HiscoreSkill.MINING, new Skill(1, 55, 1),
				HiscoreSkill.FARMING, new Skill(-1, -1, -1), HiscoreSkill.ZULRAH, new Skill(1, 12, -1))));

		tools = new GroupTools(account.tools, hiscores, new OkHttpClient(), new Gson(), new OsrsMcpConfig()
		{
			@Override
			public boolean groupLookups()
			{
				return allowed;
			}
		}, HttpUrl.get("http://127.0.0.1:" + wikiSync.getAddress().getPort() + "/player"));
	}

	@After
	public void stop()
	{
		wikiSync.stop(0);
	}

	private JsonObject call(String tool, String args) throws Exception
	{
		McpTool found = tools.tools().stream().filter(t -> t.name.equals(tool)).findFirst().orElseThrow();
		return found.handler.call(new McpTool.Args(new Gson().fromJson(args, JsonObject.class))).getAsJsonObject();
	}

	@Test
	public void listsTheGroup() throws Exception
	{
		JsonObject group = call("get_group", "{}");
		assertEquals("The Irons", group.get("group").getAsString());
		assertEquals("[\"Test Iron\",\"Big Dave\",\"Shy Guy\"]", group.get("members").toString());
	}

	@Test
	public void combinesSourcesAndAdmitsWhatIsUnknown() throws Exception
	{
		JsonObject members = call("get_group_progress", "{}").getAsJsonObject("members");
		assertEquals("live from the game", members.getAsJsonObject("Test Iron").get("quests_and_diaries_from").getAsString());

		JsonObject dave = members.getAsJsonObject("Big Dave");
		assertEquals("the higher, newer level wins", 70, dave.getAsJsonObject("levels").get("Agility").getAsInt());
		assertEquals(55, dave.getAsJsonObject("levels").get("Mining").getAsInt());
		assertFalse("unranked is not a level", dave.getAsJsonObject("levels").has("Farming"));
		assertEquals("[\"easy\"]", dave.getAsJsonObject("completed_diary_tiers").get("Varrock").toString());
		assertFalse(dave.has("missing_data"));

		JsonObject shy = members.getAsJsonObject("Shy Guy");
		assertEquals(65, shy.getAsJsonObject("levels").get("Agility").getAsInt());
		assertTrue(shy.get("missing_data").getAsString().contains("WikiSync"));
		assertFalse(shy.has("quest_totals_including_miniquests"));
	}

	@Test
	public void comparesQuests() throws Exception
	{
		JsonObject o = call("compare_group_quests", "{\"quests\":\"song of the elves, Regicide, Cook's Assistant, Nope\"}");
		JsonObject open = o.getAsJsonObject("not_finished_by_everyone");
		assertEquals("[\"Big Dave\"]", open.getAsJsonObject("Song of the Elves").get("not_started").toString());
		assertEquals("[\"Test Iron\"]", open.getAsJsonObject("Song of the Elves").get("finished").toString());
		assertEquals("[\"Big Dave\"]", open.getAsJsonObject("Regicide").get("in_progress").toString());
		assertEquals(2, open.size());
		assertEquals("[\"Cook's Assistant\"]", o.get("finished_by_everyone").toString());
		assertEquals("[\"Nope\"]", o.get("unrecognised_quest_names").toString());
		assertTrue(o.getAsJsonObject("members_with_unknown_quests").has("Shy Guy"));
	}

	@Test
	public void comparesDiaryTasks() throws Exception
	{
		when(account.client.getVarpValue(VarPlayerID.VARROCK_ACHIEVEMENT_DIARY)).thenReturn(1 << 1);
		JsonObject result = call("compare_group_diary_tasks", "{'region':'Varrock'}");
		JsonObject easy = result.getAsJsonObject("tiers").getAsJsonObject("easy").getAsJsonObject("not_done_by_everyone");
		assertEquals("{\"done\":[\"Test Iron\",\"Big Dave\"],\"unknown\":[\"Shy Guy\"]}",
			easy.get("Browse Thessalia's store.").toString());
		assertEquals("{\"not_done\":[\"Test Iron\"],\"done\":[\"Big Dave\"],\"unknown\":[\"Shy Guy\"]}",
			easy.get("Buy a newspaper.").toString());
		// WikiSync did not send the tasks of this tier.
		assertEquals("{\"not_done\":[\"Test Iron\"],\"unknown\":[\"Big Dave\",\"Shy Guy\"]}", result.getAsJsonObject("tiers")
			.getAsJsonObject("medium").getAsJsonObject("not_done_by_everyone").get("Enter the Champions' Guild.").toString());
		assertTrue(result.getAsJsonObject("members_with_unknown_diaries").get("Shy Guy").getAsString().contains("WikiSync"));
		assertThrows(McpTool.ToolException.class, () -> call("compare_group_diary_tasks", "{}"));
	}

	@Test
	public void missingDiaryDataDoesNotHideAMembersQuests() throws Exception
	{
		// WikiSync sends null for what a member has not shared.
		synced = SYNCED.replace("[true,", "[null,").replace("\"complete\":false", "\"complete\":null");
		JsonObject easy = call("compare_group_diary_tasks", "{'region':'Varrock','tier':'easy'}").getAsJsonObject("tiers")
			.getAsJsonObject("easy").getAsJsonObject("not_done_by_everyone");
		assertEquals("{\"not_done\":[\"Test Iron\"],\"unknown\":[\"Big Dave\",\"Shy Guy\"]}",
			easy.get("Browse Thessalia's store.").toString());
		assertEquals("{\"not_done\":[\"Test Iron\"],\"done\":[\"Big Dave\"],\"unknown\":[\"Shy Guy\"]}",
			easy.get("Buy a newspaper.").toString());
		assertFalse(call("compare_group_quests", "{}").getAsJsonObject("members_with_unknown_quests").has("Big Dave"));
	}

	@Test
	public void anUnreadableDiaryDoesNotHideAMembersQuests() throws Exception
	{
		synced = SYNCED.replace("\"tasks\":[", "\"tasks\":[{},");
		assertFalse(call("compare_group_quests", "{}").getAsJsonObject("members_with_unknown_quests").has("Big Dave"));
		assertTrue(call("compare_group_diary_tasks", "{'region':'Varrock'}").getAsJsonObject("members_with_unknown_diaries")
			.get("Big Dave").getAsString().contains("WikiSync"));
	}

	@Test
	public void saysHowToShareCombatTasksEvenWhenTheHiscoresHaveAProblem() throws Exception
	{
		account.addCombatTasks();
		synced = SYNCED.replace("\"combat_achievements\":[32]", "\"combat_achievements\":null");
		when(hiscores.lookup(anyString(), eq(HiscoreEndpoint.NORMAL))).thenReturn(null);
		String reason = call("compare_group_combat_tasks", "{}").getAsJsonObject("members_with_unknown_tasks")
			.get("Big Dave").getAsString();
		assertTrue(reason, reason.contains("WikiSync") && !reason.contains("hiscores"));
	}

	@Test
	public void comparesCombatTasks() throws Exception
	{
		account.addCombatTasks();
		when(account.client.getVarpValue(VarPlayerID.CA_TASK_COMPLETED_0)).thenReturn(1 << 31);
		JsonObject totals = call("compare_group_combat_tasks", "{}");
		assertEquals("{\"easy\":\"0/1\",\"medium\":\"0/0\",\"hard\":\"0/0\",\"elite\":\"1/1\",\"master\":\"0/0\",\"grandmaster\":\"0/0\"}",
			totals.getAsJsonObject("done_of_total_by_member").get("Big Dave").toString());
		assertTrue(totals.getAsJsonObject("members_with_unknown_tasks").get("Shy Guy").getAsString().contains("WikiSync"));

		JsonObject task = call("compare_group_combat_tasks", "{'tier':'elite'}").getAsJsonArray("not_done_by_everyone")
			.get(0).getAsJsonObject();
		assertEquals("Nightmare (5-Scale) Speed-Trialist", task.get("name").getAsString());
		assertEquals("[\"Big Dave\"]", task.get("done").toString());
		assertEquals("[\"Test Iron\"]", task.get("not_done").toString());
	}

	@Test
	public void remembersLookupsAndNeverSendsThePlayersOwnName() throws Exception
	{
		call("get_group_progress", "{}");
		call("compare_group_quests", "{}");
		assertEquals(2, requests.size());
		assertTrue(requests.stream().noneMatch(p -> p.contains("Test Iron")));
	}

	@Test
	public void oneMemberIncludesBossKills() throws Exception
	{
		JsonObject dave = call("get_group_progress", "{\"member\":\"big dave\"}").getAsJsonObject("members").getAsJsonObject("Big Dave");
		assertEquals(12, dave.getAsJsonObject("boss_kills").get("Zulrah").getAsInt());
	}

	@Test
	public void refusesOutsidersAndLookupsThatAreTurnedOff() throws Exception
	{
		assertThrows(McpTool.ToolException.class, () -> call("get_group_progress", "{\"member\":\"Zezima\"}"));
		allowed = false;
		McpTool.ToolException e = assertThrows(McpTool.ToolException.class, () -> call("compare_group_quests", "{}"));
		assertTrue(e.getMessage().contains("Group member lookups"));
		assertEquals(0, requests.size());
	}

	@Test
	public void hiscoreOutageIsReportedAndRetried() throws Exception
	{
		when(hiscores.lookup(eq("Big Dave"), eq(HiscoreEndpoint.NORMAL))).thenThrow(new IOException("down"));
		for (int i = 0; i < 2; i++)
		{
			JsonObject dave = call("get_group_progress", "{\"member\":\"Big Dave\"}").getAsJsonObject("members").getAsJsonObject("Big Dave");
			assertTrue(dave.get("missing_data").getAsString().contains("hiscores"));
			assertTrue(dave.has("completed_diary_tiers"));
		}
		assertEquals(2, requests.size());
	}

	@Test
	public void oneFailedHiscoreLookupIsRetried() throws Exception
	{
		when(hiscores.lookup(eq("Big Dave"), eq(HiscoreEndpoint.NORMAL))).thenThrow(new IOException("blip"))
			.thenReturn(new HiscoreResult("Big Dave", Map.of(HiscoreSkill.MINING, new Skill(1, 60, 1))));
		JsonObject dave = call("get_group_progress", "{\"member\":\"Big Dave\"}").getAsJsonObject("members").getAsJsonObject("Big Dave");
		assertFalse(dave.has("missing_data"));
		assertEquals(60, dave.getAsJsonObject("levels").get("Mining").getAsInt());
	}

	@Test
	public void oneOddReplyDoesNotHideTheOtherMembers() throws Exception
	{
		for (String odd : new String[]{"{'quests':{'Regicide':null}}", "{'quests':{'Regicide':'x'}}", "{'quests':[]}", "[]", "oops",
			"{'quests':{},'achievement_diaries':{'Varrock':{'Easy':{}}}}"})
		{
			synced = odd;
			JsonObject members = call("get_group_progress", "{}").getAsJsonObject("members");
			assertTrue(odd, members.getAsJsonObject("Big Dave").get("missing_data").getAsString().contains("WikiSync"));
			assertEquals(65, members.getAsJsonObject("Big Dave").getAsJsonObject("levels").get("Agility").getAsInt());
			assertTrue(members.getAsJsonObject("Test Iron").has("completed_diary_tiers"));
		}
	}

	@Test
	public void explainsWhenNotInAGroup()
	{
		when(account.client.getClanSettings(ClanID.GROUP_IRONMAN)).thenReturn(null);
		McpTool.ToolException e = assertThrows(McpTool.ToolException.class, () -> call("get_group", "{}"));
		assertTrue(e.getMessage().contains("not in an ironman group"));
	}
}

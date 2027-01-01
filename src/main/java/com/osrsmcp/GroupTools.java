package com.osrsmcp;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ToolException;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.runelite.client.hiscore.HiscoreEndpoint;
import net.runelite.client.hiscore.HiscoreManager;
import net.runelite.client.hiscore.HiscoreResult;
import net.runelite.client.hiscore.HiscoreSkillType;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Compares the members of the player's own ironman group. Levels come from the official hiscores.
 * Quests and diaries come from the OSRS Wiki, which has them only for players who chose to share
 * them by running the WikiSync plugin. Nobody outside the group can be looked up.
 */
class GroupTools
{
	private static final Logger log = LoggerFactory.getLogger(GroupTools.class);
	private static final HttpUrl WIKI_SYNC = HttpUrl.get("https://sync.runescape.wiki/runelite/player");
	private static final Duration KEEP = Duration.ofMinutes(5);

	private final AccountTools account;
	private final HiscoreManager hiscores;
	private final OkHttpClient http;
	private final Gson gson;
	private final OsrsMcpConfig config;
	private final HttpUrl wikiSync;
	private final Map<String, Fetched> recent = new ConcurrentHashMap<>();

	GroupTools(AccountTools account, HiscoreManager hiscores, OkHttpClient http, Gson gson, OsrsMcpConfig config)
	{
		this(account, hiscores, http, gson, config, WIKI_SYNC);
	}

	GroupTools(AccountTools account, HiscoreManager hiscores, OkHttpClient http, Gson gson, OsrsMcpConfig config,
		HttpUrl wikiSync)
	{
		this.account = account;
		this.hiscores = hiscores;
		this.http = http;
		this.gson = gson;
		this.config = config;
		this.wikiSync = wikiSync;
	}

	List<McpTool> tools()
	{
		return Arrays.asList(
			new McpTool("get_group", "Ironman group",
				"The name and members of the player's ironman group, including members who are offline.",
				false, this::group),
			new McpTool("get_group_progress", "Group members' progress",
				"Skill levels, quest totals and completed Achievement Diary tiers for each member of the player's "
					+ "ironman group, side by side. Use it for any question about what the group can do or needs.",
				true, this::progress)
				.param("member", "string", "Only this member; also adds their boss kill counts"),
			new McpTool("compare_group_quests", "Group quest comparison",
				"Which members of the player's ironman group have finished, started or not started each quest. To plan a "
					+ "quest for the group, first read its full requirement tree on the wiki, then pass every quest in it.",
				true, this::compareQuests)
				.param("quests", "string", "Comma-separated quest names; leave out for all quests"),
			new McpTool("compare_group_diary_tasks", "Group diary comparison",
				"Which members of the player's ironman group have done each Achievement Diary task in a region. Each member "
					+ "must do their own diary, but they can share items and do tasks together.",
				true, this::compareDiaryTasks)
				.param("region", "string", "The diary's region", DiaryTasks.regions()).require("region")
				.param("tier", "string", "Only this tier", DiaryTasks.TIERS),
			CombatTasks.withFilters(new McpTool("compare_group_combat_tasks", "Group combat task comparison",
				"Which members of the player's ironman group have done each Combat Achievement task. Without a filter it gives "
					+ "each member's totals by tier.",
				true, this::compareCombatTasks)));
	}

	private JsonElement group(Args args) throws Exception
	{
		return describe(account.group());
	}

	private static JsonObject describe(Group group)
	{
		JsonArray members = new JsonArray();
		group.members.forEach(members::add);
		JsonObject o = new JsonObject();
		o.addProperty("group", group.name);
		o.addProperty("you", group.self);
		o.add("members", members);
		return o;
	}

	private JsonElement progress(Args args) throws Exception
	{
		Group group = account.group();
		String wanted = args.string("member", null);
		List<String> names = group.members;
		if (wanted != null)
		{
			names = names.stream().filter(n -> n.equalsIgnoreCase(wanted)).collect(Collectors.toList());
			if (names.isEmpty())
			{
				throw new ToolException("'" + wanted + "' is not in the player's group. Members: "
					+ String.join(", ", group.members));
			}
		}

		JsonObject members = new JsonObject();
		lookUp(group, names).forEach((name, p) ->
		{
			JsonObject o = new JsonObject();
			o.addProperty("quests_and_diaries_from", p.source);
			if (p.problem != null)
			{
				o.addProperty("missing_data", p.problem);
			}
			o.add("levels", gson.toJsonTree(p.levels));
			if (p.quests != null)
			{
				JsonObject totals = new JsonObject();
				totals.addProperty("finished", count(p, Progress.FINISHED));
				totals.addProperty("in_progress", count(p, Progress.IN_PROGRESS));
				totals.addProperty("not_started", count(p, Progress.NOT_STARTED));
				o.add("quest_totals_including_miniquests", totals);
			}
			if (p.diaries != null)
			{
				JsonObject diaries = new JsonObject();
				p.diaries.forEach((region, tiers) ->
				{
					JsonArray done = new JsonArray();
					tiers.forEach((tier, complete) ->
					{
						if (complete)
						{
							done.add(tier);
						}
					});
					diaries.add(region, done);
				});
				o.add("completed_diary_tiers", diaries);
			}
			if (wanted != null)
			{
				o.add("boss_kills", gson.toJsonTree(p.bossKills));
			}
			members.add(name, o);
		});
		JsonObject o = new JsonObject();
		o.addProperty("group", group.name);
		o.addProperty("you", group.self);
		o.add("members", members);
		return o;
	}

	private static long count(Progress p, int state)
	{
		return p.quests.values().stream().filter(s -> s == state).count();
	}

	private JsonElement compareQuests(Args args) throws Exception
	{
		Group group = account.group();
		Map<String, Progress> all = lookUp(group, group.members);
		String wanted = args.string("quests", null);

		Collection<String> quests = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		all.values().stream().filter(p -> p.quests != null).forEach(p -> quests.addAll(p.quests.keySet()));
		JsonArray unknown = new JsonArray();
		if (wanted != null)
		{
			List<String> asked = Arrays.stream(wanted.split(",")).map(String::trim)
				.filter(q -> !q.isEmpty()).collect(Collectors.toList());
			asked.stream().filter(q -> !quests.contains(q)).forEach(unknown::add);
			quests.removeIf(q -> asked.stream().noneMatch(q::equalsIgnoreCase));
		}

		JsonArray everyone = new JsonArray();
		JsonObject unfinished = new JsonObject();
		String[] states = {"not_started", "in_progress", "finished"};
		for (String quest : quests)
		{
			Map<String, JsonArray> byState = new LinkedHashMap<>();
			all.forEach((name, p) ->
			{
				if (p.quests != null)
				{
					Integer state = p.quests.get(quest);
					String label = state == null || state < 0 || state > 2 ? "unknown" : states[state];
					byState.computeIfAbsent(label, k -> new JsonArray()).add(name);
				}
			});
			if (byState.size() == 1 && byState.containsKey("finished"))
			{
				everyone.add(quest);
			}
			else
			{
				unfinished.add(quest, gson.toJsonTree(byState));
			}
		}

		JsonObject missing = new JsonObject();
		all.entrySet().stream().filter(e -> e.getValue().quests == null)
			.forEach(e -> missing.addProperty(e.getKey(), e.getValue().problem));
		JsonObject o = new JsonObject();
		o.addProperty("you", group.self);
		o.add("not_finished_by_everyone", unfinished);
		o.add("finished_by_everyone", everyone);
		if (missing.size() > 0)
		{
			o.add("members_with_unknown_quests", missing);
		}
		if (unknown.size() > 0)
		{
			o.add("unrecognised_quest_names", unknown);
		}
		return o;
	}

	private JsonElement compareDiaryTasks(Args args) throws Exception
	{
		args.requiredString("region");
		String region = args.choice("region", DiaryTasks.regions());
		String only = args.choice("tier", DiaryTasks.TIERS);
		Group group = account.group();
		Map<String, Progress> all = lookUp(group, group.members);

		JsonObject tiers = new JsonObject();
		DiaryTasks.ALL.get(region).forEach((tier, tasks) ->
		{
			if (only != null && !only.equals(tier))
			{
				return;
			}
			JsonArray everyone = new JsonArray();
			JsonObject unfinished = new JsonObject();
			for (int i = 0; i < tasks.size(); i++)
			{
				Map<String, JsonArray> byState = new LinkedHashMap<>();
				for (Map.Entry<String, Progress> member : all.entrySet())
				{
					List<Boolean> done = tasks(member.getValue(), region, tier);
					// If the counts differ, the game's diary has changed, and it is not known which task is which.
					Boolean state = done.size() != tasks.size() ? null : done.get(i);
					byState.computeIfAbsent(state == null ? "unknown" : state ? "done" : "not_done", k -> new JsonArray())
						.add(member.getKey());
				}
				if (byState.size() == 1 && byState.containsKey("done"))
				{
					everyone.add(tasks.get(i).name);
				}
				else
				{
					unfinished.add(tasks.get(i).name, gson.toJsonTree(byState));
				}
			}
			JsonObject o = new JsonObject();
			o.add("not_done_by_everyone", unfinished);
			o.add("done_by_everyone", everyone);
			tiers.add(tier, o);
		});

		JsonObject missing = new JsonObject();
		all.entrySet().stream().filter(e -> e.getValue().diaryTasks == null)
			.forEach(e -> missing.addProperty(e.getKey(), whyUnknown(e.getValue())));
		JsonObject o = new JsonObject();
		o.addProperty("you", group.self);
		o.addProperty("region", region);
		o.add("tiers", tiers);
		if (missing.size() > 0)
		{
			o.add("members_with_unknown_diaries", missing);
		}
		return o;
	}

	private JsonElement compareCombatTasks(Args args) throws Exception
	{
		CombatTasks.Filter filter = new CombatTasks.Filter(args);
		List<CombatTasks.Task> tasks = filter.apply(account.combatTasks()).stream()
			.filter(CombatTasks.Task::isKnown).collect(Collectors.toList());
		Group group = account.group();
		Map<String, Progress> all = lookUp(group, group.members);
		Map<String, Progress> known = new LinkedHashMap<>(all);
		known.values().removeIf(p -> p.combatTasks == null);

		JsonObject o = new JsonObject();
		o.addProperty("you", group.self);
		if (filter.isEmpty())
		{
			JsonObject members = new JsonObject();
			known.forEach((name, p) ->
			{
				JsonObject tiers = new JsonObject();
				for (String tier : CombatTasks.TIERS)
				{
					tiers.addProperty(tier, tasks.stream().filter(t -> t.tier.equals(tier) && p.combatTasks.contains(t.id)).count()
						+ "/" + tasks.stream().filter(t -> t.tier.equals(tier)).count());
				}
				members.add(name, tiers);
			});
			o.addProperty("note", "Give a tier, type or monster to compare the tasks.");
			o.add("done_of_total_by_member", members);
		}
		else
		{
			JsonArray everyone = new JsonArray();
			JsonArray unfinished = new JsonArray();
			for (CombatTasks.Task task : tasks)
			{
				JsonArray done = new JsonArray();
				JsonArray notDone = new JsonArray();
				known.forEach((name, p) -> (p.combatTasks.contains(task.id) ? done : notDone).add(name));
				if (notDone.size() == 0 && known.size() == all.size())
				{
					everyone.add(task.name);
					continue;
				}
				JsonObject t = new JsonObject();
				t.addProperty("name", task.name);
				t.addProperty("description", task.description);
				t.addProperty("tier", task.tier);
				t.addProperty("monster", task.monster);
				t.add("done", done);
				t.add("not_done", notDone);
				unfinished.add(t);
			}
			o.add("not_done_by_everyone", unfinished);
			o.add("done_by_everyone", everyone);
		}
		JsonObject missing = new JsonObject();
		all.forEach((name, p) ->
		{
			if (p.combatTasks == null)
			{
				missing.addProperty(name, whyUnknown(p));
			}
		});
		if (missing.size() > 0)
		{
			o.add("members_with_unknown_tasks", missing);
		}
		return o;
	}

	/** Why a member's diary or combat tasks are unknown. */
	private static String whyUnknown(Progress p)
	{
		return p.wikiSyncProblem != null ? p.wikiSyncProblem
			: "WikiSync does not have this for the member. They need to log in again with the WikiSync plugin on.";
	}

	private static List<Boolean> tasks(Progress p, String region, String tier)
	{
		return p.diaryTasks == null ? List.of()
			: p.diaryTasks.getOrDefault(region, Map.of()).getOrDefault(tier, List.of());
	}

	private Map<String, Progress> lookUp(Group group, List<String> names) throws Exception
	{
		if (!config.groupLookups())
		{
			throw new ToolException("The player has not turned on group lookups. Ask them to turn on 'Group member "
				+ "lookups' in the OSRS MCP plugin settings in RuneLite, then try again. Group members: "
				+ String.join(", ", group.members));
		}
		// The player's own progress is read live; everyone else is fetched at the same time.
		Progress mine = names.contains(group.self) ? account.progress() : null;
		Map<String, Progress> ordered = new LinkedHashMap<>();
		ExecutorService threads = Executors.newCachedThreadPool(McpServer::daemonThread); // a group has at most 5 members
		try
		{
			Map<String, Future<Progress>> fetched = new HashMap<>();
			names.stream().filter(n -> !n.equals(group.self)).forEach(n -> fetched.put(n, threads.submit(() -> fetch(n))));
			for (String name : names)
			{
				ordered.put(name, name.equals(group.self) ? mine : fetched.get(name).get());
			}
		}
		finally
		{
			threads.shutdownNow();
		}
		if (mine != null && names.size() == 1)
		{
			addHiscores(group.self, mine, new ArrayList<>());
		}
		return ordered;
	}

	private Progress fetch(String name)
	{
		Fetched known = recent.get(name);
		if (known != null && known.at.plus(KEEP).isAfter(Instant.now()))
		{
			return known.progress;
		}
		Progress p = new Progress();
		List<String> problems = new ArrayList<>();
		boolean reached = addHiscores(name, p, problems);
		reached &= addWikiSync(name, p, problems);
		if (p.wikiSyncProblem != null)
		{
			problems.add(p.wikiSyncProblem);
		}
		p.problem = problems.isEmpty() ? null : String.join(" ", problems);
		if (reached)
		{
			recent.put(name, new Fetched(p, Instant.now()));
		}
		return p;
	}

	/** Returns false if the service could not be reached, so that the lookup is not remembered. */
	private boolean addHiscores(String name, Progress p, List<String> problems)
	{
		try
		{
			HiscoreResult result = lookUpHiscores(name);
			if (result == null)
			{
				problems.add("Not on the hiscores.");
				return true;
			}
			result.getSkills().forEach((skill, s) ->
			{
				if (skill.getType() == HiscoreSkillType.SKILL || skill.getType() == HiscoreSkillType.OVERALL)
				{
					p.level(skill.getName(), s.getLevel());
				}
				else if (skill.getType() == HiscoreSkillType.BOSS && s.getLevel() > 0)
				{
					p.bossKills.put(skill.getName(), (long) s.getLevel());
				}
			});
			return true;
		}
		catch (IOException e)
		{
			log.warn("Hiscore lookup failed", e);
			problems.add("The hiscores could not be reached, so levels may be slightly out of date. Trying again may help.");
			return false;
		}
	}

	private HiscoreResult lookUpHiscores(String name) throws IOException
	{
		try
		{
			return hiscores.lookup(name, HiscoreEndpoint.NORMAL);
		}
		catch (IOException e)
		{
			log.debug("Hiscore lookup failed, trying once more", e);
			return hiscores.lookup(name, HiscoreEndpoint.NORMAL);
		}
	}

	private boolean addWikiSync(String name, Progress p, List<String> problems)
	{
		Request request = new Request.Builder()
			.url(wikiSync.newBuilder().addPathSegment(name).addPathSegment("STANDARD").build())
			.header("User-Agent", "RuneLite osrs-mcp plugin")
			.build();
		try (Response response = http.newCall(request).execute())
		{
			JsonObject json = gson.fromJson(response.body().string(), JsonObject.class);
			if (json != null && json.has("code") && "NO_USER_DATA".equals(json.get("code").getAsString()))
			{
				p.wikiSyncProblem = "Quests and diaries are unknown: this member needs to install the WikiSync plugin from "
					+ "RuneLite's Plugin Hub and log in once.";
				return true;
			}
			if (!response.isSuccessful() || json == null || !json.has("quests"))
			{
				p.wikiSyncProblem = "WikiSync returned HTTP " + response.code() + ", so quests and diaries are unknown.";
				return false;
			}
			read(json, p, problems);
			return true;
		}
		catch (IOException | RuntimeException e) // whatever the reply contains, the other members can still be shown
		{
			log.warn("WikiSync lookup failed", e);
			p.wikiSyncProblem = "WikiSync could not be read, so quests and diaries are unknown.";
			return false;
		}
	}

	private static void read(JsonObject json, Progress p, List<String> problems)
	{
		Map<String, Integer> quests = Progress.questMap();
		for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("quests").entrySet())
		{
			if (e.getKey().length() > 1) // skips a stray "." entry
			{
				quests.put(e.getKey(), e.getValue().getAsInt());
			}
		}
		p.quests = quests;
		p.source = "WikiSync, last updated " + (json.has("timestamp") ? json.get("timestamp").getAsString() : "unknown");
		readPart(json, "levels", problems, part -> part.getAsJsonObject().entrySet().forEach(e -> p.level(e.getKey(), e.getValue().getAsInt())));
		readPart(json, "achievement_diaries", problems, part -> readDiaries(part.getAsJsonObject(), p, problems));
		readPart(json, "combat_achievements", problems, part ->
		{
			Set<Integer> done = new TreeSet<>();
			part.getAsJsonArray().forEach(id -> done.add(id.getAsInt()));
			p.combatTasks = done;
		});
	}

	/** Reads a part of the reply that may be missing or unreadable. The rest can still be used, and the part stays unknown. */
	private static void readPart(JsonObject json, String key, List<String> problems, Consumer<JsonElement> reader)
	{
		if (!json.has(key) || json.get(key).isJsonNull())
		{
			return;
		}
		try
		{
			reader.accept(json.get(key));
		}
		catch (RuntimeException e)
		{
			log.warn("Could not read {} from WikiSync", key, e);
			problems.add("WikiSync sent " + key.replace('_', ' ') + " that could not be read, so they are unknown.");
		}
	}

	private static void readDiaries(JsonObject json, Progress p, List<String> problems)
	{
		Map<String, Map<String, Boolean>> diaries = new LinkedHashMap<>();
		Map<String, Map<String, List<Boolean>>> diaryTasks = new LinkedHashMap<>();
		JsonArray unknown = new JsonArray();
		for (Map.Entry<String, JsonElement> region : json.entrySet())
		{
			for (String name : new String[]{"Easy", "Medium", "Hard", "Elite"})
			{
				JsonObject tier = region.getValue().getAsJsonObject().getAsJsonObject(name);
				if (tier == null)
				{
					continue;
				}
				Boolean complete = yesOrNo(tier.get("complete"));
				if (complete != null)
				{
					diaries.computeIfAbsent(region.getKey(), k -> new LinkedHashMap<>()).put(name.toLowerCase(), complete);
				}
				else
				{
					unknown.add(region.getKey() + " " + name.toLowerCase());
				}
				if (tier.has("tasks"))
				{
					List<Boolean> done = new ArrayList<>();
					tier.getAsJsonArray("tasks").forEach(task -> done.add(yesOrNo(task)));
					diaryTasks.computeIfAbsent(region.getKey(), k -> new LinkedHashMap<>()).put(name.toLowerCase(), done);
				}
			}
		}
		if (unknown.size() > 0)
		{
			problems.add("WikiSync does not know if these diary tiers are complete: " + unknown + ". The member needs to log in "
				+ "again with the WikiSync plugin on.");
		}
		p.diaries = diaries;
		p.diaryTasks = diaryTasks;
	}

	/** Null if it is unknown, which WikiSync writes as null. */
	private static Boolean yesOrNo(JsonElement e)
	{
		return e == null || e.isJsonNull() ? null : e.getAsBoolean();
	}

	private static class Fetched
	{
		final Progress progress;
		final Instant at;

		Fetched(Progress progress, Instant at)
		{
			this.progress = progress;
			this.at = at;
		}
	}

	static class Group
	{
		final String name;
		final String self;
		final List<String> members;

		Group(String name, String self, List<String> members)
		{
			this.name = name;
			this.self = self;
			this.members = members;
		}
	}
}

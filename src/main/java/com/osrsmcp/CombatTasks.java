package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ToolException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.StructComposition;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;

/** Every Combat Achievement task, from the game's own data, so that new tasks appear without an update. */
class CombatTasks
{
	static final String[] TIERS = {"easy", "medium", "hard", "elite", "master", "grandmaster"};
	static final String[] TYPES = {"stamina", "perfection", "kill count", "mechanical", "restriction", "speed"};

	/** The tasks of each of the {@link #TIERS}. */
	private static final int[] TIER_ENUMS = {3981, 3982, 3983, 3984, 3985, 3986};
	private static final int TYPE_NAMES_ENUM = 3969;
	private static final int MONSTER_NAMES_ENUM = 3971;

	private static final int ID = 1306;
	private static final int NAME = 1308;
	private static final int DESCRIPTION = 1309;
	private static final int TYPE = 1311;
	private static final int MONSTER = 1312;
	/** The size of the largest ironman group that the game excuses from the task. */
	private static final int EXCUSED_GROUP_SIZE = 1425;

	/** One bit for each task, in the order of the task ids. */
	private static final int[] DONE = {
		VarPlayerID.CA_TASK_COMPLETED_0, VarPlayerID.CA_TASK_COMPLETED_1, VarPlayerID.CA_TASK_COMPLETED_2,
		VarPlayerID.CA_TASK_COMPLETED_3, VarPlayerID.CA_TASK_COMPLETED_4, VarPlayerID.CA_TASK_COMPLETED_5,
		VarPlayerID.CA_TASK_COMPLETED_6, VarPlayerID.CA_TASK_COMPLETED_7, VarPlayerID.CA_TASK_COMPLETED_8,
		VarPlayerID.CA_TASK_COMPLETED_9, VarPlayerID.CA_TASK_COMPLETED_10, VarPlayerID.CA_TASK_COMPLETED_11,
		VarPlayerID.CA_TASK_COMPLETED_12, VarPlayerID.CA_TASK_COMPLETED_13, VarPlayerID.CA_TASK_COMPLETED_14,
		VarPlayerID.CA_TASK_COMPLETED_15, VarPlayerID.CA_TASK_COMPLETED_16, VarPlayerID.CA_TASK_COMPLETED_17,
		VarPlayerID.CA_TASK_COMPLETED_18, VarPlayerID.CA_TASK_COMPLETED_19, VarPlayerID.CA_TASK_COMPLETED_20
	};

	static class Task
	{
		final int id;
		final String name;
		final String description;
		final String tier;
		final String type;
		final String monster;

		Task(int id, String name, String description, String tier, String type, String monster)
		{
			this.id = id;
			this.name = name;
			this.description = description;
			this.tier = tier;
			this.type = type;
			this.monster = monster;
		}

		/** False for tasks added to the game after this plugin was made, if it records them in a new place. */
		boolean isKnown()
		{
			return id / 32 < DONE.length;
		}
	}

	/** Which tasks the AI asked for. */
	static class Filter
	{
		private final String tier;
		private final String type;
		private final String monster;

		Filter(Args args) throws ToolException
		{
			tier = args.choice("tier", TIERS);
			type = args.choice("type", TYPES);
			monster = args.string("monster", null);
		}

		boolean isEmpty()
		{
			return tier == null && type == null && monster == null;
		}

		List<Task> apply(List<Task> tasks) throws ToolException
		{
			List<Task> matches = tasks.stream().filter(t -> (tier == null || t.tier.equals(tier))
				&& (type == null || t.type.equalsIgnoreCase(type))
				&& (monster == null || t.monster.toLowerCase().contains(monster.toLowerCase()))).collect(Collectors.toList());
			if (matches.isEmpty())
			{
				throw new ToolException("No combat tasks match that. Monsters with tasks: "
					+ tasks.stream().map(t -> t.monster).collect(Collectors.toCollection(TreeSet::new)));
			}
			return matches;
		}
	}

	private CombatTasks()
	{
	}

	static McpTool withFilters(McpTool tool)
	{
		return tool.param("tier", "string", "Only this tier", TIERS)
			.param("type", "string", "Only this type of task", TYPES)
			.param("monster", "string", "Only monsters or activities whose name contains this");
	}

	/** The ids of the tasks that the player has done. Must be called on the client thread. */
	static Set<Integer> done(Client client)
	{
		Set<Integer> done = new TreeSet<>();
		for (int i = 0; i < DONE.length; i++)
		{
			int bits = client.getVarpValue(DONE[i]);
			for (int bit = 0; bit < 32; bit++)
			{
				if ((bits >>> bit & 1) == 1)
				{
					done.add(i * 32 + bit);
				}
			}
		}
		return done;
	}

	/** The tasks that count for the player. Must be called on the client thread. */
	static List<Task> read(Client client)
	{
		EnumComposition types = client.getEnum(TYPE_NAMES_ENUM);
		EnumComposition monsters = client.getEnum(MONSTER_NAMES_ENUM);
		int accountType = client.getVarbitValue(VarbitID.IRONMAN);
		int groupSize = accountType >= 4 && accountType <= 6 ? client.getVarbitValue(VarbitID.GIM_GROUPSIZE) : 0;
		List<Task> tasks = new ArrayList<>();
		for (int i = 0; i < TIERS.length; i++)
		{
			for (int structId : client.getEnum(TIER_ENUMS[i]).getIntVals())
			{
				StructComposition s = client.getStructComposition(structId);
				if (groupSize < 2 || groupSize > s.getIntValue(EXCUSED_GROUP_SIZE))
				{
					tasks.add(new Task(s.getIntValue(ID), s.getStringValue(NAME), s.getStringValue(DESCRIPTION), TIERS[i],
						types.getStringValue(s.getIntValue(TYPE)), monsters.getStringValue(s.getIntValue(MONSTER))));
				}
			}
		}
		return tasks;
	}

	/** The answer of the get_combat_tasks tool. */
	static JsonObject describe(Client client, Args args) throws ToolException
	{
		Filter filter = new Filter(args);
		boolean wanted = "done".equals(args.choice("status", "not_done", "done"));
		Set<Integer> done = done(client);
		List<Task> all = read(client);
		List<Task> matches = filter.isEmpty() ? all : filter.apply(all);
		List<Task> known = matches.stream().filter(Task::isKnown).collect(Collectors.toList());

		JsonObject o = new JsonObject();
		o.addProperty("points", client.getVarbitValue(VarbitID.CA_POINTS));
		o.addProperty("points_for_each_task", "easy 1, medium 2, hard 3, elite 4, master 5, grandmaster 6");
		if (known.size() < matches.size())
		{
			o.addProperty("new_tasks", (matches.size() - known.size()) + " new tasks are left out, because this version of the "
				+ "plugin cannot see if they are done. Ask the player to update OSRS MCP.");
		}
		if (filter.isEmpty())
		{
			Map<String, int[]> tiers = new LinkedHashMap<>();
			Map<String, int[]> monsters = new TreeMap<>();
			for (Task task : known)
			{
				for (int[] count : new int[][]{tiers.computeIfAbsent(task.tier, k -> new int[2]),
					monsters.computeIfAbsent(task.monster, k -> new int[2])})
				{
					count[0] += done.contains(task.id) ? 1 : 0;
					count[1]++;
				}
			}
			o.addProperty("note", "Give a tier, type or monster to list the tasks.");
			o.add("done_of_total_by_tier", counts(tiers));
			o.add("done_of_total_by_monster", counts(monsters));
			return o;
		}

		o.addProperty("tasks_done", known.stream().filter(t -> done.contains(t.id)).count());
		o.addProperty("tasks_total", known.size());
		JsonArray listed = new JsonArray();
		known.stream().filter(t -> done.contains(t.id) == wanted).forEach(t ->
		{
			JsonObject task = new JsonObject();
			task.addProperty("name", t.name);
			task.addProperty("description", t.description);
			task.addProperty("tier", t.tier);
			task.addProperty("type", t.type);
			task.addProperty("monster", t.monster);
			listed.add(task);
		});
		o.add(wanted ? "done" : "not_done", listed);
		return o;
	}

	private static JsonObject counts(Map<String, int[]> counts)
	{
		JsonObject o = new JsonObject();
		counts.forEach((name, count) -> o.addProperty(name, count[0] + "/" + count[1]));
		return o;
	}
}

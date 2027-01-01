package com.osrsmcp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.runelite.api.Client;

/**
 * Every Achievement Diary task and where the game records it, from diary-tasks.tsv. Each line has a region, a tier,
 * a marker and the task. Tasks are in the order of the game's own diary, which is also the order that WikiSync uses.
 *
 * <p>A marker is {@code player variable:bit}, or {@code varbit=value} for a task that is done once the varbit reaches
 * the value. Some have two, separated by {@code |}, because the game records ironmen separately.
 */
class DiaryTasks
{
	static final String[] TIERS = {"easy", "medium", "hard", "elite"};

	/** Region to tier to tasks. */
	static final Map<String, Map<String, List<Task>>> ALL = load();

	static class Task
	{
		final String name;
		private final String[] markers;

		Task(String name, String[] markers)
		{
			this.name = name;
			this.markers = markers;
		}

		boolean isDone(Client client)
		{
			for (String marker : markers)
			{
				String[] bit = marker.split(":");
				String[] value = marker.split("=");
				if (bit.length == 2 ? (client.getVarpValue(Integer.parseInt(bit[0])) >>> Integer.parseInt(bit[1]) & 1) == 1
					: client.getVarbitValue(Integer.parseInt(value[0])) >= Integer.parseInt(value[1]))
				{
					return true;
				}
			}
			return false;
		}
	}

	private DiaryTasks()
	{
	}

	static String[] regions()
	{
		return ALL.keySet().toArray(new String[0]);
	}

	/** Region to tier to whether each task is done. Must be called on the client thread. */
	static Map<String, Map<String, List<Boolean>>> read(Client client)
	{
		Map<String, Map<String, List<Boolean>>> done = new LinkedHashMap<>();
		ALL.forEach((region, tiers) -> tiers.forEach((tier, tasks) ->
			done.computeIfAbsent(region, k -> new LinkedHashMap<>())
				.put(tier, tasks.stream().map(t -> t.isDone(client)).collect(Collectors.toList()))));
		return done;
	}

	private static Map<String, Map<String, List<Task>>> load()
	{
		Map<String, Map<String, List<Task>>> all = new LinkedHashMap<>();
		try (BufferedReader in = new BufferedReader(new InputStreamReader(
			DiaryTasks.class.getResourceAsStream("diary-tasks.tsv"), StandardCharsets.UTF_8)))
		{
			for (String line = in.readLine(); line != null; line = in.readLine())
			{
				String[] parts = line.split("\t");
				all.computeIfAbsent(parts[0], k -> new LinkedHashMap<>()).computeIfAbsent(parts[1], k -> new ArrayList<>())
					.add(new Task(parts[3], parts[2].split("\\|")));
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return all;
	}
}

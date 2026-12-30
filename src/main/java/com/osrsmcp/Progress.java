package com.osrsmcp;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** What is known about one player's levels, quests and diaries. */
class Progress
{
	/** Quest states as WikiSync numbers them. */
	static final int NOT_STARTED = 0, IN_PROGRESS = 1, FINISHED = 2;

	final Map<String, Integer> levels = new LinkedHashMap<>();
	final Map<String, Long> bossKills = new LinkedHashMap<>();
	/** Null when unknown. */
	Map<String, Integer> quests;
	/** Region to tier to whether it is complete. Null when unknown. */
	Map<String, Map<String, Boolean>> diaries;
	/** Where quests and diaries came from, for the model to judge how current they are. */
	String source = "unknown";
	String problem;

	/** Levels never go down, so with several sources the highest is the most recent. */
	void level(String skill, int level)
	{
		if (level > 0)
		{
			levels.merge(skill, level, Math::max);
		}
	}

	static Map<String, Integer> questMap()
	{
		return new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	}
}

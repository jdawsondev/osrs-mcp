package com.osrsmcp;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Launches RuneLite with the plugin loaded; used by the "run" Gradle task. */
public class OsrsMcpPluginTest
{
	@SuppressWarnings("unchecked")
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(OsrsMcpPlugin.class);
		RuneLite.main(args);
	}
}

package com.osrsmcp.installer;

import com.osrsmcp.OsrsMcpPlugin;
import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Starts RuneLite with the plugin loaded. Run by {@link Launcher}, and by the "run" Gradle task. */
public class Client
{
	@SuppressWarnings("unchecked")
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(OsrsMcpPlugin.class);
		RuneLite.main(args);
	}
}

package com.osrsmcp;

import static org.junit.Assert.assertEquals;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.Test;

/** The version is written in three places, which must agree. */
public class VersionTest
{
	@Test
	public void versionsMatch() throws Exception
	{
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(Path.of("runelite-plugin.properties")))
		{
			properties.load(reader);
		}
		assertEquals("build.gradle", System.getProperty("projectVersion"), OsrsMcpPlugin.VERSION);
		assertEquals("runelite-plugin.properties", properties.getProperty("version"), OsrsMcpPlugin.VERSION);
	}
}

package com.osrsmcp.installer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ConnectorTest
{
	@Rule
	public TemporaryFolder folder = new TemporaryFolder();
	private Path home;
	private Path app;
	private Connector connector;

	@Before
	public void setUp()
	{
		home = folder.getRoot().toPath();
		app = home.resolve("Programs/OSRS MCP");
		connector = new Connector(home, home.resolve("Roaming"), home.resolve("Local"), app);
	}

	private Path file(String path, String text) throws Exception
	{
		Path file = home.resolve(path);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, text);
	}

	private static JsonObject json(Path file) throws Exception
	{
		return new Gson().fromJson(Files.readString(file), JsonObject.class);
	}

	private static long backups(Path file) throws Exception
	{
		try (Stream<Path> files = Files.list(file.getParent()))
		{
			return files.filter(p -> p.toString().endsWith(".bak")).count();
		}
	}

	@Test
	public void addsAndRemovesDesktopEntryKeepingOtherSettings() throws Exception
	{
		String before = "\uFEFF{\"theme\":\"dark\",\"big\":12345678901234567,\"mcpServers\":{\"other\":{\"command\":\"x\"}}}";
		Path normal = file("Roaming/Claude/claude_desktop_config.json", before);
		Path store = home.resolve("Local/Packages/Claude_abc/LocalCache/Roaming/Claude/claude_desktop_config.json");
		Files.createDirectories(store.getParent());
		Path data = file("Local/Claude-Data/claude_abc/claude_desktop_config.json", "{}");

		assertEquals("connected", connector.connectDesktop());
		for (Path p : new Path[]{normal, store, data})
		{
			JsonObject osrs = json(p).getAsJsonObject("mcpServers").getAsJsonObject("osrs");
			assertTrue(Path.of(osrs.get("command").getAsString()).startsWith(app));
			assertEquals("ClaudeDesktopBridge", osrs.getAsJsonArray("args").get(2).getAsString());
		}
		assertEquals("dark", json(normal).get("theme").getAsString());
		assertEquals("12345678901234567", json(normal).get("big").getAsString());
		assertTrue(json(normal).getAsJsonObject("mcpServers").has("other"));
		assertEquals(1, backups(normal));

		connector.connectDesktop();
		assertEquals("nothing to change the second time", 1, backups(normal));

		connector.disconnectDesktop();
		assertFalse(json(normal).getAsJsonObject("mcpServers").has("osrs"));
		assertTrue(json(normal).getAsJsonObject("mcpServers").has("other"));
	}

	@Test
	public void leavesUnreadableSettingsAndOtherPeoplesEntriesAlone() throws Exception
	{
		Path config = file("Roaming/Claude/claude_desktop_config.json", "{ not json");
		assertThrows(JsonParseException.class, connector::connectDesktop);
		assertEquals("{ not json", Files.readString(config));

		String own = "{\"mcpServers\":{\"osrs\":{\"command\":\"C:\\\\mine\\\\java.exe\"}}}";
		Files.writeString(config, own);
		connector.disconnectDesktop();
		assertEquals(own, Files.readString(config));
	}

	@Test
	public void addsAndRemovesCodexEntry() throws Exception
	{
		assertEquals("not found", connector.connectCodex());
		String before = "model = \"x\"\n\n[tui]\na = 1\n";
		Path config = file(".codex/config.toml", before);
		assertEquals("connected", connector.connectCodex());
		assertTrue(Files.readString(config).startsWith(before + "\n[mcp_servers.osrs]\nurl = "));
		assertEquals("already connected", connector.connectCodex());
		connector.disconnectCodex();
		assertEquals(before, Files.readString(config));

		for (String own : new String[]{"[mcp_servers.osrs]\nurl = \"http://elsewhere\"\n", "mcp_servers = {}\n"})
		{
			Files.writeString(config, own);
			assertTrue(connector.connectCodex().contains("by hand"));
			assertEquals(own, Files.readString(config));
		}
	}

	@Test
	public void reportsWhenClaudeDesktopIsMissing() throws Exception
	{
		assertEquals("not found", connector.connectDesktop());
	}
}

package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Runs the bridge the way Claude Desktop does: as its own Java process. */
public class ClaudeDesktopBridgeTest
{
	private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\","
		+ "\"params\":{\"protocolVersion\":\"2025-11-25\"}}";
	private static final String LIST = "{\"jsonrpc\":\"2.0\",\"id\":\"list\",\"method\":\"tools/list\"}";
	// The text holds everything that could trip up JSON scanning, and the id comes last.
	private static final String CALL = "{ \"jsonrpc\" : \"2.0\", \"method\":\"tools/call\",\"params\":{\"arguments\":"
		+ "{\"text\":\"é \\\"}],{ \\\\\",\"name\":\"decoy\"}, \"name\":\"echo\"} , \"id\": 7 }";
	private static final String MODERN = "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":\"tools/call\",\"params\":{\"name\":\"echo\","
		+ "\"arguments\":{\"text\":\"hi\"},\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\"}}}";

	@Rule
	public TemporaryFolder home = new TemporaryFolder();

	private Map<String, JsonObject> run(int port, String... messages) throws Exception
	{
		Path java = Paths.get(System.getProperty("java.home"), "bin", "java");
		File output = home.newFile();
		Process process = new ProcessBuilder(java.toString(), "-Duser.home=" + home.getRoot(), "ClaudeDesktopBridge.java",
			OsrsMcpPanel.url(port)).redirectOutput(output).redirectError(home.newFile()).start();
		process.getOutputStream().write((String.join("\n", messages) + "\n").getBytes(StandardCharsets.UTF_8));
		process.getOutputStream().close();
		assertTrue("bridge exits when Claude Desktop closes it", process.waitFor(30, TimeUnit.SECONDS));

		Map<String, JsonObject> replies = new HashMap<>();
		for (String line : Files.readAllLines(output.toPath()))
		{
			JsonObject reply = new Gson().fromJson(line, JsonObject.class);
			replies.put(reply.get("id").getAsString(), reply);
		}
		return replies;
	}

	private static String said(JsonObject reply)
	{
		return reply.getAsJsonObject("result").getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
	}

	@Test
	public void forwardsWhileOpenAndExplainsWhenClosed() throws Exception
	{
		McpServer server = new McpServer(new Gson(), () -> List.of(new McpTool("echo", "Echo", "Echoes", false, args ->
		{
			JsonObject o = new JsonObject();
			o.addProperty("said", args.requiredString("text"));
			return o;
		})));
		server.start(0);
		int port = server.port();
		Map<String, JsonObject> open;
		try
		{
			open = run(port, INITIALIZE, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", LIST, CALL, MODERN);
		}
		finally
		{
			server.stop();
		}
		assertEquals("notifications get no reply", 4, open.size());
		assertEquals("é \"}],{ \\", new Gson().fromJson(said(open.get("7")), JsonObject.class).get("said").getAsString());
		assertEquals("{\"said\":\"hi\"}", said(open.get("8")));

		Map<String, JsonObject> closed = run(port, INITIALIZE, LIST, CALL);
		assertEquals(open.get("0"), closed.get("0"));
		assertEquals(open.get("list"), closed.get("list"));
		assertTrue(closed.get("7").getAsJsonObject("result").get("isError").getAsBoolean());
		assertTrue(said(closed.get("7")).contains("RuneLite is not running"));
	}

	@Test
	public void reportsAnErrorWhenClosedAndNothingIsSaved() throws Exception
	{
		JsonObject reply = run(1, INITIALIZE).get("0");
		assertFalse(reply.has("result"));
		assertEquals(-32000, reply.getAsJsonObject("error").get("code").getAsInt());
	}
}

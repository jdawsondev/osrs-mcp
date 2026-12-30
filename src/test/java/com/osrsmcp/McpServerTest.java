package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class McpServerTest
{
	private static final String MODERN_HEADERS = "MCP-Protocol-Version: 2026-07-28\r\n";
	private static final String META = "\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\"}";

	private final Gson gson = new Gson();
	private final McpServer server = new McpServer(gson, () -> Collections.singletonList(
		new McpTool("echo", "Echo", "Echoes", false, args ->
		{
			JsonObject o = new JsonObject();
			o.addProperty("said", args.requiredString("text"));
			return o;
		}).param("text", "string", "Text").require("text")));
	private int status;

	@Before
	public void start() throws Exception
	{
		server.start(0);
	}

	@After
	public void stop()
	{
		server.stop();
	}

	/** Uses a raw socket because Java's HTTP clients refuse to set Host and Origin. */
	private JsonObject send(String method, String path, String host, String headers, String body) throws Exception
	{
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		try (Socket socket = new Socket("127.0.0.1", server.port()))
		{
			OutputStream out = socket.getOutputStream();
			out.write((method + " " + path + " HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\nContent-Length: "
				+ bytes.length + "\r\n" + headers + "\r\n").getBytes(StandardCharsets.UTF_8));
			out.write(bytes);
			out.flush();
			InputStream in = socket.getInputStream();
			String response = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			status = Integer.parseInt(response.split(" ")[1]);
			return gson.fromJson(response.substring(response.indexOf("\r\n\r\n") + 4), JsonObject.class);
		}
	}

	private JsonObject post(String headers, String body) throws Exception
	{
		return send("POST", "/mcp", "127.0.0.1:" + server.port(), "Content-Type: application/json\r\n" + headers, body);
	}

	@Test
	public void legacyHandshakeThenToolCall() throws Exception
	{
		JsonObject init = post("", "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\"}}");
		assertEquals("2025-06-18", init.getAsJsonObject("result").get("protocolVersion").getAsString());

		post("", "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
		assertEquals(202, status);

		JsonObject call = post("MCP-Protocol-Version: 2025-06-18\r\n",
			"{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"tools/call\",\"params\":{\"name\":\"echo\",\"arguments\":{\"text\":\"hé\"}}}");
		assertEquals("a", call.get("id").getAsString());
		JsonObject result = call.getAsJsonObject("result");
		assertFalse(result.get("isError").getAsBoolean());
		assertFalse(result.has("resultType"));
		assertEquals("{\"said\":\"hé\"}", result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());
	}

	@Test
	public void modernRequestsNeedNoHandshake() throws Exception
	{
		JsonObject found = post(MODERN_HEADERS + "Mcp-Method: server/discover\r\n",
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"server/discover\",\"params\":{" + META + "}}");
		assertEquals("complete", found.getAsJsonObject("result").get("resultType").getAsString());

		JsonObject list = post(MODERN_HEADERS + "Mcp-Method: tools/list\r\n",
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{" + META + "}}").getAsJsonObject("result");
		assertTrue(list.get("ttlMs").getAsInt() >= 0);
		assertEquals("echo", list.getAsJsonArray("tools").get(0).getAsJsonObject().get("name").getAsString());

		// "=?base64?ZWNobw==?=" is "echo"
		JsonObject call = post(MODERN_HEADERS + "Mcp-Method: tools/call\r\nMcp-Name: =?base64?ZWNobw==?=\r\n",
			"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"echo\",\"arguments\":{}," + META + "}}");
		assertTrue(call.getAsJsonObject("result").get("isError").getAsBoolean());
		assertEquals("complete", call.getAsJsonObject("result").get("resultType").getAsString());
	}

	@Test
	public void modernErrorsUseTheSpecifiedCodes() throws Exception
	{
		String list = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{" + META + "}}";
		assertEquals(-32020, code(post(MODERN_HEADERS, list)));
		assertEquals(400, status);
		assertEquals(-32020, code(post(MODERN_HEADERS + "Mcp-Method: tools/call\r\n", list)));
		assertEquals(-32022, code(post("MCP-Protocol-Version: 2099-01-01\r\nMcp-Method: tools/list\r\n", list.replace("2026-07-28", "2099-01-01"))));
		assertEquals(400, status);
		assertEquals(-32601, code(post(MODERN_HEADERS + "Mcp-Method: nope\r\n", list.replace("tools/list", "nope"))));
		assertEquals(404, status);
	}

	@Test
	public void webPagesAreRefused() throws Exception
	{
		String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
		String json = "Content-Type: application/json\r\n";
		send("POST", "/mcp", "evil.example:" + server.port(), json, body);
		assertEquals("DNS rebinding", 403, status);
		send("POST", "/mcp", "127.0.0.1.evil.example", json, body);
		assertEquals(403, status);
		post("Origin: https://evil.example\r\n", body);
		assertEquals(403, status);
		post("Origin: null\r\n", body);
		assertEquals(403, status);
		send("POST", "/mcp", "127.0.0.1:" + server.port(), "Content-Type: text/plain\r\n", body);
		assertEquals(415, status);
		send("GET", "/mcp", "127.0.0.1:" + server.port(), "", "");
		assertEquals(405, status);
	}

	@Test
	public void badInputIsRejectedCleanly() throws Exception
	{
		assertEquals(-32700, code(post("", "{oops")));
		assertEquals(-32600, code(post("", "[]")));
		assertEquals(-32600, code(post("", "{\"id\":1}")));
		assertEquals(-32602, code(post("", "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"nope\"}}")));
	}

	private static int code(JsonObject reply)
	{
		return reply.getAsJsonObject("error").get("code").getAsInt();
	}
}

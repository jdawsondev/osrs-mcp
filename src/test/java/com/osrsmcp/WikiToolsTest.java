package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class WikiToolsTest
{
	private final List<HttpUrl> requests = new ArrayList<>();
	private HttpServer server;
	private WikiTools wiki;
	private int status = 200;
	private String reply;

	@Before
	public void start() throws Exception
	{
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		HttpUrl url = HttpUrl.get("http://127.0.0.1:" + server.getAddress().getPort() + "/api.php");
		server.createContext("/", ex ->
		{
			requests.add(url.resolve(ex.getRequestURI().toString()));
			byte[] body = reply.getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(status, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.start();
		wiki = new WikiTools(new OkHttpClient(), new Gson(), url);
	}

	@After
	public void stop()
	{
		server.stop(0);
	}

	private JsonObject call(String tool, String args) throws Exception
	{
		McpTool found = wiki.tools().stream().filter(t -> t.name.equals(tool)).findFirst().orElseThrow();
		return found.handler.call(new McpTool.Args(new Gson().fromJson(args, JsonObject.class))).getAsJsonObject();
	}

	private String error(String tool, String args)
	{
		return assertThrows(McpTool.ToolException.class, () -> call(tool, args)).getMessage();
	}

	@Test
	public void searchesAndCleansUpTheResults() throws Exception
	{
		reply = "{'query':{'search':[{'title':'Cook\\'s Assistant','snippet':'A <span class=x>quest</span> &amp; more'}]}}";
		JsonObject hit = call("wiki_search", "{'query':'cook & bake','limit':99}").getAsJsonArray("results").get(0).getAsJsonObject();
		assertEquals("Cook's Assistant", hit.get("title").getAsString());
		assertEquals("A quest & more", hit.get("snippet").getAsString());
		assertEquals("https://oldschool.runescape.wiki/w/Cook's_Assistant", hit.get("url").getAsString());
		assertEquals("cook & bake", requests.get(0).queryParameter("srsearch"));
		assertEquals("20", requests.get(0).queryParameter("srlimit"));
	}

	@Test
	public void readsLongPagesInParts() throws Exception
	{
		String text = "a".repeat(1000) + "b".repeat(500);
		reply = "{'parse':{'title':'Vorkath','wikitext':'" + text + "','sections':[{'number':'1','line':'<i>Drops</i>'}]}}";
		JsonObject first = call("wiki_page", "{'title':'vorkath','max_chars':1}");
		assertEquals("a".repeat(1000), first.get("wikitext").getAsString());
		assertEquals("[\"1 Drops\"]", first.get("sections").toString());
		assertEquals(1000, first.get("next_offset").getAsInt());
		assertEquals(1500, first.get("total_chars").getAsInt());

		JsonObject rest = call("wiki_page", "{'title':'vorkath','max_chars':1000,'offset':1000}");
		assertEquals("b".repeat(500), rest.get("wikitext").getAsString());
		assertFalse(rest.has("next_offset"));
	}

	@Test
	public void explainsWhenTheWikiCannotAnswer()
	{
		reply = "{'error':{'info':'The page does not exist.'}}";
		assertEquals("OSRS Wiki: The page does not exist.", error("wiki_page", "{'title':'Nope'}"));
		reply = "oops";
		assertTrue(error("wiki_page", "{'title':'Nope'}").contains("Could not reach"));
		status = 503;
		assertTrue(error("wiki_search", "{'query':'x'}").contains("503"));
		server.stop(0);
		assertTrue(error("wiki_search", "{'query':'x'}").contains("Could not reach"));
	}

	@Test
	public void cutsSectionsByByteOffsetIncludingSubsections() throws Exception
	{
		// "é" is two bytes, so byte and character offsets differ.
		String text = "é intro\n==A==\none\n===B===\ntwo\n==C==\nthree";
		JsonArray sections = new Gson().fromJson("[{\"toclevel\":1,\"line\":\"A\",\"number\":\"1\",\"byteoffset\":9},"
			+ "{\"toclevel\":2,\"line\":\"<i>B</i>\",\"number\":\"1.1\",\"byteoffset\":19},"
			+ "{\"toclevel\":1,\"line\":\"C\",\"number\":\"2\",\"byteoffset\":31}]", JsonArray.class);
		assertEquals("==A==\none\n===B===\ntwo\n", WikiTools.section(text, sections, "a"));
		assertEquals("===B===\ntwo\n", WikiTools.section(text, sections, "B"));
		assertEquals("==C==\nthree", WikiTools.section(text, sections, "2"));
		assertThrows(McpTool.ToolException.class, () -> WikiTools.section(text, sections, "D"));
	}
}

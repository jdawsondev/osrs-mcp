package com.osrsmcp;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.osrsmcp.McpTool.Args;
import com.osrsmcp.McpTool.ToolException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Search and read the OSRS Wiki. Only text the model asks for is sent; no account data. */
class WikiTools
{
	private static final HttpUrl API = HttpUrl.get("https://oldschool.runescape.wiki/api.php");
	private static final int DEFAULT_CHARS = 20_000;

	private final OkHttpClient http;
	private final Gson gson;
	private final HttpUrl api;

	WikiTools(OkHttpClient http, Gson gson)
	{
		this(http, gson, API);
	}

	WikiTools(OkHttpClient http, Gson gson, HttpUrl api)
	{
		this.http = http;
		this.gson = gson;
		this.api = api;
	}

	List<McpTool> tools()
	{
		return Arrays.asList(
			new McpTool("wiki_search", "Search the OSRS Wiki",
				"Search the Old School RuneScape Wiki for items, quests, monsters, bosses, skills training and money "
					+ "making guides. Returns page titles to pass to wiki_page.", true, this::search)
				.param("query", "string", "What to look for, e.g. 'barrows gloves' or 'ranged training'").require("query")
				.param("limit", "integer", "Results to return, 1-20 (default 8)"),
			new McpTool("wiki_page", "Read an OSRS Wiki page",
				"Read an Old School RuneScape Wiki page as wikitext, including infoboxes, requirements and drop tables. "
					+ "Useful titles: '<Quest>' (its Details section has the requirements), '<Quest>/Quick guide', "
					+ "'<Boss>/Strategies', 'Pay-to-play <Skill> training', 'Optimal quest guide'. Long pages are cut "
					+ "off: read one section, or continue from next_offset.", true, this::page)
				.param("title", "string", "Page title").require("title")
				.param("section", "string", "Only this section, by its heading or number from the sections list")
				.param("offset", "integer", "Character to start from (default 0)")
				.param("max_chars", "integer", "Most characters to return, 1000-60000 (default 20000)"));
	}

	private JsonElement search(Args args) throws Exception
	{
		JsonObject reply = get(api.newBuilder()
			.addQueryParameter("action", "query")
			.addQueryParameter("list", "search")
			.addQueryParameter("srsearch", args.requiredString("query"))
			.addQueryParameter("srlimit", String.valueOf(args.integer("limit", 8, 1, 20))));

		JsonArray results = new JsonArray();
		for (JsonElement e : reply.getAsJsonObject("query").getAsJsonArray("search"))
		{
			JsonObject hit = e.getAsJsonObject();
			String title = hit.get("title").getAsString();
			JsonObject o = new JsonObject();
			o.addProperty("title", title);
			o.addProperty("snippet", plain(hit.get("snippet").getAsString()));
			o.addProperty("url", url(title));
			results.add(o);
		}
		JsonObject o = new JsonObject();
		o.add("results", results);
		return o;
	}

	private JsonElement page(Args args) throws Exception
	{
		JsonObject reply = get(api.newBuilder()
			.addQueryParameter("action", "parse")
			.addQueryParameter("page", args.requiredString("title"))
			.addQueryParameter("prop", "wikitext|sections")
			.addQueryParameter("redirects", "1"));

		JsonObject page = reply.getAsJsonObject("parse");
		JsonArray sections = page.getAsJsonArray("sections");
		String title = page.get("title").getAsString();
		String text = page.get("wikitext").getAsString();

		String wanted = args.string("section", null);
		if (wanted != null)
		{
			text = section(text, sections, wanted);
		}

		int max = args.integer("max_chars", DEFAULT_CHARS, 1000, 60_000);
		int from = Math.min(args.integer("offset", 0, 0, Integer.MAX_VALUE), text.length());
		int to = Math.min(from + max, text.length());

		JsonObject o = new JsonObject();
		o.addProperty("title", title);
		o.addProperty("url", url(title));
		if (wanted == null)
		{
			JsonArray names = new JsonArray();
			for (JsonElement s : sections)
			{
				names.add(s.getAsJsonObject().get("number").getAsString() + " " + heading(s));
			}
			o.add("sections", names);
		}
		if (to < text.length())
		{
			o.addProperty("next_offset", to);
			o.addProperty("total_chars", text.length());
		}
		o.addProperty("wikitext", text.substring(from, to));
		return o;
	}

	/** Cuts one section, with its subsections, out of a page. The wiki gives offsets in UTF-8 bytes. */
	static String section(String text, JsonArray sections, String wanted) throws ToolException
	{
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		for (int i = 0; i < sections.size(); i++)
		{
			JsonObject s = sections.get(i).getAsJsonObject();
			if (!wanted.equalsIgnoreCase(heading(s)) && !wanted.equals(s.get("number").getAsString()))
			{
				continue;
			}
			JsonElement start = s.get("byteoffset");
			if (start == null || start.isJsonNull())
			{
				throw new ToolException("That section comes from a template; read the whole page instead");
			}
			int end = bytes.length;
			for (int j = i + 1; j < sections.size(); j++)
			{
				JsonObject next = sections.get(j).getAsJsonObject();
				JsonElement offset = next.get("byteoffset");
				if (next.get("toclevel").getAsInt() <= s.get("toclevel").getAsInt()
					&& offset != null && !offset.isJsonNull())
				{
					end = offset.getAsInt();
					break;
				}
			}
			return new String(bytes, start.getAsInt(), end - start.getAsInt(), StandardCharsets.UTF_8);
		}
		throw new ToolException("No section '" + wanted + "'. Read the page without 'section' to see its sections");
	}

	private JsonObject get(HttpUrl.Builder url) throws ToolException
	{
		Request request = new Request.Builder()
			.url(url.addQueryParameter("format", "json").addQueryParameter("formatversion", "2").build())
			.header("User-Agent", "RuneLite osrs-mcp plugin")
			.build();
		try (Response response = http.newCall(request).execute())
		{
			if (!response.isSuccessful() || response.body() == null)
			{
				throw new ToolException("The OSRS Wiki returned HTTP " + response.code());
			}
			JsonObject json = gson.fromJson(response.body().string(), JsonObject.class);
			if (json.has("error"))
			{
				throw new ToolException("OSRS Wiki: " + json.getAsJsonObject("error").get("info").getAsString());
			}
			return json;
		}
		catch (IOException | JsonParseException e)
		{
			throw new ToolException("Could not reach the OSRS Wiki: " + e.getMessage());
		}
	}

	private static String heading(JsonElement section)
	{
		return plain(section.getAsJsonObject().get("line").getAsString());
	}

	private static String plain(String html)
	{
		return html.replaceAll("<[^>]*>", "").replace("&#039;", "'").replace("&quot;", "\"")
			.replace("&lt;", "<").replace("&gt;", ">").replace("&#160;", " ").replace("&amp;", "&").trim();
	}

	private static String url(String title)
	{
		return HttpUrl.get("https://oldschool.runescape.wiki/w/").newBuilder()
			.addPathSegments(title.replace(' ', '_')).build().toString();
	}
}

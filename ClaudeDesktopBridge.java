import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Connects Claude Desktop, which starts local MCP servers as programs, to the OSRS MCP plugin,
 * which serves over local HTTP. Each line on stdin is a JSON-RPC message; replies go to stdout.
 *
 * Claude Desktop starts this once at launch, often before RuneLite is open. The server's
 * description and tool list are therefore saved and reused while RuneLite is closed.
 *
 * Needs only Java 11 or newer, with nothing to compile: java ClaudeDesktopBridge.java [server URL]
 */
public class ClaudeDesktopBridge
{
	private static final List<String> CACHED = Arrays.asList("initialize", "server/discover", "tools/list");
	private static final String OFFLINE =
		"\"RuneLite is not running with the OSRS MCP plugin. Ask the player to start it, then try again.\"";

	private final HttpClient http = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
	private final PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
	private final URI server;
	private final Path cacheFile;
	/** Agreed in the initialize handshake. */
	private volatile String version;

	private ClaudeDesktopBridge(URI server, Path cacheFile)
	{
		this.server = server;
		this.cacheFile = cacheFile;
	}

	public static void main(String[] args) throws Exception
	{
		URI server = URI.create(args.length > 0 ? args[0] : "http://127.0.0.1:8787/mcp");
		Path cache = Paths.get(System.getProperty("user.home"), ".runelite", "osrs-mcp-bridge-cache.json");
		ClaudeDesktopBridge bridge = new ClaudeDesktopBridge(server, cache);

		ExecutorService executor = Executors.newCachedThreadPool();
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		for (String line; (line = in.readLine()) != null; )
		{
			String message = line.trim();
			if (message.startsWith("{"))
			{
				executor.execute(() -> bridge.handle(message));
			}
		}
		executor.shutdown();
		executor.awaitTermination(1, TimeUnit.MINUTES);
	}

	private void handle(String message)
	{
		String method = text(field(message, "method"));
		String id = field(message, "id");
		if (method == null)
		{
			return;
		}

		String reply;
		try
		{
			reply = forward(message, method);
			String result = field(reply, "result");
			if (result != null && CACHED.contains(method))
			{
				save(method, result);
			}
		}
		catch (IOException e)
		{
			System.err.println(method + ": " + e);
			reply = offline(method, id);
		}
		catch (InterruptedException e)
		{
			return;
		}

		if (id != null && !reply.isEmpty())
		{
			if (method.equals("initialize"))
			{
				version = text(field(field(reply, "result"), "protocolVersion"));
			}
			out.println(reply);
		}
	}

	private String forward(String message, String method) throws IOException, InterruptedException
	{
		String params = field(message, "params");
		String requested = text(field(field(params, "_meta"), "io.modelcontextprotocol/protocolVersion"));
		String name = text(field(params, "name"));

		HttpRequest.Builder request = HttpRequest.newBuilder(server)
			.timeout(Duration.ofMinutes(1))
			.header("Content-Type", "application/json")
			.header("Accept", "application/json, text/event-stream")
			.header("Mcp-Method", method)
			.POST(HttpRequest.BodyPublishers.ofString(message));
		if (requested != null || version != null)
		{
			request.header("MCP-Protocol-Version", requested != null ? requested : version);
		}
		if (method.equals("tools/call") && name != null)
		{
			request.header("Mcp-Name", name);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString()).body().trim();
	}

	private String offline(String method, String id)
	{
		String saved = method.equals("ping") ? "{}" : field(readCache(), method);
		if (saved == null && method.equals("tools/call"))
		{
			saved = "{\"resultType\":\"complete\",\"content\":[{\"type\":\"text\",\"text\":" + OFFLINE + "}],\"isError\":true}";
		}
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + (saved != null
			? ",\"result\":" + saved + "}"
			: ",\"error\":{\"code\":-32000,\"message\":" + OFFLINE + "}}");
	}

	private String readCache()
	{
		try
		{
			return Files.readString(cacheFile);
		}
		catch (IOException e)
		{
			return null; // nothing saved yet
		}
	}

	private synchronized void save(String method, String result)
	{
		String old = readCache();
		Map<String, String> entries = new LinkedHashMap<>();
		for (String key : CACHED)
		{
			String value = key.equals(method) ? result : field(old, key);
			if (value != null)
			{
				entries.put(key, value);
			}
		}
		StringBuilder json = new StringBuilder("{");
		entries.forEach((k, v) -> json.append(json.length() > 1 ? "," : "").append('"').append(k).append("\":").append(v));
		try
		{
			Files.createDirectories(cacheFile.getParent());
			Files.writeString(cacheFile, json.append('}'));
		}
		catch (IOException e)
		{
			System.err.println("Could not save " + cacheFile + ": " + e);
		}
	}

	/**
	 * Returns the raw JSON of one member of an object, or null if it is absent. Java has no JSON
	 * parser built in; messages here are valid JSON and are otherwise passed along untouched.
	 */
	private static String field(String object, String key)
	{
		if (object == null || !object.startsWith("{"))
		{
			return null;
		}
		int i = skipSpace(object, 1);
		while (i < object.length() && object.charAt(i) == '"')
		{
			int keyEnd = skipValue(object, i);
			int start = skipSpace(object, skipSpace(object, keyEnd) + 1); // past the colon
			int end = skipValue(object, start);
			if (object.substring(i + 1, keyEnd - 1).equals(key))
			{
				return object.substring(start, end);
			}
			i = skipSpace(object, skipSpace(object, end) + 1); // past the comma
		}
		return null;
	}

	private static int skipSpace(String s, int i)
	{
		while (i < s.length() && Character.isWhitespace(s.charAt(i)))
		{
			i++;
		}
		return i;
	}

	/** Returns the index just after the value that starts at i. */
	private static int skipValue(String s, int i)
	{
		int depth = 0;
		boolean inString = false;
		for (; i < s.length(); i++)
		{
			char c = s.charAt(i);
			if (inString)
			{
				if (c == '\\')
				{
					i++;
				}
				else if (c == '"')
				{
					inString = false;
					if (depth == 0)
					{
						return i + 1;
					}
				}
			}
			else if (c == '"')
			{
				inString = true;
			}
			else if (c == '{' || c == '[')
			{
				depth++;
			}
			else if (c == '}' || c == ']')
			{
				if (depth == 0)
				{
					return i; // end of the object around a number, true, false or null
				}
				if (--depth == 0)
				{
					return i + 1;
				}
			}
			else if (depth == 0 && (c == ',' || Character.isWhitespace(c)))
			{
				return i;
			}
		}
		return s.length();
	}

	/** Unquotes a JSON string. The names read here never contain escapes. */
	private static String text(String json)
	{
		return json != null && json.startsWith("\"") ? json.substring(1, json.length() - 1) : null;
	}
}

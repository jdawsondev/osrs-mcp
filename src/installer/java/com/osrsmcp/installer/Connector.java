package com.osrsmcp.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.JOptionPane;

/**
 * Adds the plugin's MCP server to Claude Desktop, Claude Code and Codex, or removes it again.
 * Other settings are kept, and each settings file is copied before it is changed.
 *
 * Usage: Connector connect|disconnect [--show] [desktop] [code] [codex]
 */
public class Connector
{
	private static final String URL = "http://127.0.0.1:8787/mcp";
	private static final String CONFIG = "claude_desktop_config.json";
	private static final String CODEX_ENTRY = "[mcp_servers.osrs]\nurl = \"" + URL + "\"\n";
	private static final Pattern CODEX_ANY = Pattern.compile("(?m)^\\s*(\\[\\s*mcp_servers\\s*\\.\\s*[\"']?osrs[\"']?\\s*\\]|mcp_servers\\s*[.=])");

	private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();
	private final Path home;
	private final Path roaming;
	private final Path local;
	/** Folder this program is installed in. */
	private final Path app;

	Connector(Path home, Path roaming, Path local, Path app)
	{
		this.home = home;
		this.roaming = roaming;
		this.local = local;
		this.app = app;
	}

	public static void main(String[] args)
	{
		List<String> options = Arrays.asList(args);
		Path home = Path.of(System.getProperty("user.home"));
		Path appData = home.resolve("AppData");
		Connector connector = new Connector(home, appData.resolve("Roaming"), appData.resolve("Local"),
			Path.of(System.getProperty("java.home")).getParent());

		boolean connect = options.contains("connect");
		List<String> report = new ArrayList<>();
		if (options.contains("desktop"))
		{
			report.add("Claude Desktop: " + attempt(() -> connect ? connector.connectDesktop() : connector.disconnectDesktop()));
		}
		if (options.contains("code"))
		{
			report.add("Claude Code: " + attempt(() -> connector.claudeCode(connect)));
		}
		if (options.contains("codex"))
		{
			report.add("Codex: " + attempt(() -> connect ? connector.connectCodex() : connector.disconnectCodex()));
		}

		String message = String.join("\n", report);
		System.out.println(message);
		if (options.contains("--show"))
		{
			JOptionPane.showMessageDialog(null, message + "\n\nFully quit and reopen these apps to finish.",
				"OSRS MCP", JOptionPane.INFORMATION_MESSAGE);
		}
	}

	interface Step
	{
		String run() throws Exception;
	}

	private static String attempt(Step step)
	{
		try
		{
			return step.run();
		}
		catch (JsonParseException | ClassCastException | IllegalStateException e)
		{
			return "its settings file could not be read, so it was left alone";
		}
		catch (Exception e)
		{
			return "failed (" + e.getMessage() + ")";
		}
	}

	/** Claude Desktop's settings folder depends on how it was installed. */
	private List<Path> desktopFolders() throws IOException
	{
		List<Path> folders = new ArrayList<>();
		folders.add(roaming.resolve("Claude"));
		folders.addAll(children(local.resolve("Claude-Data")));
		for (Path p : children(local.resolve("Packages")))
		{
			if (p.getFileName().toString().startsWith("Claude_"))
			{
				folders.add(p.resolve("LocalCache/Roaming/Claude"));
			}
		}
		return folders.stream().filter(Files::isDirectory).collect(Collectors.toList());
	}

	private static List<Path> children(Path folder) throws IOException
	{
		if (!Files.isDirectory(folder))
		{
			return Collections.emptyList();
		}
		try (Stream<Path> list = Files.list(folder))
		{
			return list.collect(Collectors.toList());
		}
	}

	String connectDesktop() throws IOException
	{
		JsonObject entry = new JsonObject();
		entry.addProperty("command", app.resolve("runtime/bin/java.exe").toString());
		JsonArray args = new JsonArray();
		args.add("-cp");
		args.add(app.resolve("lib/osrs-mcp.jar").toString());
		args.add("ClaudeDesktopBridge");
		entry.add("args", args);

		List<Path> folders = desktopFolders();
		for (Path folder : folders)
		{
			Path file = folder.resolve(CONFIG);
			JsonObject config = readJson(file);
			if (!config.has("mcpServers"))
			{
				config.add("mcpServers", new JsonObject());
			}
			JsonObject servers = config.getAsJsonObject("mcpServers");
			if (!entry.equals(servers.get("osrs")))
			{
				servers.add("osrs", entry);
				write(file, gson.toJson(config));
			}
		}
		return folders.isEmpty() ? "not found" : "connected";
	}

	String disconnectDesktop() throws IOException
	{
		for (Path folder : desktopFolders())
		{
			Path file = folder.resolve(CONFIG);
			JsonObject config = readJson(file);
			JsonObject servers = config.has("mcpServers") ? config.getAsJsonObject("mcpServers") : new JsonObject();
			JsonObject entry = servers.has("osrs") ? servers.getAsJsonObject("osrs") : null;
			// Leave an entry the player pointed somewhere else
			if (entry != null && entry.has("command") && Path.of(entry.get("command").getAsString()).startsWith(app))
			{
				servers.remove("osrs");
				write(file, gson.toJson(config));
			}
		}
		return "disconnected";
	}

	private JsonObject readJson(Path file) throws IOException
	{
		String text = Files.exists(file) ? Files.readString(file).replace("\uFEFF", "") : "";
		return text.isBlank() ? new JsonObject() : gson.fromJson(text, JsonObject.class);
	}

	String connectCodex() throws IOException
	{
		Path file = home.resolve(".codex/config.toml");
		if (!Files.isDirectory(file.getParent()))
		{
			return "not found";
		}
		String text = Files.exists(file) ? Files.readString(file) : "";
		if (text.contains(URL))
		{
			return "already connected";
		}
		if (CODEX_ANY.matcher(text).find())
		{
			return "has its own MCP settings, so add " + URL + " by hand";
		}
		write(file, text + (text.isEmpty() ? "" : text.endsWith("\n") ? "\n" : "\n\n") + CODEX_ENTRY);
		return "connected";
	}

	String disconnectCodex() throws IOException
	{
		Path file = home.resolve(".codex/config.toml");
		if (Files.exists(file))
		{
			String text = Files.readString(file);
			String updated = text.replaceAll("(\\r?\\n)?\\[mcp_servers\\.osrs\\]\\r?\\nurl = \"" + Pattern.quote(URL) + "\"\\r?\\n", "");
			if (!updated.equals(text))
			{
				write(file, updated);
			}
		}
		return "disconnected";
	}

	/** Claude Code rewrites its settings while it runs, so change them through its own command. */
	private String claudeCode(boolean connect) throws IOException, InterruptedException
	{
		String program = findClaudeCode();
		if (program == null)
		{
			return "not found";
		}
		String current = run(program, "mcp", "get", "osrs");
		boolean ours = current.contains(URL);
		if (connect && !ours)
		{
			run(program, "mcp", "add", "--scope", "user", "--transport", "http", "osrs", URL);
			if (!run(program, "mcp", "get", "osrs").contains(URL))
			{
				return "could not be connected; run: claude mcp add --scope user --transport http osrs " + URL;
			}
		}
		else if (!connect && ours)
		{
			run(program, "mcp", "remove", "--scope", "user", "osrs");
		}
		return connect ? "connected" : "disconnected";
	}

	private String findClaudeCode()
	{
		List<Path> folders = new ArrayList<>();
		folders.add(home.resolve(".local/bin"));
		folders.add(roaming.resolve("npm"));
		// Windows calls this "Path", and only getenv(name) ignores upper and lower case
		String path = System.getenv("PATH");
		for (String folder : (path == null ? "" : path).split(";"))
		{
			try
			{
				folders.add(Path.of(folder.replace("\"", "")));
			}
			catch (IllegalArgumentException e)
			{
				// not a usable folder name
			}
		}
		for (Path folder : folders)
		{
			for (String name : new String[]{"claude.exe", "claude.cmd"})
			{
				if (folder.isAbsolute() && Files.isRegularFile(folder.resolve(name)))
				{
					return folder.resolve(name).toString();
				}
			}
		}
		return null;
	}

	private String run(String... command) throws IOException, InterruptedException
	{
		Path output = Files.createTempFile("osrs-mcp", ".txt");
		try
		{
			Process process = new ProcessBuilder(command).directory(home.toFile())
				.redirectErrorStream(true).redirectOutput(output.toFile()).start();
			process.getOutputStream().close();
			if (!process.waitFor(45, TimeUnit.SECONDS))
			{
				process.destroyForcibly().waitFor();
				throw new IOException("it took too long to answer");
			}
			return Files.readString(output);
		}
		finally
		{
			Files.deleteIfExists(output);
		}
	}

	private static void write(Path file, String text) throws IOException
	{
		if (Files.exists(file))
		{
			String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
			Files.copy(file, file.resolveSibling(file.getFileName() + ".before-osrs-mcp-" + time + ".bak"),
				StandardCopyOption.REPLACE_EXISTING);
		}
		Path partial = file.resolveSibling(file.getFileName() + ".osrs-mcp.tmp");
		Files.writeString(partial, text);
		Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
	}
}

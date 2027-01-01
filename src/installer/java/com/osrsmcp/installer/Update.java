package com.osrsmcp.installer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** A newer release of OSRS MCP. It is only downloaded and installed if the player chooses to. */
class Update
{
	static final URI RELEASES = URI.create("https://api.github.com/repos/jdawsondev/osrs-mcp/releases?per_page=30");
	static final String DOWNLOADS = "https://github.com/jdawsondev/osrs-mcp/releases/download/";
	private static final URI RELEASES_PAGE = URI.create("https://github.com/jdawsondev/osrs-mcp/releases/latest");
	private static final String INSTALLER = "OSRS-MCP-Setup.exe";
	private static final Pattern VERSION = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){1,3}");
	private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");

	final String version;
	/** What changed in every version after the current one, newest first, as HTML. */
	final String notes;
	private final URI installer;
	private final String hash;

	private Update(String version, String notes, URI installer, String hash)
	{
		this.version = version;
		this.notes = notes;
		this.installer = installer;
		this.hash = hash;
	}

	/** The version being run, or null when not started from the installer's jar. */
	static String currentVersion()
	{
		return Update.class.getPackage().getImplementationVersion();
	}

	/** Returns the newest release if it is newer than the current version, otherwise null. Never fails. */
	static Update find(HttpClient http, URI releases, String downloads, String current)
	{
		try
		{
			HttpRequest request = HttpRequest.newBuilder(releases).timeout(Duration.ofSeconds(4)).build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200)
			{
				return null;
			}
			JsonObject newest = null;
			StringBuilder notes = new StringBuilder();
			for (JsonElement element : new Gson().fromJson(response.body(), JsonArray.class))
			{
				JsonObject release = element.getAsJsonObject();
				if (release.get("draft").getAsBoolean() || release.get("prerelease").getAsBoolean()
					|| !isNewer(version(release), current))
				{
					continue;
				}
				notes.append("<h3>Version ").append(version(release)).append("</h3>").append(html(release.get("body")));
				if (newest == null || isNewer(version(release), version(newest)))
				{
					newest = release;
				}
			}
			return newest == null ? null : of(newest, notes.toString(), downloads);
		}
		catch (Exception e)
		{
			return null; // not worth stopping the game for
		}
	}

	private static Update of(JsonObject release, String notes, String downloads)
	{
		for (JsonElement element : release.getAsJsonArray("assets"))
		{
			JsonObject file = element.getAsJsonObject();
			if (file.get("name").getAsString().equals(INSTALLER)
				&& file.has("digest") && DIGEST.matcher(file.get("digest").getAsString()).matches())
			{
				// The address is built here, so the reply cannot send the download anywhere else
				return new Update(version(release), notes,
					URI.create(downloads + "v" + version(release) + "/" + INSTALLER),
					file.get("digest").getAsString().substring("sha256:".length()));
			}
		}
		return null; // its installer has not been uploaded yet
	}

	private static String version(JsonObject release)
	{
		String tag = release.get("tag_name").getAsString();
		return tag.startsWith("v") ? tag.substring(1) : tag;
	}

	static boolean isNewer(String version, String current)
	{
		return current != null && VERSION.matcher(version).matches() && VERSION.matcher(current).matches()
			&& Arrays.compare(parts(version), parts(current)) > 0;
	}

	private static int[] parts(String version)
	{
		return Arrays.copyOf(Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray(), 4);
	}

	/** Converts the little Markdown that the release notes use. Everything else is shown as plain text. */
	static String html(JsonElement markdown)
	{
		if (markdown == null || markdown.isJsonNull())
		{
			return "";
		}
		StringBuilder html = new StringBuilder();
		boolean list = false;
		for (String line : markdown.getAsString().split("\\R"))
		{
			line = line.trim();
			// Neither helps in this window
			if (line.isEmpty() || line.startsWith("**To update:**") || line.startsWith("**Full Changelog**"))
			{
				continue;
			}
			boolean item = line.startsWith("- ") || line.startsWith("* ");
			if (item != list)
			{
				html.append(item ? "<ul>" : "</ul>");
				list = item;
			}
			String text = line.replaceFirst(item ? "^[-*] " : "^#+ ", "")
				.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
				.replaceAll("\\[([^\\]]+)]\\([^)]*\\)", "$1")
				.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>")
				.replace("`", "");
			html.append(item ? "<li>" : "<p>").append(text).append(item ? "</li>" : "</p>");
		}
		return html.append(list ? "</ul>" : "").toString();
	}

	/** Shows what is new and returns true if the player chose to update. */
	boolean offer()
	{
		JEditorPane text = new JEditorPane("text/html", "<html><body style='font-family: sans-serif; font-size: 11pt; "
			+ "margin: 0 8px'>" + notes + "</body></html>");
		text.setEditable(false);
		text.setCaretPosition(0);
		JScrollPane scroll = new JScrollPane(text);
		scroll.setPreferredSize(new Dimension(520, 300));

		JPanel panel = new JPanel(new BorderLayout(0, 10));
		panel.add(new JLabel("<html><b>OSRS MCP " + version + " is available.</b> You have version " + currentVersion()
			+ ".</html>"), BorderLayout.NORTH);
		panel.add(scroll, BorderLayout.CENTER);
		panel.add(new JLabel("<html>Updating takes about a minute, keeps your settings, and then starts RuneLite.<br>"
			+ "If Claude is open, quit it fully and reopen it afterwards.</html>"), BorderLayout.SOUTH);
		return ask(panel, "Update now", "Not now");
	}

	private static boolean ask(Object message, String yes, String no)
	{
		String[] choices = {yes, no};
		return JOptionPane.showOptionDialog(null, message, "OSRS MCP", JOptionPane.DEFAULT_OPTION,
			JOptionPane.PLAIN_MESSAGE, null, choices, yes) == 0;
	}

	/** Installing closes every program that uses these files, so RuneLite must not be open. Returns false to cancel. */
	static boolean waitUntilRuneLiteIsClosed(Path javaw)
	{
		while (isRunning(javaw))
		{
			if (!ask("RuneLite with OSRS MCP is open. Close it, then select Continue.", "Continue", "Cancel"))
			{
				return false;
			}
		}
		return true;
	}

	static boolean isRunning(Path program)
	{
		return running(program).findAny().isPresent();
	}

	private static Stream<ProcessHandle> running(Path program)
	{
		return ProcessHandle.allProcesses().filter(p -> p.pid() != ProcessHandle.current().pid())
			.filter(p -> p.info().command().filter(c -> c.equalsIgnoreCase(program.toString())).isPresent());
	}

	/** Closes the bridges that Claude Desktop keeps open, which Windows cannot always do for the installer. */
	static void closeBridges(Path java)
	{
		running(java).forEach(bridge ->
		{
			bridge.destroyForcibly();
			bridge.onExit().completeOnTimeout(null, 5, TimeUnit.SECONDS).join();
		});
	}

	/** Downloads the installer and checks it against the hash that GitHub gives for it. */
	Path download(Path folder, IntConsumer percent) throws IOException, InterruptedException
	{
		// GitHub sends downloads on to its file servers
		HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
			.followRedirects(HttpClient.Redirect.NORMAL).build();
		HttpResponse<InputStream> response = http.send(
			HttpRequest.newBuilder(installer).timeout(Duration.ofMinutes(1)).build(),
			HttpResponse.BodyHandlers.ofInputStream());
		Files.createDirectories(folder);
		Path file = folder.resolve(INSTALLER);
		try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(file))
		{
			Launcher.requireOk(response);
			long size = response.headers().firstValueAsLong("Content-Length").orElse(0);
			long done = 0;
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0; )
			{
				out.write(buffer, 0, n);
				done += n;
				if (size > 0)
				{
					percent.accept((int) (done * 100 / size));
				}
			}
		}
		if (!Launcher.matches(file, hash))
		{
			Files.delete(file);
			throw new IOException("The download did not match the hash that GitHub gives for it, so it was not used.");
		}
		return file;
	}

	/** Starts the installer, which starts RuneLite when it is done. This program must close straight after. */
	static void install(Path installer) throws IOException
	{
		new ProcessBuilder(installer.toString(), "/SILENT", "/NORESTART", "/startrunelite=1")
			.directory(installer.getParent().toFile()).start();
	}

	/** Removes the installer of an earlier update. */
	static void cleanUp(Path folder)
	{
		try
		{
			Files.deleteIfExists(folder.resolve(INSTALLER));
			Files.deleteIfExists(folder);
		}
		catch (IOException e)
		{
			// Still closing; the next start removes it
		}
	}

	static void explainFailure(Exception e) throws IOException
	{
		if (ask("The update could not be downloaded, so nothing has changed.\n\n" + e.getMessage()
			+ "\n\nYou can also download it yourself from the releases page.", "Open releases page", "Close"))
		{
			Desktop.getDesktop().browse(RELEASES_PAGE);
		}
	}
}

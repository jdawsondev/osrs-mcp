package com.osrsmcp.installer;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.awt.Desktop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.regex.Pattern;
import javax.swing.JOptionPane;

/** Tells the player when a newer version has been released. It never downloads or installs anything itself. */
class UpdateCheck
{
	static final URI LATEST = URI.create("https://api.github.com/repos/jdawsondev/osrs-mcp/releases/latest");
	private static final URI DOWNLOAD_PAGE = URI.create("https://github.com/jdawsondev/osrs-mcp/releases/latest");
	private static final Pattern VERSION = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){1,3}");

	/** The version being run, or null when not started from the installer's jar. */
	static String currentVersion()
	{
		return UpdateCheck.class.getPackage().getImplementationVersion();
	}

	/** Returns the latest version if it is newer than the current one, otherwise null. Never fails. */
	static String newerVersion(HttpClient http, URI latest, String current)
	{
		try
		{
			HttpRequest request = HttpRequest.newBuilder(latest).timeout(Duration.ofSeconds(4)).build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200)
			{
				return null;
			}
			String tag = new Gson().fromJson(response.body(), JsonObject.class).get("tag_name").getAsString();
			String version = tag.startsWith("v") ? tag.substring(1) : tag;
			return isNewer(version, current) ? version : null;
		}
		catch (Exception e)
		{
			return null; // not worth stopping the game for
		}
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

	/** Returns true if the player chose to update, after opening the download page. */
	static boolean offer(String version) throws Exception
	{
		String message = "Version " + version + " of OSRS MCP is available. You have version " + currentVersion() + "."
			+ "\n\nTo update, download the new installer, quit Claude fully, then run the installer.";
		String[] choices = {"Download", "Not now"};
		if (JOptionPane.showOptionDialog(null, message, "OSRS MCP", JOptionPane.DEFAULT_OPTION,
			JOptionPane.INFORMATION_MESSAGE, null, choices, choices[0]) != 0)
		{
			return false;
		}
		Desktop.getDesktop().browse(DOWNLOAD_PAGE);
		return true;
	}
}

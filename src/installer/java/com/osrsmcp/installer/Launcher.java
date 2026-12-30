package com.osrsmcp.installer;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Starts the RuneLite that is already installed, with this plugin loaded. Its files are checked against RuneLite's
 * published list first; if they are out of date, the normal RuneLite has to update them.
 *
 * With --check, only checks the files.
 */
public class Launcher
{
	private static final String BOOTSTRAP = "https://static.runelite.net/bootstrap.json";
	private static final String REPOSITORY = "https://repo.runelite.net/";
	private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*\\.jar");
	private static final Pattern LOGIN_VERSION =
		Pattern.compile("<artifactId>jagexauth</artifactId>\\s*<version>([0-9A-Za-z.-]+)</version>");

	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final URI bootstrapUrl;
	private final String repository;
	/** Where the normal RuneLite keeps its files. */
	private final Path runelite;
	private final Path downloads;

	Launcher(URI bootstrapUrl, String repository, Path runelite, Path downloads)
	{
		this.bootstrapUrl = bootstrapUrl;
		this.repository = repository;
		this.runelite = runelite;
		this.downloads = downloads;
	}

	static class OutdatedException extends IOException
	{
		OutdatedException()
		{
			super("RuneLite needs to update first.");
		}
	}

	public static void main(String[] args) throws Exception
	{
		boolean check = args.length > 0 && args[0].equals("--check");
		Path app = Path.of(System.getProperty("java.home")).getParent();
		Launcher launcher = new Launcher(URI.create(BOOTSTRAP), REPOSITORY,
			Path.of(System.getProperty("user.home"), ".runelite", "repository2"), app.resolve("libraries"));
		if (check)
		{
			JsonObject bootstrap = launcher.bootstrap();
			System.out.println("Verified " + launcher.files(bootstrap).size() + " files");
			return;
		}

		JFrame window = showProgress();
		try
		{
			JsonObject bootstrap = launcher.bootstrap();
			Process client = new ProcessBuilder(command(bootstrap, launcher.files(bootstrap)))
				.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			if (client.waitFor(5, TimeUnit.SECONDS) && client.exitValue() != 0)
			{
				throw new IOException("RuneLite closed straight away. Its log is in the .runelite\\logs folder.");
			}
			window.dispose();
		}
		catch (OutdatedException e)
		{
			window.dispose();
			offerUpdate();
		}
		catch (Exception e)
		{
			window.dispose();
			JOptionPane.showMessageDialog(null, "RuneLite could not be started.\n\n" + e.getMessage()
				+ "\n\nCheck your internet connection and try again.", "OSRS MCP", JOptionPane.ERROR_MESSAGE);
			System.exit(1);
		}
	}

	/** The normal RuneLite updates itself whenever it starts. */
	private static void offerUpdate() throws IOException
	{
		String message = "RuneLite needs to update first.\n\nOpen the normal RuneLite, wait for its window to appear,"
			+ "\nclose it, then start RuneLite with OSRS MCP again.";
		Path program = Path.of(System.getProperty("user.home"), "AppData", "Local", "RuneLite", "RuneLite.exe");
		if (!Files.exists(program))
		{
			JOptionPane.showMessageDialog(null, message, "OSRS MCP", JOptionPane.INFORMATION_MESSAGE);
		}
		else if (JOptionPane.showOptionDialog(null, message, "OSRS MCP", JOptionPane.DEFAULT_OPTION,
			JOptionPane.INFORMATION_MESSAGE, null, new String[]{"Open RuneLite", "Cancel"}, "Open RuneLite") == 0)
		{
			new ProcessBuilder(program.toString()).start();
		}
		System.exit(0);
	}

	private static JFrame showProgress() throws Exception
	{
		JFrame[] window = new JFrame[1];
		SwingUtilities.invokeAndWait(() ->
		{
			JProgressBar bar = new JProgressBar();
			bar.setIndeterminate(true);
			bar.setStringPainted(true);
			bar.setString("Starting RuneLite...");
			bar.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
			window[0] = new JFrame("RuneLite with OSRS MCP");
			window[0].setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
			window[0].add(bar);
			window[0].setSize(380, 110);
			window[0].setLocationRelativeTo(null);
			window[0].setVisible(true);
		});
		return window[0];
	}

	JsonObject bootstrap() throws IOException, InterruptedException
	{
		return new Gson().fromJson(getText(bootstrapUrl), JsonObject.class);
	}

	/** Returns the files to put on the classpath: the installed RuneLite, and the Jagex account sign-in helper. */
	List<Path> files(JsonObject bootstrap) throws IOException, InterruptedException
	{
		List<Path> files = new ArrayList<>();
		String login = null;
		for (JsonElement element : bootstrap.getAsJsonArray("artifacts"))
		{
			JsonObject artifact = element.getAsJsonObject();
			if (!isForThisComputer(artifact))
			{
				continue;
			}
			String name = artifact.get("name").getAsString();
			String url = artifact.get("path").getAsString();
			requireExpected(name, url);
			Path file = runelite.resolve(name);
			if (!matches(file, "SHA-256", artifact.get("hash").getAsString()))
			{
				throw new OutdatedException();
			}
			files.add(file);

			if (name.startsWith("client-"))
			{
				// The sign-in helper is a dependency of the client, but the normal RuneLite does not include it
				Matcher version = LOGIN_VERSION.matcher(getText(URI.create(url.replaceAll("\\.jar$", ".pom"))));
				if (version.find())
				{
					login = repository + "net/runelite/jagexauth/" + version.group(1) + "/jagexauth-" + version.group(1) + ".jar";
				}
			}
		}
		if (login == null)
		{
			throw new IOException("RuneLite has changed. Look for a newer version of OSRS MCP.");
		}
		files.add(signInHelper(login));
		return files;
	}

	private void requireExpected(String name, String url) throws IOException
	{
		if (!FILE_NAME.matcher(name).matches() || !url.startsWith(repository))
		{
			throw new IOException("Unexpected file: " + name);
		}
	}

	private static boolean isForThisComputer(JsonObject artifact)
	{
		if (!artifact.has("platform") || artifact.get("platform").isJsonNull())
		{
			return true;
		}
		for (JsonElement element : artifact.getAsJsonArray("platform"))
		{
			JsonObject platform = element.getAsJsonObject();
			if (platform.get("name").getAsString().equals("win")
				&& (!platform.has("arch") || platform.get("arch").getAsString().equals(System.getProperty("os.arch"))))
			{
				return true;
			}
		}
		return false;
	}

	private Path signInHelper(String url) throws IOException, InterruptedException
	{
		String name = url.substring(url.lastIndexOf('/') + 1);
		requireExpected(name, url);
		String hash = getText(URI.create(url + ".sha1")).trim();
		Path file = downloads.resolve(name);
		if (matches(file, "SHA-1", hash))
		{
			return file;
		}
		Files.createDirectories(downloads);
		Path partial = Files.createTempFile(downloads, "download", ".part");
		try
		{
			requireOk(http.send(request(URI.create(url)), HttpResponse.BodyHandlers.ofFile(partial)));
			if (!matches(partial, "SHA-1", hash))
			{
				throw new IOException(name + " did not match its published hash, so it was not used.");
			}
			return Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
		}
		finally
		{
			Files.deleteIfExists(partial);
		}
	}

	private static boolean matches(Path file, String algorithm, String hash) throws IOException
	{
		return Files.exists(file) && hash(file, algorithm).equalsIgnoreCase(hash);
	}

	private String getText(URI url) throws IOException, InterruptedException
	{
		HttpResponse<String> response = http.send(request(url), HttpResponse.BodyHandlers.ofString());
		requireOk(response);
		return response.body();
	}

	private static HttpRequest request(URI url)
	{
		return HttpRequest.newBuilder(url).timeout(Duration.ofMinutes(2)).build();
	}

	private static void requireOk(HttpResponse<?> response) throws IOException
	{
		if (response.statusCode() != 200)
		{
			throw new IOException(response.uri() + " answered " + response.statusCode());
		}
	}

	private static String hash(Path file, String algorithm) throws IOException
	{
		try (InputStream in = Files.newInputStream(file))
		{
			MessageDigest digest = MessageDigest.getInstance(algorithm);
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0; )
			{
				digest.update(buffer, 0, n);
			}
			return String.format("%0" + digest.getDigestLength() * 2 + "x", new BigInteger(1, digest.digest()));
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static List<String> command(JsonObject bootstrap, List<Path> files) throws Exception
	{
		Path plugin = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		List<String> classpath = new ArrayList<>(Collections.singletonList(plugin.toString()));
		files.forEach(f -> classpath.add(f.toString()));

		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "javaw.exe").toString());
		bootstrap.getAsJsonArray("clientJvm17Arguments").forEach(a -> command.add(a.getAsString()));
		// RuneLite loads plugins from outside the Plugin Hub, and shows Jagex account sign-in, only in developer mode
		Collections.addAll(command, "-ea", "-cp", String.join(File.pathSeparator, classpath),
			Client.class.getName(), "--developer-mode");
		return command;
	}
}

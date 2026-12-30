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
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Downloads the current RuneLite from RuneLite's own servers, checks every file against its
 * published hash, and starts it with this plugin loaded. No RuneLite or game code is bundled.
 *
 * With --check, downloads and verifies without starting the game.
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
	private final Path libraries;

	Launcher(URI bootstrapUrl, String repository, Path libraries)
	{
		this.bootstrapUrl = bootstrapUrl;
		this.repository = repository;
		this.libraries = libraries;
	}

	static class Download
	{
		final String name;
		final URI url;
		final String algorithm;
		final String hash;

		Download(String name, URI url, String algorithm, String hash)
		{
			this.name = name;
			this.url = url;
			this.algorithm = algorithm;
			this.hash = hash;
		}
	}

	public static void main(String[] args) throws Exception
	{
		boolean check = args.length > 0 && args[0].equals("--check");
		Path app = Path.of(System.getProperty("java.home")).getParent();
		Launcher launcher = new Launcher(URI.create(BOOTSTRAP), REPOSITORY, app.resolve("libraries"));
		if (check)
		{
			JsonObject bootstrap = launcher.bootstrap();
			System.out.println("Verified " + launcher.update(bootstrap).size() + " files");
			return;
		}

		JFrame window = showProgress();
		try
		{
			JsonObject bootstrap = launcher.bootstrap();
			Process client = new ProcessBuilder(command(bootstrap, launcher.update(bootstrap)))
				.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			if (client.waitFor(5, TimeUnit.SECONDS) && client.exitValue() != 0)
			{
				throw new IOException("RuneLite closed straight away. Its log is in the .runelite\\logs folder.");
			}
			window.dispose();
		}
		catch (Exception e)
		{
			window.dispose();
			JOptionPane.showMessageDialog(null, "RuneLite could not be started.\n\n" + e.getMessage()
				+ "\n\nCheck your internet connection and try again.", "OSRS MCP", JOptionPane.ERROR_MESSAGE);
			System.exit(1);
		}
	}

	private static JFrame showProgress() throws Exception
	{
		JFrame[] window = new JFrame[1];
		SwingUtilities.invokeAndWait(() ->
		{
			JProgressBar bar = new JProgressBar();
			bar.setIndeterminate(true);
			bar.setStringPainted(true);
			bar.setString("Getting the latest RuneLite...");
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

	/** Brings the libraries folder up to date and returns the files to put on the classpath. */
	List<Path> update(JsonObject bootstrap) throws IOException, InterruptedException
	{
		List<Download> downloads = downloads(bootstrap);
		Files.createDirectories(libraries);
		List<Path> files = new ArrayList<>();
		for (Download download : downloads)
		{
			files.add(fetch(download));
		}

		// Drop files from older RuneLite versions
		try (Stream<Path> existing = Files.list(libraries))
		{
			for (Path old : existing.filter(p -> !files.contains(p)).collect(Collectors.toList()))
			{
				try
				{
					Files.deleteIfExists(old);
				}
				catch (IOException e)
				{
					// still in use by another RuneLite window; removed next time
				}
			}
		}
		return files;
	}

	private List<Download> downloads(JsonObject bootstrap) throws IOException, InterruptedException
	{
		List<Download> downloads = new ArrayList<>();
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
			downloads.add(download(name, url, "SHA-256", artifact.get("hash").getAsString()));

			if (name.startsWith("client-"))
			{
				// The Jagex account sign-in helper is a dependency of the client, but not in this list
				Matcher version = LOGIN_VERSION.matcher(getText(URI.create(url.replaceAll("\\.jar$", ".pom"))));
				if (version.find())
				{
					String v = version.group(1);
					login = repository + "net/runelite/jagexauth/" + v + "/jagexauth-" + v + ".jar";
				}
			}
		}
		if (login == null)
		{
			throw new IOException("RuneLite's download list has changed. Look for a newer version of OSRS MCP.");
		}
		downloads.add(download(login.substring(login.lastIndexOf('/') + 1), login, "SHA-1",
			getText(URI.create(login + ".sha1")).trim()));
		return downloads;
	}

	private Download download(String name, String url, String algorithm, String hash) throws IOException
	{
		if (!FILE_NAME.matcher(name).matches() || !url.startsWith(repository))
		{
			throw new IOException("Unexpected download: " + name);
		}
		return new Download(name, URI.create(url), algorithm, hash);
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

	private Path fetch(Download download) throws IOException, InterruptedException
	{
		Path file = libraries.resolve(download.name);
		if (Files.exists(file) && hash(file, download.algorithm).equalsIgnoreCase(download.hash))
		{
			return file;
		}
		Path partial = Files.createTempFile(libraries, "download", ".part");
		try
		{
			HttpResponse<Path> response = http.send(request(download.url), HttpResponse.BodyHandlers.ofFile(partial));
			requireOk(response);
			if (!hash(partial, download.algorithm).equalsIgnoreCase(download.hash))
			{
				throw new IOException(download.name + " did not match its published hash, so it was not used.");
			}
			return Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
		}
		finally
		{
			Files.deleteIfExists(partial);
		}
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

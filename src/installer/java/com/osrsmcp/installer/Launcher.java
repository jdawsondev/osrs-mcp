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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Starts the RuneLite that is already installed, with this plugin loaded. Its files are checked against RuneLite's
 * signed list first; if they are out of date, the normal RuneLite has to update them.
 *
 * With --check, only checks the files.
 */
public class Launcher
{
	private static final String BOOTSTRAP = "https://static.runelite.net/bootstrap.json";
	private static final String REPOSITORY = "https://repo.runelite.net/";
	private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*\\.jar");
	/** The Jagex account sign-in helper, which the normal RuneLite does not include. It handles logins, so it is pinned. */
	private static final String SIGN_IN = "net/runelite/jagexauth/0.3/jagexauth-0.3.jar";
	private static final String SIGN_IN_HASH = "36048b7c23726906bd2cba4318ab56a4d9d330a7392ce5fd63910379d941ad18";

	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final URI bootstrapUrl;
	private final String repository;
	/** Where the normal RuneLite keeps its files. */
	private final Path runelite;
	private final Path downloads;
	private final PublicKey runeliteKey;
	private final String signInHash;

	Launcher(URI bootstrapUrl, String repository, Path runelite, Path downloads, PublicKey runeliteKey, String signInHash)
	{
		this.bootstrapUrl = bootstrapUrl;
		this.repository = repository;
		this.runelite = runelite;
		this.downloads = downloads;
		this.runeliteKey = runeliteKey;
		this.signInHash = signInHash;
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
			Path.of(System.getProperty("user.home"), ".runelite", "repository2"), app.resolve("libraries"),
			runeliteKey(), SIGN_IN_HASH);
		if (check)
		{
			JsonObject bootstrap = launcher.bootstrap();
			System.out.println("Verified " + launcher.files(bootstrap).size() + " files");
			return;
		}

		UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		Path updates = app.resolve("update");
		Update.cleanUp(updates);
		JProgressBar bar = new JProgressBar();
		JFrame window = showProgress(bar);
		try
		{
			// First, so that a new version can still be installed if this one can no longer start RuneLite
			Update update = Update.find(launcher.http, Update.RELEASES, Update.DOWNLOADS, Update.currentVersion());
			if (offerUpdate(update, window, bar, updates))
			{
				System.exit(0);
			}
			JsonObject bootstrap = launcher.bootstrap();
			List<Path> files = launcher.files(bootstrap);
			Process client = new ProcessBuilder(command(bootstrap, files))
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
			askToUpdateRuneLite();
		}
		catch (Exception e)
		{
			window.dispose();
			JOptionPane.showMessageDialog(null, "RuneLite could not be started.\n\n" + e.getMessage()
				+ "\n\nCheck your internet connection and try again.", "OSRS MCP", JOptionPane.ERROR_MESSAGE);
			System.exit(1);
		}
	}

	/** Returns true if the installer of a newer version was started. */
	private static boolean offerUpdate(Update update, JFrame window, JProgressBar bar, Path folder) throws IOException
	{
		if (update == null)
		{
			return false;
		}
		window.setVisible(false);
		boolean started = false;
		if (update.offer() && Update.waitUntilRuneLiteIsClosed(Path.of(System.getProperty("java.home"), "bin", "javaw.exe")))
		{
			window.setVisible(true);
			SwingUtilities.invokeLater(() ->
			{
				bar.setIndeterminate(false);
				bar.setString("Downloading OSRS MCP " + update.version + "...");
			});
			try
			{
				Path installer = update.download(folder,
					percent -> SwingUtilities.invokeLater(() -> bar.setValue(percent)));
				Update.closeBridges(Path.of(System.getProperty("java.home"), "bin", "java.exe"));
				Update.install(installer);
				started = true;
			}
			catch (Exception e)
			{
				window.setVisible(false);
				Update.explainFailure(e);
			}
			SwingUtilities.invokeLater(() ->
			{
				bar.setIndeterminate(true);
				bar.setString("Starting RuneLite...");
			});
		}
		window.setVisible(!started);
		return started;
	}

	/** The normal RuneLite updates itself whenever it starts. */
	private static void askToUpdateRuneLite() throws IOException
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

	private static JFrame showProgress(JProgressBar bar) throws Exception
	{
		JFrame[] window = new JFrame[1];
		SwingUtilities.invokeAndWait(() ->
		{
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

	/** Fetches RuneLite's list of files and start-up options, which RuneLite signs. */
	JsonObject bootstrap() throws IOException, InterruptedException, GeneralSecurityException
	{
		byte[] list = get(bootstrapUrl);
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initVerify(runeliteKey);
		signature.update(list);
		if (!signature.verify(get(URI.create(bootstrapUrl + ".sha256"))))
		{
			throw new SignatureException("RuneLite's file list did not have the expected signature, so it was not used."
				+ "\nIf this keeps happening, look for a newer version of OSRS MCP.");
		}
		return new Gson().fromJson(new String(list, StandardCharsets.UTF_8), JsonObject.class);
	}

	private static PublicKey runeliteKey() throws IOException, GeneralSecurityException
	{
		try (InputStream in = Launcher.class.getResourceAsStream("runelite.crt"))
		{
			return CertificateFactory.getInstance("X.509").generateCertificate(in).getPublicKey();
		}
	}

	/** Returns the files to put on the classpath: the installed RuneLite, and the Jagex account sign-in helper. */
	List<Path> files(JsonObject bootstrap) throws IOException, InterruptedException
	{
		List<Path> files = new ArrayList<>();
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
			if (!matches(file, artifact.get("hash").getAsString()))
			{
				throw new OutdatedException();
			}
			files.add(file);
		}
		files.add(signInHelper());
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

	private Path signInHelper() throws IOException, InterruptedException
	{
		String name = SIGN_IN.substring(SIGN_IN.lastIndexOf('/') + 1);
		Path file = downloads.resolve(name);
		if (matches(file, signInHash))
		{
			return file;
		}
		Files.createDirectories(downloads);
		Path partial = Files.createTempFile(downloads, "download", ".part");
		try
		{
			requireOk(http.send(request(URI.create(repository + SIGN_IN)), HttpResponse.BodyHandlers.ofFile(partial)));
			if (!matches(partial, signInHash))
			{
				throw new IOException(name + " did not match its known hash, so it was not used.");
			}
			return Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
		}
		finally
		{
			Files.deleteIfExists(partial);
		}
	}

	static boolean matches(Path file, String hash) throws IOException
	{
		return Files.exists(file) && hash(file).equalsIgnoreCase(hash);
	}

	private byte[] get(URI url) throws IOException, InterruptedException
	{
		HttpResponse<byte[]> response = http.send(request(url), HttpResponse.BodyHandlers.ofByteArray());
		requireOk(response);
		return response.body();
	}

	private static HttpRequest request(URI url)
	{
		return HttpRequest.newBuilder(url).timeout(Duration.ofMinutes(2)).build();
	}

	static void requireOk(HttpResponse<?> response) throws IOException
	{
		if (response.statusCode() != 200)
		{
			throw new IOException(response.uri() + " answered " + response.statusCode());
		}
	}

	private static String hash(Path file) throws IOException
	{
		try (InputStream in = Files.newInputStream(file))
		{
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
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

package com.osrsmcp.installer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.SignatureException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LauncherTest
{
	@Rule
	public TemporaryFolder folder = new TemporaryFolder();
	private final Map<String, String> files = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
	private KeyPair keys;
	private byte[] signature;
	private HttpServer server;
	private String repo;
	private Path runelite;
	private Path downloads;
	private Launcher launcher;

	@Before
	public void start() throws Exception
	{
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keys = generator.generateKeyPair();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", ex ->
		{
			String path = ex.getRequestURI().getPath().substring(1);
			requests.add(path);
			boolean signed = path.equals("bootstrap.json.sha256");
			byte[] body = signed ? signature : files.getOrDefault(path, "missing").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(signed || files.containsKey(path) ? 200 : 404, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.start();
		repo = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
		runelite = folder.newFolder("repository2").toPath();
		downloads = folder.getRoot().toPath().resolve("libraries");
		launcher = new Launcher(URI.create(repo + "bootstrap.json"), repo, runelite, downloads, keys.getPublic(), hash("SHA-256", "login"));

		Files.writeString(runelite.resolve("client-1.jar"), "client");
		Files.writeString(runelite.resolve("win.jar"), "windows");
		files.put("net/runelite/jagexauth/0.3/jagexauth-0.3.jar", "login");
	}

	@After
	public void stop()
	{
		server.stop(0);
	}

	private static String hash(String algorithm, String text) throws Exception
	{
		byte[] digest = MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8));
		return String.format("%0" + digest.length * 2 + "x", new BigInteger(1, digest));
	}

	private String artifact(String name, String url, String content, String extra) throws Exception
	{
		return "{\"name\":\"" + name + "\",\"path\":\"" + url + "\",\"hash\":\"" + hash("SHA-256", content) + "\"" + extra + "}";
	}

	private JsonObject bootstrap(String... more) throws Exception
	{
		String all = artifact("client-1.jar", repo + "client-1.jar", "client", "")
			+ "," + artifact("win.jar", repo + "win.jar", "windows", ",\"platform\":[{\"name\":\"win\"}]")
			+ "," + artifact("mac.jar", repo + "mac.jar", "mac", ",\"platform\":[{\"name\":\"macos\"}]")
			+ "," + artifact("arm.jar", repo + "arm.jar", "arm", ",\"platform\":[{\"name\":\"win\",\"arch\":\"pdp11\"}]");
		for (String s : more)
		{
			all += "," + s;
		}
		return new Gson().fromJson("{\"artifacts\":[" + all + "]}", JsonObject.class);
	}

	@Test
	public void usesTheInstalledRuneLiteAndOnlyFetchesTheSignInHelper() throws Exception
	{
		List<Path> found = launcher.files(bootstrap());
		assertEquals(List.of(runelite.resolve("client-1.jar"), runelite.resolve("win.jar"),
			downloads.resolve("jagexauth-0.3.jar")), found);
		assertFalse(requests.stream().anyMatch(r -> r.endsWith("client-1.jar") || r.endsWith("win.jar")));

		requests.clear();
		launcher.files(bootstrap());
		assertFalse("the helper is only fetched once", requests.stream().anyMatch(r -> r.endsWith(".jar")));
	}

	@Test
	public void asksForAnUpdateWhenRuneLiteIsOutOfDateOrNeverOpened() throws Exception
	{
		Files.writeString(runelite.resolve("win.jar"), "older");
		assertThrows(Launcher.OutdatedException.class, () -> launcher.files(bootstrap()));
		assertEquals("older", Files.readString(runelite.resolve("win.jar")));
		Files.delete(runelite.resolve("win.jar"));
		assertThrows(Launcher.OutdatedException.class, () -> launcher.files(bootstrap()));
	}

	@Test
	public void refusesASignInHelperThatDoesNotMatchItsHash() throws Exception
	{
		files.put("net/runelite/jagexauth/0.3/jagexauth-0.3.jar", "tampered");
		IOException e = assertThrows(IOException.class, () -> launcher.files(bootstrap()));
		assertTrue(e.getMessage().contains("hash"));
		assertFalse(Files.exists(downloads.resolve("jagexauth-0.3.jar")));
	}

	@Test
	public void onlyTrustsAFileListThatRuneLiteSigned() throws Exception
	{
		String list = bootstrap().toString();
		files.put("bootstrap.json", list);
		Signature signer = Signature.getInstance("SHA256withRSA");
		signer.initSign(keys.getPrivate());
		signer.update(list.getBytes(StandardCharsets.UTF_8));
		signature = signer.sign();
		assertEquals(bootstrap(), launcher.bootstrap());

		files.put("bootstrap.json", list.replace("client-1.jar", "client-2.jar"));
		assertThrows(SignatureException.class, launcher::bootstrap);
	}

	@Test
	public void refusesOtherServersAndOddFileNames() throws Exception
	{
		for (String odd : new String[]{artifact("x.jar", "http://example.com/x.jar", "x", ""), artifact("../x.jar", repo + "x.jar", "x", "")})
		{
			IOException e = assertThrows(IOException.class, () -> launcher.files(bootstrap(odd)));
			assertTrue(e.getMessage().contains("Unexpected"));
		}
	}
}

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
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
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
	private HttpServer server;
	private String repo;
	private Path libraries;
	private Launcher launcher;

	@Before
	public void start() throws Exception
	{
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", ex ->
		{
			String path = ex.getRequestURI().getPath().substring(1);
			requests.add(path);
			byte[] body = files.getOrDefault(path, "missing").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(files.containsKey(path) ? 200 : 404, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.start();
		repo = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
		libraries = folder.getRoot().toPath().resolve("libraries");
		launcher = new Launcher(URI.create(repo + "bootstrap.json"), repo, libraries);

		files.put("client-1.jar", "client");
		files.put("client-1.pom", "<dependency><artifactId>jagexauth</artifactId>\n <version>0.3</version></dependency>");
		files.put("win.jar", "windows");
		files.put("net/runelite/jagexauth/0.3/jagexauth-0.3.jar", "login");
		files.put("net/runelite/jagexauth/0.3/jagexauth-0.3.jar.sha1", hash("SHA-1", "login") + "\n");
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
	public void downloadsOnceAndRemovesOldFiles() throws Exception
	{
		Files.createDirectories(libraries);
		Files.writeString(libraries.resolve("client-0.jar"), "old");
		List<String> names = launcher.update(bootstrap()).stream().map(p -> p.getFileName().toString()).collect(Collectors.toList());
		assertEquals(List.of("client-1.jar", "win.jar", "jagexauth-0.3.jar"), names);
		assertFalse(Files.exists(libraries.resolve("client-0.jar")));

		requests.clear();
		launcher.update(bootstrap());
		assertFalse(requests.contains("client-1.jar"));

		Files.writeString(libraries.resolve("win.jar"), "damaged");
		launcher.update(bootstrap());
		assertEquals("windows", Files.readString(libraries.resolve("win.jar")));
	}

	@Test
	public void refusesFilesThatDoNotMatchTheirHash() throws Exception
	{
		files.put("win.jar", "tampered");
		IOException e = assertThrows(IOException.class, () -> launcher.update(bootstrap()));
		assertTrue(e.getMessage().contains("hash"));
		assertFalse(Files.exists(libraries.resolve("win.jar")));
	}

	@Test
	public void refusesOtherServersAndOddFileNames() throws Exception
	{
		assertThrows(IOException.class, () -> launcher.update(bootstrap(artifact("x.jar", "http://example.com/x.jar", "x", ""))));
		assertThrows(IOException.class, () -> launcher.update(bootstrap(artifact("../x.jar", repo + "x.jar", "x", ""))));
	}
}

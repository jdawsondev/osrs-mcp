package com.osrsmcp.installer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import com.google.gson.JsonPrimitive;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class UpdateTest
{
	private static final byte[] INSTALLER = "the installer".getBytes(StandardCharsets.UTF_8);

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final HttpClient http = HttpClient.newHttpClient();
	private HttpServer server;
	private String base;
	private String releases;
	private int status = 200;
	private byte[] download = INSTALLER;

	@Before
	public void startServer() throws IOException
	{
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
		server.createContext("/", ex ->
		{
			String path = ex.getRequestURI().getPath();
			byte[] body = path.equals("/releases") ? releases.getBytes(StandardCharsets.UTF_8) : download;
			if (path.equals("/download/v1.3.0/OSRS-MCP-Setup.exe"))
			{
				ex.getResponseHeaders().add("Location", base + "files"); // as GitHub does
				ex.sendResponseHeaders(302, -1);
			}
			else
			{
				ex.sendResponseHeaders(status, body.length);
				ex.getResponseBody().write(body);
			}
			ex.close();
		});
		server.start();
	}

	@After
	public void stopServer()
	{
		server.stop(0);
	}

	private Update find(String current)
	{
		return Update.find(http, URI.create(base + "releases"), base + "download/", current);
	}

	private static String release(String version, String notes, String digest, boolean prerelease)
	{
		return "{\"tag_name\":\"v" + version + "\",\"draft\":false,\"prerelease\":" + prerelease + ",\"body\":\"" + notes
			+ "\",\"assets\":[{\"name\":\"OSRS-MCP-Setup.exe\",\"digest\":\"" + digest + "\"}]}";
	}

	private static String digest() throws Exception
	{
		StringBuilder hex = new StringBuilder("sha256:");
		for (byte b : MessageDigest.getInstance("SHA-256").digest(INSTALLER))
		{
			hex.append(String.format("%02x", b));
		}
		return hex.toString();
	}

	@Test
	public void comparesVersionsAsNumbers()
	{
		assertTrue(Update.isNewer("1.10.0", "1.9.0"));
		assertTrue(Update.isNewer("1.1.1", "1.1"));
		assertFalse(Update.isNewer("1.1.0", "1.1.0"));
		assertFalse(Update.isNewer("1.1", "1.1.0"));
		assertFalse(Update.isNewer("1.0.9", "1.1.0"));
		assertFalse(Update.isNewer("2.0.0", null));
		assertFalse(Update.isNewer("<b>9.9</b>", "1.1.0"));
	}

	@Test
	public void showsTheNotesOfEveryMissedVersion() throws Exception
	{
		releases = "[" + release("2.0.0", "Unfinished", digest(), true) + "," + release("1.3.0", "Third", digest(), false) + ","
			+ release("1.2.0", "Second", digest(), false) + "," + release("1.1.0", "First", digest(), false) + "]";
		Update update = find("1.1.0");
		assertEquals("1.3.0", update.version);
		assertEquals("<h3>Version 1.3.0</h3><p>Third</p><h3>Version 1.2.0</h3><p>Second</p>", update.notes);
		assertNull(find("1.3.0"));
	}

	@Test
	public void convertsReleaseNotes()
	{
		String notes = "**New: loadouts**\n\n- Select **Copy**.\n- See [the guide](https://example.com) `now`\r\n\n"
			+ "**To update:** run it\n\n<img src=x> & more\n\n**Full Changelog**: https://example.com";
		assertEquals("<p><b>New: loadouts</b></p><ul><li>Select <b>Copy</b>.</li><li>See the guide now</li></ul>"
			+ "<p>&lt;img src=x&gt; &amp; more</p>", Update.html(new JsonPrimitive(notes)));
		assertEquals("", Update.html(null));
	}

	@Test
	public void anyProblemMeansNoUpdate() throws Exception
	{
		for (String odd : new String[]{"[]", "{}", "not json", "", "[{}]", "[" + release("nightly", "", digest(), false) + "]",
			"[" + release("1.3.0", "", "", false) + "]"})
		{
			releases = odd;
			assertNull(odd, find("1.1.0"));
		}
		releases = "[" + release("1.3.0", "", digest(), false) + "]";
		assertNotNull(find("1.1.0"));
		status = 404;
		assertNull(find("1.1.0"));
		server.stop(0);
		assertNull("offline", find("1.1.0"));
	}

	@Test
	public void downloadsTheInstallerAndChecksIt() throws Exception
	{
		releases = "[" + release("1.3.0", "", digest(), false) + "]";
		Update update = find("1.1.0");
		Path updates = folder.getRoot().toPath().resolve("update");
		List<Integer> progress = new ArrayList<>();
		Path file = update.download(updates, progress::add);
		assertArrayEquals(INSTALLER, Files.readAllBytes(file));
		assertEquals(Integer.valueOf(100), progress.get(progress.size() - 1));
		Update.cleanUp(updates);
		assertFalse(Files.exists(updates));

		download = "something else".getBytes(StandardCharsets.UTF_8);
		assertThrows(IOException.class, () -> update.download(updates, progress::add));
		assertFalse("a wrong file is not kept", Files.exists(file));

		status = 500;
		assertThrows(IOException.class, () -> update.download(updates, progress::add));
	}

	@Test
	public void findsAndClosesRunningPrograms() throws Exception
	{
		Path absent = folder.getRoot().toPath().resolve("java.exe");
		assertFalse(Update.isRunning(absent));
		Update.closeBridges(absent);

		// A copy, so that no other program on this computer can match
		Path system = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", "PING.EXE");
		assumeTrue(Files.exists(system));
		Path program = folder.getRoot().toPath().resolve("ping.exe");
		Files.copy(system, program);
		Process process = new ProcessBuilder(program.toString(), "-n", "30", "127.0.0.1")
			.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		assertTrue(Update.isRunning(program));
		Update.closeBridges(program);
		assertTrue(process.waitFor(5, TimeUnit.SECONDS)); // it can look alive for a moment after it was closed
		assertFalse(Update.isRunning(program));
	}
}

package com.osrsmcp.installer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class UpdateCheckTest
{
	@Test
	public void comparesVersionsAsNumbers()
	{
		assertTrue(UpdateCheck.isNewer("1.10.0", "1.9.0"));
		assertTrue(UpdateCheck.isNewer("1.1.1", "1.1"));
		assertFalse(UpdateCheck.isNewer("1.1.0", "1.1.0"));
		assertFalse(UpdateCheck.isNewer("1.1", "1.1.0"));
		assertFalse(UpdateCheck.isNewer("1.0.9", "1.1.0"));
		assertFalse(UpdateCheck.isNewer("2.0.0", null));
		assertFalse(UpdateCheck.isNewer("<b>9.9</b>", "1.1.0"));
	}

	@Test
	public void anyProblemMeansNoUpdate() throws Exception
	{
		String[] reply = new String[1];
		int[] status = {200};
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", ex ->
		{
			byte[] body = reply[0].getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(status[0], body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.start();
		URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
		HttpClient http = HttpClient.newHttpClient();
		try
		{
			reply[0] = "{\"tag_name\":\"v1.2.0\"}";
			assertEquals("1.2.0", UpdateCheck.newerVersion(http, url, "1.1.0"));
			assertNull(UpdateCheck.newerVersion(http, url, "1.2.0"));
			for (String odd : new String[]{"{}", "not json", "{\"tag_name\":\"nightly\"}", ""})
			{
				reply[0] = odd;
				assertNull(UpdateCheck.newerVersion(http, url, "1.1.0"));
			}
			reply[0] = "{\"tag_name\":\"v1.2.0\"}";
			status[0] = 404; // no release yet
			assertNull(UpdateCheck.newerVersion(http, url, "1.1.0"));
		}
		finally
		{
			server.stop(0);
		}
		assertNull("offline", UpdateCheck.newerVersion(http, url, "1.1.0"));
	}
}

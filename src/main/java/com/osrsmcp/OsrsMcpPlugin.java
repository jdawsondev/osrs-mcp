package com.osrsmcp;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.hiscore.HiscoreManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
	name = "OSRS MCP",
	description = "Lets Claude, Codex and other MCP clients answer questions about your own account",
	tags = {"mcp", "ai", "claude", "codex", "assistant", "bank", "quest", "gear", "wiki"}
)
public class OsrsMcpPlugin extends Plugin
{
	private static final Logger log = LoggerFactory.getLogger(OsrsMcpPlugin.class);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ConfigManager configManager;

	@Inject
	private OsrsMcpConfig config;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private HiscoreManager hiscoreManager;

	@Inject
	private Gson gson;

	private StorageCache storage;
	private McpServer server;
	private OsrsMcpPanel panel;
	private NavigationButton navigation;

	@Override
	protected void startUp()
	{
		storage = new StorageCache(configManager);
		AccountTools account = new AccountTools(client, clientThread, itemManager, storage, config);
		GroupTools group = new GroupTools(account, hiscoreManager, okHttpClient, gson, config);
		WikiTools wiki = new WikiTools(okHttpClient, gson);
		server = new McpServer(gson, () ->
		{
			List<McpTool> tools = new ArrayList<>(account.tools());
			tools.addAll(group.tools());
			if (config.wikiLookups())
			{
				tools.addAll(wiki.tools());
			}
			return tools;
		});

		panel = new OsrsMcpPanel();
		navigation = NavigationButton.builder().tooltip("OSRS MCP").icon(icon()).priority(9).panel(panel).build();
		clientToolbar.addNavigation(navigation);
		startServer();
	}

	@Override
	protected void shutDown()
	{
		server.stop();
		storage.save();
		clientToolbar.removeNavigation(navigation);
	}

	private void startServer()
	{
		int port = config.port();
		String error = null;
		try
		{
			server.start(port);
			log.info("MCP server listening on {}", OsrsMcpPanel.url(port));
		}
		catch (IOException | IllegalArgumentException e)
		{
			log.warn("Could not start the MCP server on port {}", port, e);
			error = "Port " + port + " is not available. Another RuneLite window may be using it. "
				+ "Close it or choose another port in the plugin settings.";
		}
		String message = error;
		OsrsMcpPanel target = panel;
		SwingUtilities.invokeLater(() -> target.show(port, message));
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (OsrsMcpConfig.GROUP.equals(event.getGroup()) && "port".equals(event.getKey()))
		{
			server.stop();
			startServer();
		}
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		storage.update(event.getContainerId(), event.getItemContainer());
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		storage.save(); // does nothing unless a bank or other storage changed
	}

	@Provides
	OsrsMcpConfig provideConfig(ConfigManager manager)
	{
		return manager.getConfig(OsrsMcpConfig.class);
	}

	private static BufferedImage icon()
	{
		BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0xD9, 0x9A, 0x3D));
		g.fillRoundRect(0, 1, 16, 11, 5, 5);
		g.fillPolygon(new int[]{3, 8, 3}, new int[]{11, 11, 15}, 3);
		g.setColor(new Color(0x2B, 0x22, 0x18));
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
		g.drawString("?", 5, 10);
		g.dispose();
		return image;
	}
}

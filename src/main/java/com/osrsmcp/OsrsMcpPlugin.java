package com.osrsmcp;

import com.google.gson.Gson;
import com.google.inject.Provides;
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
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.hiscore.HiscoreManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDependency;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.banktags.BankTagsPlugin;
import net.runelite.client.plugins.banktags.BankTagsService;
import net.runelite.client.plugins.banktags.TagManager;
import net.runelite.client.plugins.banktags.tabs.LayoutManager;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDependency(BankTagsPlugin.class)
@PluginDescriptor(
	name = OsrsMcpPlugin.NAME,
	description = "Lets Claude, Codex and other MCP clients answer questions about your own account",
	tags = {"mcp", "ai", "claude", "codex", "assistant", "bank", "quest", "gear", "wiki"}
)
public class OsrsMcpPlugin extends Plugin
{
	static final String NAME = "OSRS MCP";
	static final String VERSION = "1.3.2";

	private static final Logger log = LoggerFactory.getLogger(OsrsMcpPlugin.class);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ItemManager itemManager;

	@Inject
	private SpriteManager spriteManager;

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

	@Inject
	private EventBus eventBus;

	@Inject
	private PluginManager pluginManager;

	@Inject
	private BankTagsService bankTags;

	@Inject
	private TagManager tagManager;

	@Inject
	private LayoutManager layoutManager;

	private StorageCache storage;
	private McpServer server;
	private OsrsMcpPanel panel;
	private CollectionLog collectionLog;
	private LoadoutBank loadoutBank;
	/** The character that the current loadout was made for. */
	private volatile String loadoutOwner;
	private NavigationButton navigation;

	@Override
	protected void startUp()
	{
		storage = new StorageCache(configManager);
		AccountTools account = new AccountTools(client, clientThread, itemManager, storage, config);
		collectionLog = new CollectionLog(client, itemManager, configManager, account);
		eventBus.register(collectionLog);
		GroupTools group = new GroupTools(account, hiscoreManager, okHttpClient, gson, config);
		WikiTools wiki = new WikiTools(okHttpClient, gson);
		loadoutBank = new LoadoutBank(client, itemManager, eventBus, pluginManager, bankTags, tagManager, layoutManager);
		eventBus.register(loadoutBank);
		LoadoutPanel loadoutPanel = new LoadoutPanel(itemManager, spriteManager, new LoadoutPanel.Actions()
		{
			@Override
			public void showInBank(Loadout loadout)
			{
				clientThread.invoke(() -> showLoadout(loadout));
			}

			@Override
			public void copy(Loadout loadout)
			{
				OsrsMcpPanel.copy(loadout.toInventorySetups(gson));
			}

			@Override
			public void back()
			{
				panel.closeLoadout();
				clientThread.invoke(loadoutBank::pause);
			}
		});
		LoadoutTools loadouts = new LoadoutTools(account, itemManager, this::showLoadout);
		server = new McpServer(gson, () ->
		{
			List<McpTool> tools = new ArrayList<>(account.tools());
			tools.addAll(collectionLog.tools());
			tools.addAll(group.tools());
			if (config.wikiLookups())
			{
				tools.addAll(wiki.tools());
			}
			if (config.loadouts())
			{
				tools.addAll(loadouts.tools());
			}
			return tools;
		});

		panel = new OsrsMcpPanel(loadoutPanel, loadout -> clientThread.invoke(() -> showLoadout(loadout)));
		navigation = NavigationButton.builder().tooltip(NAME)
			.icon(ImageUtil.loadImageResource(OsrsMcpPlugin.class, "icon.png")).priority(9).panel(panel).build();
		clientToolbar.addNavigation(navigation);
		startServer();
	}

	@Override
	protected void shutDown()
	{
		server.stop();
		storage.save();
		clientToolbar.removeNavigation(navigation);
		eventBus.unregister(loadoutBank);
		eventBus.unregister(collectionLog);
		LoadoutBank bank = loadoutBank;
		clientThread.invoke(() -> bank.show(null));
	}

	/** Shows a loadout in the sidebar and the bank, or removes it if given null. Must be called on the client thread. */
	private String showLoadout(Loadout loadout)
	{
		loadoutOwner = loadout == null ? null : configManager.getRSProfileKey();
		OsrsMcpPanel target = panel;
		SwingUtilities.invokeLater(() -> target.showLoadout(loadout));
		return loadoutBank.show(loadout);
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
		if (OsrsMcpConfig.GROUP.equals(event.getGroup()) && "loadouts".equals(event.getKey()) && !config.loadouts())
		{
			clientThread.invoke(() -> showLoadout(null));
		}
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		// Another character owns different items. Logging out sends null, and the same character may come back.
		if (loadoutOwner != null && event.getNewProfile() != null && !loadoutOwner.equals(event.getNewProfile()))
		{
			clientThread.invoke(() -> showLoadout(null));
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
}

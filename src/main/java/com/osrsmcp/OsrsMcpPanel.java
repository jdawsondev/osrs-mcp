package com.osrsmcp;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

/**
 * Below the plugin's name and version, shows the current loadout, or else whether the server is running and hands out the
 * one-line setup commands.
 */
class OsrsMcpPanel extends PluginPanel
{
	private final JLabel status = new JLabel();
	private final JButton openLoadout = new JButton("Open loadout");
	private final JPanel content;
	private final LoadoutPanel loadoutPanel;
	private Loadout loadout;
	private int port;

	OsrsMcpPanel(LoadoutPanel loadoutPanel, Consumer<Loadout> onOpenLoadout)
	{
		this.loadoutPanel = loadoutPanel;
		setLayout(new BorderLayout());
		add(header(), BorderLayout.NORTH);
		content = new JPanel(new DynamicGridLayout(0, 1, 0, 8));
		content.setBackground(ColorScheme.DARK_GRAY_COLOR);
		content.add(status);
		openLoadout.setToolTipText("Show the last loadout and filter the bank to it again");
		openLoadout.addActionListener(e -> onOpenLoadout.accept(loadout));
		openLoadout.setVisible(false);
		content.add(openLoadout);
		content.add(new JLabel(wrap("Copy a command, run it in a terminal once, then start a new chat.")));
		content.add(copyButton("Copy Claude Code command", () -> claudeCommand(port)));
		content.add(copyButton("Copy Codex command", () -> codexCommand(port)));
		content.add(copyButton("Copy server URL", () -> url(port)));
		add(content, BorderLayout.CENTER);
	}

	private static JPanel header()
	{
		JLabel name = new JLabel(OsrsMcpPlugin.NAME);
		name.setFont(FontManager.getRunescapeBoldFont());
		name.setForeground(ColorScheme.BRAND_ORANGE);
		JLabel version = new JLabel("Version " + OsrsMcpPlugin.VERSION);
		version.setFont(FontManager.getRunescapeSmallFont());
		version.setForeground(ColorScheme.LIGHT_GRAY_COLOR);

		JPanel header = new JPanel(new GridLayout(0, 1, 0, 2));
		header.setBackground(ColorScheme.DARK_GRAY_COLOR);
		header.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createEmptyBorder(0, 0, 10, 0),
			BorderFactory.createCompoundBorder(
				BorderFactory.createMatteBorder(0, 0, 1, 0, ColorScheme.MEDIUM_GRAY_COLOR),
				BorderFactory.createEmptyBorder(0, 0, 8, 0))));
		header.add(name);
		header.add(version);
		return header;
	}

	/** Must be called on the Swing thread. */
	void show(int port, String error)
	{
		this.port = port;
		status.setText(error == null
			? wrap("<b>Running</b><br>" + url(port))
			: wrap("<b>Not running</b><br>" + error));
	}

	/** Shows a loadout, or forgets it if given null. Must be called on the Swing thread. */
	void showLoadout(Loadout loadout)
	{
		this.loadout = loadout;
		openLoadout.setVisible(loadout != null);
		if (loadout != null)
		{
			loadoutPanel.show(loadout);
		}
		swap(loadout != null ? loadoutPanel : content);
	}

	/** Leaves the loadout, which can be opened again. Must be called on the Swing thread. */
	void closeLoadout()
	{
		swap(content);
	}

	private void swap(JPanel view)
	{
		remove(content);
		remove(loadoutPanel);
		add(view, BorderLayout.CENTER);
		revalidate();
		repaint();
	}

	/** A fixed width makes Swing wrap the text and measure its real height. */
	private static String wrap(String html)
	{
		return "<html><body style='width:160px'>" + html + "</body></html>";
	}

	private static JButton copyButton(String label, Supplier<String> text)
	{
		JButton button = new JButton(label);
		button.addActionListener(e -> copy(text.get()));
		return button;
	}

	static void copy(String text)
	{
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
	}

	static String url(int port)
	{
		return "http://127.0.0.1:" + port + McpServer.PATH;
	}

	private static String claudeCommand(int port)
	{
		return "claude mcp add --transport http --scope user osrs " + url(port);
	}

	private static String codexCommand(int port)
	{
		return "codex mcp add osrs --url " + url(port);
	}
}

package com.osrsmcp;

import java.awt.BorderLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.ui.PluginPanel;

/** Shows whether the server is running and hands out the one-line setup commands. */
class OsrsMcpPanel extends PluginPanel
{
	private final JLabel status = new JLabel();
	private int port;

	OsrsMcpPanel()
	{
		setLayout(new BorderLayout());
		JPanel content = new JPanel(new DynamicGridLayout(0, 1, 0, 8));
		content.setBackground(ColorScheme.DARK_GRAY_COLOR);
		content.add(status);
		content.add(new JLabel(wrap("Copy a command, run it in a terminal once, then start a new chat.")));
		content.add(copyButton("Copy Claude Code command", () -> claudeCommand(port)));
		content.add(copyButton("Copy Codex command", () -> codexCommand(port)));
		content.add(copyButton("Copy server URL", () -> url(port)));
		add(content, BorderLayout.NORTH);
	}

	/** Must be called on the Swing thread. */
	void show(int port, String error)
	{
		this.port = port;
		status.setText(error == null
			? wrap("<b>Running</b><br>" + url(port))
			: wrap("<b>Not running</b><br>" + error));
	}

	/** A fixed width makes Swing wrap the text and measure its real height. */
	private static String wrap(String html)
	{
		return "<html><body style='width:160px'>" + html + "</body></html>";
	}

	private interface Text
	{
		String get();
	}

	private static JButton copyButton(String label, Text text)
	{
		JButton button = new JButton(label);
		button.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
			.setContents(new StringSelection(text.get()), null));
		return button;
	}

	static String url(int port)
	{
		return "http://127.0.0.1:" + port + McpServer.PATH;
	}

	static String claudeCommand(int port)
	{
		return "claude mcp add --transport http --scope user osrs " + url(port);
	}

	static String codexCommand(int port)
	{
		return "codex mcp add osrs --url " + url(port);
	}
}

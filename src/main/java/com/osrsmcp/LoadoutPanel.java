package com.osrsmcp;

import com.osrsmcp.Loadout.Slot;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.util.ImageUtil;

/** The sidebar's view of a loadout, arranged like the Inventory Setups plugin. Everything here runs on the Swing thread. */
class LoadoutPanel extends JPanel
{
	interface Actions
	{
		void showInBank(Loadout loadout);

		void copy(Loadout loadout);

		/** Leaves the loadout, which stays available until it is replaced or RuneLite closes. */
		void back();
	}

	private static final Dimension SLOT_SIZE = new Dimension(46, 42);

	private static final EquipmentInventorySlot[] WORN = {
		null, EquipmentInventorySlot.HEAD, null,
		EquipmentInventorySlot.CAPE, EquipmentInventorySlot.AMULET, EquipmentInventorySlot.AMMO,
		EquipmentInventorySlot.WEAPON, EquipmentInventorySlot.BODY, EquipmentInventorySlot.SHIELD,
		null, EquipmentInventorySlot.LEGS, null,
		EquipmentInventorySlot.GLOVES, EquipmentInventorySlot.BOOTS, EquipmentInventorySlot.RING
	};

	private final ItemManager itemManager;
	private final SpriteManager spriteManager;
	private final Actions actions;

	LoadoutPanel(ItemManager itemManager, SpriteManager spriteManager, Actions actions)
	{
		super(new DynamicGridLayout(0, 1, 0, 10));
		this.itemManager = itemManager;
		this.spriteManager = spriteManager;
		this.actions = actions;
		setBackground(ColorScheme.DARK_GRAY_COLOR);
	}

	void show(Loadout loadout)
	{
		removeAll();
		add(header(loadout));
		add(section("Inventory", slots(4, Arrays.asList(loadout.inventory))));

		JPanel worn = grid(3);
		for (EquipmentInventorySlot slot : WORN)
		{
			worn.add(slot == null ? new JLabel() : item(loadout.equipment[slot.getSlotIdx()]));
		}
		add(section("Equipment", worn));

		if (Arrays.stream(loadout.runePouch).anyMatch(Objects::nonNull))
		{
			add(section("Rune Pouch", slots(4, Arrays.asList(loadout.runePouch))));
		}
		JLabel book = slot();
		spriteManager.addSpriteTo(book, loadout.spellbook.sprite, 0);
		JPanel bookGrid = grid(1);
		bookGrid.add(book);
		add(section("Spellbook: " + loadout.spellbook.label, bookGrid));
		if (!loadout.extras.isEmpty())
		{
			add(section("Additional Filtered Items", slots(4, loadout.extras)));
		}
		if (!loadout.notes.isEmpty())
		{
			JTextArea notes = text(loadout.notes, Color.WHITE);
			notes.setOpaque(true);
			notes.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			notes.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
			JPanel section = new JPanel(new BorderLayout(0, 6));
			section.setBackground(ColorScheme.DARK_GRAY_COLOR);
			section.add(new JLabel("Notes", SwingConstants.CENTER), BorderLayout.NORTH);
			section.add(notes, BorderLayout.CENTER);
			add(section);
		}
		addCopyButton(loadout);
		revalidate();
		repaint();
	}

	private JPanel header(Loadout loadout)
	{
		JPanel icons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
		icons.setBackground(ColorScheme.DARK_GRAY_COLOR);
		icons.add(icon("/net/runelite/client/plugins/timetracking/reset_icon.png", "Filter the bank to this loadout again",
			() -> actions.showInBank(loadout)));
		icons.add(icon("/net/runelite/client/plugins/config/config_back_icon.png", "Close the loadout and show the whole bank",
			actions::back));

		JPanel header = new JPanel(new BorderLayout());
		header.setBackground(ColorScheme.DARK_GRAY_COLOR);
		header.add(text(loadout.name, Color.WHITE), BorderLayout.CENTER);
		header.add(icons, BorderLayout.EAST);
		return header;
	}

	private void addCopyButton(Loadout loadout)
	{
		JButton copy = new JButton("Copy for Inventory Setups");
		copy.setToolTipText("Copies the loadout so that you can keep it in that plugin");
		JTextArea copied = text("Copied. In the Inventory Setups sidebar, select the import button, then \"Import setup..\", "
			+ "and paste.", ColorScheme.LIGHT_GRAY_COLOR);
		copied.setVisible(false);
		copy.addActionListener(e ->
		{
			actions.copy(loadout);
			copied.setVisible(true);
		});
		add(copy);
		add(copied);
	}

	private static JLabel icon(String image, String tooltip, Runnable action)
	{
		JLabel icon = new JLabel(new ImageIcon(ImageUtil.loadImageResource(LoadoutPanel.class, image)));
		icon.setToolTipText(tooltip);
		icon.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		icon.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				if (e.getButton() == MouseEvent.BUTTON1)
				{
					action.run();
				}
			}
		});
		return icon;
	}

	/** A centred heading above slots that keep their own size. */
	private static JPanel section(String heading, Component slots)
	{
		JPanel centred = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
		centred.setBackground(ColorScheme.DARK_GRAY_COLOR);
		centred.add(slots);
		JPanel section = new JPanel(new BorderLayout(0, 6));
		section.setBackground(ColorScheme.DARK_GRAY_COLOR);
		section.add(new JLabel(heading, SwingConstants.CENTER), BorderLayout.NORTH);
		section.add(centred, BorderLayout.CENTER);
		return section;
	}

	private JPanel slots(int columns, List<Slot> slots)
	{
		JPanel grid = grid(columns);
		slots.forEach(s -> grid.add(item(s)));
		for (int i = slots.size(); i % columns != 0; i++)
		{
			grid.add(slot());
		}
		return grid;
	}

	private static JPanel grid(int columns)
	{
		JPanel grid = new JPanel(new GridLayout(0, columns, 1, 1));
		grid.setBackground(ColorScheme.DARK_GRAY_COLOR);
		return grid;
	}

	private static JLabel slot()
	{
		JLabel label = new JLabel();
		label.setOpaque(true);
		label.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		label.setHorizontalAlignment(SwingConstants.CENTER);
		label.setPreferredSize(SLOT_SIZE);
		return label;
	}

	private JLabel item(Slot slot)
	{
		JLabel label = slot();
		if (slot != null)
		{
			label.setToolTipText((slot.quantity > 1 ? slot.quantity + " x " : "") + slot.name);
			itemManager.getImage(slot.id, slot.quantity, slot.stackable).addTo(label);
		}
		return label;
	}

	/** Plain text that wraps; unlike a label, it never treats its contents as HTML. */
	private static JTextArea text(String content, Color color)
	{
		JTextArea area = new JTextArea(content);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setEditable(false);
		area.setFocusable(false);
		area.setOpaque(false);
		area.setForeground(color);
		area.setBorder(BorderFactory.createEmptyBorder());
		area.setFont(new JLabel().getFont());
		area.setSize(new Dimension(200, Short.MAX_VALUE)); // makes the wrapped height known before it is laid out
		return area;
	}
}

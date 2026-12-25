package com.runeparser.replay;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/** Items in squares, the way the game shows what you wear and what you carry. What just changed lights up. */
final class ItemGrid extends JComponent
{
	/** Where the game has each equipment slot; the empty ones are gaps. */
	private static final String[] WORN = {
		"", "Head", "", "Cape", "Amulet", "Ammo", "Weapon", "Body", "Shield", "", "Legs", "", "Gloves", "Boots", "Ring"
	};
	private static final int WORN_COLUMNS = 3;
	private static final int INVENTORY_COLUMNS = 4;
	private static final int INVENTORY_SLOTS = 28;
	private static final int WIDTH = 36;
	private static final int HEIGHT = 33;
	/** How long a change stays lit, in ticks. */
	private static final int LIT = 3;
	private static final Color SQUARE = new Color(0x38, 0x33, 0x2C);
	private static final Color CHANGED = new Color(0xFF, 0xE6, 0x5C);

	private final Pictures pictures;
	private final int columns;
	/** The equipment slots, or null for an inventory. */
	private final String[] slots;
	private final Condition.Item[] items;
	private int tick;
	/** Nothing is known of it. */
	private boolean unknown = true;
	/** What to say about all of it, or null. */
	private String note;

	private ItemGrid(Pictures pictures, int columns, int count, String[] slots)
	{
		this.pictures = pictures;
		this.columns = columns;
		this.slots = slots;
		items = new Condition.Item[count];
		Dimension size = new Dimension(columns * WIDTH, (count + columns - 1) / columns * HEIGHT);
		setPreferredSize(size);
		setMinimumSize(size);
		setMaximumSize(size);
		// Without a text of its own Swing never asks for a tooltip
		setToolTipText("");
	}

	static ItemGrid worn(Pictures pictures)
	{
		return new ItemGrid(pictures, WORN_COLUMNS, WORN.length, WORN);
	}

	static ItemGrid inventory(Pictures pictures)
	{
		return new ItemGrid(pictures, INVENTORY_COLUMNS, INVENTORY_SLOTS, null);
	}

	/** @param worn by equipment slot, or null when that isn't known */
	void show(Map<String, Condition.Item> worn, int tick)
	{
		for (int i = 0; i < items.length; i++)
		{
			items[i] = worn == null ? null : worn.get(slots[i]);
		}
		show(worn == null, tick);
	}

	/** @param inventory slot by slot, or null when that isn't known */
	void show(Condition.Item[] inventory, int tick)
	{
		Arrays.fill(items, null);
		if (inventory != null)
		{
			System.arraycopy(inventory, 0, items, 0, Math.min(items.length, inventory.length));
		}
		show(inventory == null, tick);
	}

	void setNote(String note)
	{
		this.note = note;
	}

	private void show(boolean unknown, int tick)
	{
		this.unknown = unknown;
		this.tick = tick;
		repaint();
	}

	@Override
	public String getToolTipText(MouseEvent event)
	{
		int column = event.getX() / WIDTH;
		int at = event.getY() / HEIGHT * columns + column;
		if (column >= columns || at < 0 || at >= items.length)
		{
			return null;
		}
		Condition.Item item = items[at];
		if (item == null || item.isNothing())
		{
			return slots == null ? note : slots[at].isEmpty() ? null : slots[at] + (unknown ? ": not recorded" : ": nothing");
		}
		return item.name + (item.amount > 1 ? " x " + String.format("%,d", item.amount) : "");
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		Graphics2D g = (Graphics2D) graphics.create();
		Marks.smooth(g);
		for (int i = 0; i < items.length; i++)
		{
			if (slots != null && slots[i].isEmpty())
			{
				continue;
			}
			int x = i % columns * WIDTH;
			int y = i / columns * HEIGHT;
			g.setColor(SQUARE);
			g.fillRoundRect(x + 1, y + 1, WIDTH - 2, HEIGHT - 2, 6, 6);
			paint(g, items[i], i, x, y);
		}
		if (unknown && slots == null)
		{
			g.setFont(FontManager.getRunescapeSmallFont());
			Marks.label(g, "Not recorded", getWidth() / 2.0, getHeight() / 2.0, Color.LIGHT_GRAY);
		}
		g.dispose();
	}

	private void paint(Graphics2D g, Condition.Item item, int at, int x, int y)
	{
		boolean empty = item == null || item.isNothing();
		BufferedImage picture = !empty ? item.id < 0 ? null : pictures.item(item.id, Math.max(1, item.amount))
			: slots == null ? null : pictures.emptySlot(slots[at]);
		if (picture != null)
		{
			g.drawImage(picture, x + (WIDTH - picture.getWidth()) / 2, y + (HEIGHT - picture.getHeight()) / 2, null);
		}
		else if (!empty)
		{
			// Better its first letters than nothing
			g.setFont(FontManager.getRunescapeSmallFont());
			Marks.label(g, item.name.substring(0, Math.min(4, item.name.length())), x + WIDTH / 2.0, y + HEIGHT / 2.0 + 5, Color.LIGHT_GRAY);
		}
		int ago = item == null ? LIT : tick - item.since;
		if (ago >= 0 && ago < LIT)
		{
			g.setColor(Marks.fade(CHANGED, 1 - .3 * ago));
			g.setStroke(new BasicStroke(1.5f));
			g.drawRoundRect(x + 1, y + 1, WIDTH - 3, HEIGHT - 3, 6, 6);
		}
	}
}

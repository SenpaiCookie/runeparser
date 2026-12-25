package com.runeparser.replay;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/** Small pictures next to each other, each with a tooltip and maybe a few letters after it. */
final class IconRow extends JComponent
{
	private static final int GAP = 4;

	private final int size;
	private final List<Icon> icons = new ArrayList<>();
	/** What it says without any icons. */
	private String empty = "";

	private static final class Icon
	{
		final Supplier<BufferedImage> picture;
		final String tooltip;
		final String text;
		final Color color;
		int from;
		int to;

		Icon(Supplier<BufferedImage> picture, String tooltip, String text, Color color)
		{
			this.picture = picture;
			this.tooltip = tooltip;
			this.text = text;
			this.color = color;
		}
	}

	IconRow(int size, int width)
	{
		this.size = size;
		Dimension area = new Dimension(width, size + 2);
		setPreferredSize(area);
		setMaximumSize(area);
		setToolTipText("");
	}

	void clear(String empty)
	{
		icons.clear();
		this.empty = empty;
		repaint();
	}

	/** @param text what comes after it, or an empty text */
	void add(Supplier<BufferedImage> picture, String tooltip, String text, Color color)
	{
		icons.add(new Icon(picture, tooltip, text, color));
	}

	@Override
	public String getToolTipText(MouseEvent event)
	{
		return icons.stream().filter(icon -> event.getX() >= icon.from && event.getX() < icon.to).map(icon -> icon.tooltip).findFirst().orElse(null);
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		Graphics2D g = (Graphics2D) graphics.create();
		Marks.smooth(g);
		g.setFont(FontManager.getRunescapeSmallFont());
		int baseline = getHeight() / 2 + g.getFontMetrics().getAscent() / 2;
		if (icons.isEmpty())
		{
			g.setColor(Color.GRAY);
			g.drawString(empty, 0, baseline);
		}
		int x = 0;
		for (Icon icon : icons)
		{
			icon.from = x;
			BufferedImage picture = icon.picture.get();
			if (picture != null && picture.getWidth() > 0 && picture.getHeight() > 0)
			{
				double scale = Math.min(1, (double) size / Math.max(picture.getWidth(), picture.getHeight()));
				int w = (int) Math.round(picture.getWidth() * scale);
				int h = (int) Math.round(picture.getHeight() * scale);
				g.drawImage(picture, x + (size - w) / 2, (getHeight() - h) / 2, w, h, null);
			}
			x += size;
			if (!icon.text.isEmpty())
			{
				g.setColor(icon.color);
				g.drawString(icon.text, x + 2, baseline);
				x += g.getFontMetrics().stringWidth(icon.text) + 2;
			}
			x += GAP;
			icon.to = x;
		}
		g.dispose();
	}
}

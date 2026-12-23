package com.runeparser.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Draws the sidebar icon (rising bars in parse colours) so we don't ship an image file.
 */
public final class Icons
{
	private Icons()
	{
	}

	public static BufferedImage parseBars()
	{
		BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		g.setColor(new Color(0x1E, 0xFF, 0x00));
		g.fillRoundRect(1, 9, 4, 6, 1, 1);
		g.setColor(new Color(0x00, 0x70, 0xFF));
		g.fillRoundRect(6, 5, 4, 10, 1, 1);
		g.setColor(new Color(0xFF, 0x80, 0x00));
		g.fillRoundRect(11, 1, 4, 14, 1, 1);

		g.dispose();
		return image;
	}
}

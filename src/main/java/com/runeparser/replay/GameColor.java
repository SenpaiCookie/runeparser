package com.runeparser.replay;

/** The game's 16-bit colours: 6 bits of hue, 3 of saturation and 7 of lightness. */
final class GameColor
{
	/** How the game brightens its colours at the normal brightness. */
	static final double BRIGHTNESS = .8;
	private static final int[] RGB = table();

	private GameColor()
	{
	}

	static int rgb(int color)
	{
		return RGB[color & 0xFFFF];
	}

	/** @param texture the average colour of the texture that's on it, which has only its light in the colour; null for none */
	static int rgb(int color, Integer texture)
	{
		return rgb(texture == null ? color : lit(texture, color));
	}

	/** How much light falls on something with a pattern, as a grey. */
	static int light(int color)
	{
		return (color & 127) * 255 / 127 * 0x010101;
	}

	/** @param light how much light falls on it, from 0 to 127 */
	static int lit(int color, int light)
	{
		int lightness = Math.max(2, Math.min(126, (color & 127) * (light & 127) >> 7));
		return (color & 0xFF80) | lightness;
	}

	private static int[] table()
	{
		int[] table = new int[1 << 16];
		for (int i = 0; i < table.length; i++)
		{
			double hue = (i >> 10 & 63) / 64.0 + .5 / 64;
			double saturation = (i >> 7 & 7) / 8.0 + .5 / 8;
			double lightness = (i & 127) / 128.0;
			double chroma = (1 - Math.abs(2 * lightness - 1)) * saturation;
			double low = lightness - chroma / 2;
			table[i] = channel(low + chroma * part(hue + 1 / 3.0)) << 16 | channel(low + chroma * part(hue)) << 8
				| channel(low + chroma * part(hue - 1 / 3.0));
		}
		return table;
	}

	/** How much of red, green or blue a hue has, between 0 and 1. */
	private static double part(double hue)
	{
		double at = (hue + 1) % 1 * 6;
		return Math.max(0, Math.min(1, at < 3 ? at : 4 - at));
	}

	private static int channel(double value)
	{
		return (int) Math.min(255, Math.pow(Math.max(0, value), BRIGHTNESS) * 256);
	}
}

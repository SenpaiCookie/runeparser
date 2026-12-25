package com.runeparser.replay;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/** Draws triangles into a picture, each pixel showing what's nearest. */
final class Raster
{
	/** Nearer than this can't be drawn, in 128ths of a tile. */
	static final float NEAR = 40;

	final BufferedImage image;
	final int width;
	final int height;
	private final int[] pixels;
	/** One divided by the distance, for each pixel: the biggest is the nearest, and nothing is 0. */
	private final float[] depths;
	/** How long moving patterns have been moving. */
	private float cycles;
	/** The depths when only the floor was drawn. */
	private final float[] floor;

	Raster(int width, int height)
	{
		this.width = width;
		this.height = height;
		image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
		depths = new float[width * height];
		floor = new float[width * height];
	}

	/** @param argb what is seen where nothing is drawn */
	void clear(int argb)
	{
		Arrays.fill(pixels, argb);
		Arrays.fill(depths, 0);
	}

	void setCycles(double cycles)
	{
		this.cycles = (float) cycles;
	}

	/** Remembers that all that's drawn so far is the floor. */
	void markFloor()
	{
		System.arraycopy(depths, 0, floor, 0, depths.length);
	}

	/**
	 * Puts the floor further back wherever nothing stands in front of it. The game draws the floor first and whoever is
	 * on it over that, so feet that go a bit into the ground in an animation still show.
	 */
	void lowerFloor(float by)
	{
		for (int i = 0; i < depths.length; i++)
		{
			if (depths[i] == floor[i])
			{
				depths[i] /= 1 + by * depths[i];
			}
		}
	}

	/**
	 * A triangle by its corners on the screen, blending the colours of its corners. It's skipped when its back is
	 * turned: the corners have to go round clockwise as seen on the screen.
	 *
	 * @param nearness one divided by the distance of each corner
	 * @param clear how see-through it is, from 0 to 255
	 */
	void triangle(float x1, float y1, float nearness1, int rgb1, float x2, float y2, float nearness2, int rgb2,
		float x3, float y3, float nearness3, int rgb3, int clear)
	{
		triangle(x1, y1, nearness1, rgb1, x2, y2, nearness2, rgb2, x3, y3, nearness3, rgb3, clear, null, 0, 0, 0, 0, 0, 0);
	}

	/**
	 * The same with a pattern on it, or null. The numbers after that are where on it the corners are.
	 */
	void triangle(float x1, float y1, float nearness1, int rgb1, float x2, float y2, float nearness2, int rgb2,
		float x3, float y3, float nearness3, int rgb3, int clear,
		Pattern pattern, float right1, float down1, float right2, float down2, float right3, float down3)
	{
		float area = (x2 - x1) * (y3 - y1) - (x3 - x1) * (y2 - y1);
		if (!(area > 0) || clear >= 255)
		{
			return;
		}
		int left = Math.max(0, (int) Math.ceil(Math.min(x1, Math.min(x2, x3)) - .5f));
		int right = Math.min(width - 1, (int) Math.floor(Math.max(x1, Math.max(x2, x3)) - .5f));
		int top = Math.max(0, (int) Math.ceil(Math.min(y1, Math.min(y2, y3)) - .5f));
		int bottom = Math.min(height - 1, (int) Math.floor(Math.max(y1, Math.max(y2, y3)) - .5f));
		if (left > right || top > bottom)
		{
			return;
		}
		// How much each corner counts, and how that changes a pixel to the right and a row down
		float stepX1 = (y2 - y3) / area;
		float stepX2 = (y3 - y1) / area;
		float stepX3 = (y1 - y2) / area;
		float stepY1 = (x3 - x2) / area;
		float stepY2 = (x1 - x3) / area;
		float stepY3 = (x2 - x1) / area;
		float startX = left + .5f;
		float startY = top + .5f;
		float row1 = ((x2 - startX) * (y3 - startY) - (x3 - startX) * (y2 - startY)) / area;
		float row2 = ((x3 - startX) * (y1 - startY) - (x1 - startX) * (y3 - startY)) / area;
		float row3 = 1 - row1 - row2;
		boolean flat = rgb1 == rgb2 && rgb2 == rgb3;
		int level = pattern == null ? 0
			: pattern.level(Math.abs((right2 - right1) * (down3 - down1) - (right3 - right1) * (down2 - down1)), area);
		for (int y = top; y <= bottom; y++)
		{
			float w1 = row1;
			float w2 = row2;
			float w3 = row3;
			int at = y * width + left;
			for (int x = left; x <= right; x++, at++)
			{
				if (w1 >= 0 && w2 >= 0 && w3 >= 0)
				{
					float nearness = w1 * nearness1 + w2 * nearness2 + w3 * nearness3;
					if (nearness > depths[at])
					{
						int rgb = flat ? rgb1 : mix(rgb1, w1, rgb2, w2, rgb3, w3);
						boolean hole = false;
						if (pattern != null)
						{
							// Further away more of the pattern fits in a pixel
							float part1 = w1 * nearness1 / nearness;
							float part2 = w2 * nearness2 / nearness;
							float part3 = w3 * nearness3 / nearness;
							int color = pattern.at(right1 * part1 + right2 * part2 + right3 * part3, down1 * part1 + down2 * part2 + down3 * part3, cycles, level);
							hole = color == 0;
							rgb = lit(color, rgb);
						}
						if (hole)
						{
							// What's behind it shows
						}
						else if (clear == 0)
						{
							depths[at] = nearness;
							pixels[at] = 0xFF000000 | rgb;
						}
						else
						{
							pixels[at] = over(pixels[at], rgb, clear);
						}
					}
				}
				w1 += stepX1;
				w2 += stepX2;
				w3 += stepX3;
			}
			row1 += stepY1;
			row2 += stepY2;
			row3 += stepY3;
		}
	}

	private static int mix(int rgb1, float w1, int rgb2, float w2, int rgb3, float w3)
	{
		int red = (int) ((rgb1 >> 16 & 255) * w1 + (rgb2 >> 16 & 255) * w2 + (rgb3 >> 16 & 255) * w3);
		int green = (int) ((rgb1 >> 8 & 255) * w1 + (rgb2 >> 8 & 255) * w2 + (rgb3 >> 8 & 255) * w3);
		int blue = (int) ((rgb1 & 255) * w1 + (rgb2 & 255) * w2 + (rgb3 & 255) * w3);
		return Math.min(255, red) << 16 | Math.min(255, green) << 8 | Math.min(255, blue);
	}

	/** @param light how much light falls on it, as a grey */
	private static int lit(int rgb, int light)
	{
		int much = (light & 255) + 1;
		return (rgb >> 16 & 255) * much >> 8 << 16 | (rgb >> 8 & 255) * much >> 8 << 8 | (rgb & 255) * much >> 8;
	}

	private static int over(int below, int rgb, int clear)
	{
		int solid = 255 - clear;
		int red = ((below >> 16 & 255) * clear + (rgb >> 16 & 255) * solid) / 255;
		int green = ((below >> 8 & 255) * clear + (rgb >> 8 & 255) * solid) / 255;
		int blue = ((below & 255) * clear + (rgb & 255) * solid) / 255;
		int alpha = Math.max(below >>> 24, solid);
		return alpha << 24 | red << 16 | green << 8 | blue;
	}
}

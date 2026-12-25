package com.runeparser.replay;

/** A picture the game puts on some faces of a model, like the lava on an infernal cape. Some of them keep moving. */
final class Pattern
{
	/** A pattern that moves with speed 1 is back where it was after this many cycles. */
	private static final float ROUND = 128;
	/** How many smaller ones are made. */
	private static final int SMALLER = 4;

	/** The picture, and smaller ones that are each half the size of the one before. 0 is a hole. */
	private final int[][] levels;
	private final int size;
	private final float right;
	private final float down;

	/**
	 * @param pixels a square picture, row by row
	 * @param direction the way it moves as the game has it: 1 up, 2 left, 3 down, 4 right
	 */
	Pattern(int[] pixels, int direction, int speed)
	{
		size = (int) Math.sqrt(pixels.length);
		levels = new int[Math.max(1, Math.min(SMALLER, Integer.numberOfTrailingZeros(size)) + 1)][];
		levels[0] = pixels;
		for (int i = 1; i < levels.length; i++)
		{
			levels[i] = halved(levels[i - 1], size >> i - 1);
		}
		right = (direction == 4 ? speed : direction == 2 ? -speed : 0) / ROUND;
		down = (direction == 3 ? speed : direction == 1 ? -speed : 0) / ROUND;
	}

	private static int[] halved(int[] pixels, int size)
	{
		int half = size / 2;
		int[] small = new int[half * half];
		for (int i = 0; i < small.length; i++)
		{
			int at = i / half * 2 * size + i % half * 2;
			int red = 0;
			int green = 0;
			int blue = 0;
			int count = 0;
			for (int rgb : new int[]{pixels[at], pixels[at + 1], pixels[at + size], pixels[at + size + 1]})
			{
				if (rgb != 0)
				{
					red += rgb >> 16 & 255;
					green += rgb >> 8 & 255;
					blue += rgb & 255;
					count++;
				}
			}
			small[i] = count < 2 ? 0 : Math.max(1, red / count << 16 | green / count << 8 | blue / count);
		}
		return small;
	}

	/**
	 * Which of its sizes to use, so it doesn't sparkle where many of its pixels fall on one of the screen's.
	 *
	 * @param part how much of the pattern something covers
	 * @param pixels how many pixels that is on the screen
	 */
	int level(float part, float pixels)
	{
		double many = part * size * size / pixels;
		return many <= 1 ? 0 : Math.min(levels.length - 1, (int) Math.round(Math.log(many) / Math.log(4)));
	}

	/**
	 * @param x from 0 at its left to 1 at its right; what's beyond that has the colour of its edge
	 * @param y from 0 at its top to 1 at its bottom, where it starts again
	 * @param cycles how long it has been moving
	 * @param level from {@link #level}
	 */
	int at(float x, float y, float cycles, int level)
	{
		int wide = size >> level;
		int column = right == 0 ? Math.max(0, Math.min(wide - 1, (int) (x * wide))) : around(x + right * cycles, wide);
		return levels[level][around(y + down * cycles, wide) * wide + column];
	}

	private static int around(float part, int size)
	{
		return Math.floorMod((int) Math.floor(part * size), size);
	}

	/**
	 * Works out where a face's corners are on its pattern.
	 *
	 * @param face the points of its corners
	 * @param by the points that are the pattern's top left, top right and bottom left
	 * @param on gets an x and a y for each corner
	 * @param first where in that the first goes
	 */
	static void place(float[] x, float[] y, float[] z, int[] face, int[] by, float[] on, int first)
	{
		float[] across = between(x, y, z, by[0], by[1]);
		float[] along = between(x, y, z, by[0], by[2]);
		float width = times(across, across);
		float height = times(along, along);
		float slant = times(across, along);
		float area = width * height - slant * slant;
		for (int i = 0; i < face.length; i++)
		{
			float[] corner = between(x, y, z, by[0], face[i]);
			float toRight = times(corner, across);
			float toBottom = times(corner, along);
			on[first + i * 2] = area == 0 ? 0 : (toRight * height - toBottom * slant) / area;
			on[first + i * 2 + 1] = area == 0 ? 0 : (toBottom * width - toRight * slant) / area;
		}
	}

	private static float[] between(float[] x, float[] y, float[] z, int from, int to)
	{
		return new float[]{x[to] - x[from], y[to] - y[from], z[to] - z[from]};
	}

	private static float times(float[] a, float[] b)
	{
		return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
	}
}

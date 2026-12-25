package com.runeparser.replay;

/** A model in one pose, ready to draw: its own copy, as the game reuses its arrays. */
final class Mesh
{
	/** For a graphic that is over. */
	static final Mesh NOTHING = new Mesh(new float[0], new float[0], new float[0],
		new Faces(new int[0], new int[0], new int[0], new int[0], new int[0], new int[0], null, null));
	/** The game has no model for it. */
	static final Mesh MISSING = new Mesh(new float[0], new float[0], new float[0], NOTHING.faces);

	/** East, down and north of its middle on the floor, in 128ths of a tile. Facing south. */
	final float[] x;
	final float[] y;
	final float[] z;
	final Faces faces;

	Mesh(float[] x, float[] y, float[] z, Faces faces)
	{
		this.x = x;
		this.y = y;
		this.z = z;
		this.faces = faces;
	}

	/** The part that is the same in every pose: which corners each face has, and their colours. */
	static final class Faces
	{
		final int[] a;
		final int[] b;
		final int[] c;
		/** The colour in each corner, as RGB. */
		final int[] colorA;
		final int[] colorB;
		final int[] colorC;
		/** How see-through each face is, 0 to 255; null when none is. */
		final int[] clear;
		/** Which of two faces in the same place is on top; null when that doesn't matter. */
		final byte[] priority;
		/** What's on each face, where the corners' colours are just how much light falls on it; null when nothing is. */
		final Pattern[] patterns;
		/** Where each face's corners are on that: an x and a y for each. */
		final float[] on;

		Faces(int[] a, int[] b, int[] c, int[] colorA, int[] colorB, int[] colorC, int[] clear, byte[] priority)
		{
			this(a, b, c, colorA, colorB, colorC, clear, priority, null, null);
		}

		Faces(int[] a, int[] b, int[] c, int[] colorA, int[] colorB, int[] colorC, int[] clear, byte[] priority, Pattern[] patterns, float[] on)
		{
			this.a = a;
			this.b = b;
			this.c = c;
			this.colorA = colorA;
			this.colorB = colorB;
			this.colorC = colorC;
			this.clear = clear;
			this.priority = priority;
			this.patterns = patterns;
			this.on = on;
		}
	}

	/** Whether there's nothing to draw. */
	boolean isEmpty()
	{
		return faces.a.length == 0;
	}

	/** How high it reaches over the floor. */
	float height()
	{
		float top = 0;
		for (float value : y)
		{
			top = Math.min(top, value);
		}
		return -top;
	}
}

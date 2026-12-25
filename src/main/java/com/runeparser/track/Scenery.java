package com.runeparser.track;

import java.util.List;
import java.util.Map;
import lombok.Value;

/**
 * A room as the game drew it: its floor and everything that stands in and around it. It's for the 3D replay, and kept
 * on this computer. Measured in 128ths of a tile from its south-west corner: x to the east, y down and z to the north.
 */
@Value
public class Scenery
{
	/** In tiles. */
	int width;
	int height;
	/** How deep the floor lies in each corner of the tiles, row by row from the south: one more each way than there are tiles. */
	int[] floor;
	/** The shapes in the room, each once. The first is the floor itself. */
	List<Shape> shapes;
	/** Five numbers for every thing that stands there: its shape, its x, y and z, and how far it's turned in 2048ths. */
	int[] places;
	/** The average colour of the textures in it. */
	Map<Integer, Integer> textures;

	/** Numbers for a thing in {@link #places}. */
	public static final int PLACE = 5;

	/** A model, with the colours as the game has them once the light is on it. */
	@Value
	public static class Shape
	{
		int[] x;
		int[] y;
		int[] z;
		/** The corners of each face. */
		int[] a;
		int[] b;
		int[] c;
		/** The colour in each corner; -1 in the third for a face that is all one colour. */
		int[] colorA;
		int[] colorB;
		int[] colorC;
		/** The texture of each face, -1 for none; null when no face has one. */
		int[] textures;
		/** How see-through each face is, 0 to 255; null when none is. */
		int[] clear;
	}
}

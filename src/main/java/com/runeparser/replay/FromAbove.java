package com.runeparser.replay;

import java.awt.image.BufferedImage;
import java.util.IdentityHashMap;
import java.util.Map;

/** Pictures of graphics as seen from straight above, for the map. North is up. */
final class FromAbove
{
	/** Tiles each way in a picture, with the graphic in the middle. */
	static final int TILES = 3;
	private static final float TILE = 128;
	/** How high the eye is: more than anything on the map. */
	private static final float EYE = 4000;
	private static final int MOST_PICTURES = 300;

	private final Map<Mesh, BufferedImage> pictures = new IdentityHashMap<>();
	private int size;

	/** @param tile how big a tile is on the map, in pixels */
	BufferedImage of(Mesh mesh, double tile)
	{
		int wanted = Math.max(8, (int) Math.round(tile * TILES));
		if (wanted != size || pictures.size() >= MOST_PICTURES)
		{
			pictures.clear();
			size = wanted;
		}
		return pictures.computeIfAbsent(mesh, key -> draw(key, wanted));
	}

	private static BufferedImage draw(Mesh mesh, int size)
	{
		int count = mesh.x.length;
		float[] x = new float[count];
		float[] y = new float[count];
		float[] nearness = new float[count];
		float scale = size / (TILES * TILE);
		for (int i = 0; i < count; i++)
		{
			x[i] = size / 2f + mesh.x[i] * scale;
			y[i] = size / 2f - mesh.z[i] * scale;
			nearness[i] = 1 / Math.max(1, EYE + mesh.y[i]);
		}
		Raster raster = new Raster(size, size);
		raster.clear(0);
		ModelView.faces(raster, mesh.faces, x, y, nearness);
		return raster.image;
	}
}

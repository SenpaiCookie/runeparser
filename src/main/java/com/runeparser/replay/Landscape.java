package com.runeparser.replay;

import com.runeparser.track.Scenery;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A room's {@link Scenery}, put in its place in the world and ready to draw. */
final class Landscape
{
	private static final float TILE = 128;
	/** A full turn in the game's measure. */
	private static final double TURN = 2048;

	/** One thing in the room, its corners where they are in the world. */
	static final class Piece
	{
		final float[] x;
		final float[] y;
		final float[] z;
		final Mesh.Faces faces;
		/** The middle of the box around it. */
		final float middleX;
		final float middleY;
		final float middleZ;
		/** From the middle to its furthest corner. */
		final float reach;
		/** From the middle to its sides. */
		final float wide;
		/** The highest point: y goes down. */
		final float top;
		final float bottom;

		Piece(float[] x, float[] y, float[] z, Mesh.Faces faces)
		{
			this.x = x;
			this.y = y;
			this.z = z;
			this.faces = faces;
			float[] low = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
			float[] high = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			for (int i = 0; i < x.length; i++)
			{
				float[] at = {x[i], y[i], z[i]};
				for (int axis = 0; axis < 3; axis++)
				{
					low[axis] = Math.min(low[axis], at[axis]);
					high[axis] = Math.max(high[axis], at[axis]);
				}
			}
			middleX = (low[0] + high[0]) / 2;
			middleY = (low[1] + high[1]) / 2;
			middleZ = (low[2] + high[2]) / 2;
			wide = Math.max(high[0] - low[0], high[2] - low[2]) / 2;
			top = low[1];
			bottom = high[1];
			reach = (float) Math.sqrt(square(high[0] - low[0]) + square(high[1] - low[1]) + square(high[2] - low[2])) / 2;
		}

		private static float square(float value)
		{
			return value * value;
		}
	}

	final Piece floor;
	/** Everything that stands on the floor. */
	final List<Piece> things = new ArrayList<>();
	private final Scenery scenery;
	private final int tileX;
	private final int tileY;

	/** @param tileX the world tile of its south-west corner */
	Landscape(Scenery scenery, int tileX, int tileY)
	{
		this.scenery = scenery;
		this.tileX = tileX;
		this.tileY = tileY;
		List<Mesh.Faces> faces = new ArrayList<>();
		for (Scenery.Shape shape : scenery.getShapes())
		{
			faces.add(faces(shape, scenery.getTextures()));
		}
		floor = piece(scenery.getShapes().get(0), faces.get(0), 0, 0, 0, 0);
		int[] places = scenery.getPlaces();
		for (int i = 0; i + Scenery.PLACE <= places.length; i += Scenery.PLACE)
		{
			things.add(piece(scenery.getShapes().get(places[i]), faces.get(places[i]), places[i + 1], places[i + 2], places[i + 3],
				places[i + 4] * 2 * Math.PI / TURN));
		}
	}

	private Piece piece(Scenery.Shape shape, Mesh.Faces faces, int x, int y, int z, double turn)
	{
		float sin = (float) Math.sin(turn);
		float cos = (float) Math.cos(turn);
		float east = tileX * TILE + x;
		float north = tileY * TILE + z;
		int count = shape.getX().length;
		float[] worldX = new float[count];
		float[] worldY = new float[count];
		float[] worldZ = new float[count];
		for (int i = 0; i < count; i++)
		{
			worldX[i] = east + shape.getZ()[i] * sin + shape.getX()[i] * cos;
			worldY[i] = y + shape.getY()[i];
			worldZ[i] = north + shape.getZ()[i] * cos - shape.getX()[i] * sin;
		}
		return new Piece(worldX, worldY, worldZ, faces);
	}

	private static Mesh.Faces faces(Scenery.Shape shape, Map<Integer, Integer> textures)
	{
		int count = shape.getA().length;
		int[] colorA = new int[count];
		int[] colorB = new int[count];
		int[] colorC = new int[count];
		for (int i = 0; i < count; i++)
		{
			Integer average = shape.getTextures() == null || shape.getTextures()[i] < 0 ? null : textures.get(shape.getTextures()[i]);
			boolean flat = shape.getColorC()[i] < 0;
			colorA[i] = GameColor.rgb(shape.getColorA()[i], average);
			colorB[i] = flat ? colorA[i] : GameColor.rgb(shape.getColorB()[i], average);
			colorC[i] = flat ? colorA[i] : GameColor.rgb(shape.getColorC()[i], average);
		}
		return new Mesh.Faces(shape.getA(), shape.getB(), shape.getC(), colorA, colorB, colorC, shape.getClear(), null);
	}

	/** How deep the floor lies at a point in the world: less than 0 is up. */
	float floorAt(double x, double z)
	{
		double alongX = Math.max(0, Math.min(scenery.getWidth() - 1e-3, x / TILE - tileX));
		double alongZ = Math.max(0, Math.min(scenery.getHeight() - 1e-3, z / TILE - tileY));
		int column = (int) alongX;
		int row = (int) alongZ;
		double partX = alongX - column;
		double partZ = alongZ - row;
		double south = corner(column, row) * (1 - partX) + corner(column + 1, row) * partX;
		double north = corner(column, row + 1) * (1 - partX) + corner(column + 1, row + 1) * partX;
		return (float) (south * (1 - partZ) + north * partZ);
	}

	private int corner(int column, int row)
	{
		return scenery.getFloor()[row * (scenery.getWidth() + 1) + column];
	}
}

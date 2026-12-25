package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import net.runelite.api.Client;
import net.runelite.api.DecorativeObject;
import net.runelite.api.DynamicObject;
import net.runelite.api.GameObject;
import net.runelite.api.GroundObject;
import net.runelite.api.Model;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.api.Renderable;
import net.runelite.api.SceneTileModel;
import net.runelite.api.SceneTilePaint;
import net.runelite.api.Tile;
import net.runelite.api.TileObject;
import net.runelite.api.WallObject;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;

/**
 * Copies the room you fight in as the game draws it, for the 3D replay. That happens once when a fight starts, and again
 * when you end up somewhere else during it. The same room is only copied the first time: it has a name that follows from
 * what's in it, and kills only keep that name. Client thread only.
 */
class SceneryReader
{
	private static final int TILE = 128;
	/** Tiles around where you can walk that are copied too. */
	static final int MARGIN = 11;
	/** The most tiles each way from where you stand. */
	private static final int REACH = 32;
	/** Different rooms in one fight. */
	private static final int MAX_ROOMS = 6;
	/** The nearest things go first; a forest further on isn't worth a slow replay. */
	private static final int MAX_FACES = 110_000;
	/** The colour of a floor that isn't drawn. */
	private static final int HIDDEN = 12345678;
	/** In a face's third colour: the first is for the whole face, or it isn't drawn. */
	private static final int ONE_COLOR = -1;
	private static final int NOT_DRAWN = -2;
	/** Part of every room's name, to be raised when more is copied than before. */
	private static final int VERSION = 1;

	private final Client client;
	private final BiConsumer<String, Scenery> onRoom;
	/** The rooms that were copied since the client started. */
	private final Set<String> copied = new HashSet<>();
	private Window last;
	private int rooms;

	/** @param onRoom gets each room with its name */
	SceneryReader(Client client, BiConsumer<String, Scenery> onRoom)
	{
		this.client = client;
		this.onRoom = onRoom;
	}

	void reset()
	{
		last = null;
		rooms = 0;
	}

	/** The tiles that are copied, in the scene. */
	private static final class Window
	{
		final int west;
		final int south;
		final int east;
		final int north;
		final int plane;
		final int baseX;
		final int baseY;

		Window(int west, int south, int east, int north, int plane, int baseX, int baseY)
		{
			this.west = west;
			this.south = south;
			this.east = east;
			this.north = north;
			this.plane = plane;
			this.baseX = baseX;
			this.baseY = baseY;
		}

		boolean holds(int worldX, int worldY, int onPlane)
		{
			return onPlane == plane && worldX >= baseX + west && worldY >= baseY + south && worldX < baseX + east && worldY < baseY + north;
		}
	}

	/** Something that stands in the room. */
	private static final class Thing
	{
		final Renderable renderable;
		final int x;
		final int y;
		final int z;
		final int turn;

		Thing(Renderable renderable, int x, int y, int z, int turn)
		{
			this.renderable = renderable;
			this.x = x;
			this.y = y;
			this.z = z;
			this.turn = turn;
		}
	}

	/**
	 * @param arena the tiles you can walk to now
	 * @return which room this is and where, or null when you're still in the last one
	 */
	LookEvent onArena(int tick, TimelineEvent arena)
	{
		Player local = client.getLocalPlayer();
		WorldPoint here = local == null ? null : local.getWorldLocation();
		WorldView view = local == null ? null : local.getWorldView();
		if (here == null || view == null || view.getScene() == null || view.getTileHeights() == null || rooms >= MAX_ROOMS
			|| (last != null && last.holds(here.getX(), here.getY(), here.getPlane())))
		{
			return null;
		}
		Tile[][][] tiles = view.getScene().getTiles();
		Window window = window(view, here, arena);
		if (tiles == null || window.plane >= tiles.length || window.west >= window.east || window.south >= window.north)
		{
			return null;
		}
		last = window;
		rooms++;

		List<Tile> shown = shownTiles(tiles, window);
		List<Thing> things = new ArrayList<>();
		for (Tile tile : shown)
		{
			addThings(tile, window, things);
		}
		String name = nameOf(view, window, shown, things);
		if (copied.add(name))
		{
			double middleX = (here.getX() - window.baseX - window.west + .5) * TILE;
			double middleZ = (here.getY() - window.baseY - window.south + .5) * TILE;
			things.sort(Comparator.comparingDouble(thing -> Math.hypot(thing.x - middleX, thing.z - middleZ)));
			onRoom.accept(name, copy(view, window, shown, things));
		}
		LookEvent event = LookEvent.of(tick, null);
		event.setPlace(new LookEvent.Place(name, window.baseX + window.west, window.baseY + window.south));
		return event;
	}

	private static Window window(WorldView view, WorldPoint here, TimelineEvent arena)
	{
		int baseX = view.getBaseX();
		int baseY = view.getBaseY();
		int x = here.getX() - baseX;
		int y = here.getY() - baseY;
		int west = arena.getX() - baseX;
		int south = arena.getY() - baseY;
		int east = west + arena.getWidth();
		int north = south + arena.getFloor().length() / arena.getWidth();
		return new Window(Math.max(0, Math.max(west - MARGIN, x - REACH)), Math.max(0, Math.max(south - MARGIN, y - REACH)),
			Math.min(view.getSizeX(), Math.min(east + MARGIN, x + REACH + 1)), Math.min(view.getSizeY(), Math.min(north + MARGIN, y + REACH + 1)),
			here.getPlane(), baseX, baseY);
	}

	/** Every tile of your floor. Where it has a hole, those of the floors below it. */
	private static List<Tile> shownTiles(Tile[][][] tiles, Window window)
	{
		List<Tile> shown = new ArrayList<>();
		for (int x = window.west; x < window.east; x++)
		{
			for (int y = window.south; y < window.north; y++)
			{
				boolean covered = false;
				for (int plane = window.plane; plane >= 0 && !covered; plane--)
				{
					Tile tile = tiles[plane] == null || x >= tiles[plane].length || y >= tiles[plane][x].length ? null : tiles[plane][x][y];
					if (tile == null)
					{
						continue;
					}
					shown.add(tile);
					covered = tile.getSceneTilePaint() != null || tile.getSceneTileModel() != null;
					if (tile.getBridge() != null)
					{
						// What's under a bridge
						shown.add(tile.getBridge());
					}
				}
			}
		}
		return shown;
	}

	private static void addThings(Tile tile, Window window, List<Thing> things)
	{
		WallObject wall = tile.getWallObject();
		if (wall != null)
		{
			add(things, window, wall, wall.getRenderable1(), 0, 0, 0);
			add(things, window, wall, wall.getRenderable2(), 0, 0, 0);
		}
		DecorativeObject decoration = tile.getDecorativeObject();
		if (decoration != null)
		{
			add(things, window, decoration, decoration.getRenderable(), decoration.getXOffset(), decoration.getYOffset(), 0);
			add(things, window, decoration, decoration.getRenderable2(), decoration.getXOffset2(), decoration.getYOffset2(), 0);
		}
		GroundObject ground = tile.getGroundObject();
		if (ground != null)
		{
			add(things, window, ground, ground.getRenderable(), 0, 0, 0);
		}
		GameObject[] objects = tile.getGameObjects();
		if (objects == null)
		{
			return;
		}
		for (GameObject object : objects)
		{
			// Something big is on several tiles
			if (object != null && object.getSceneMinLocation().equals(tile.getSceneLocation()))
			{
				add(things, window, object, object.getRenderable(), 0, 0, object.getModelOrientation());
			}
		}
	}

	private static void add(List<Thing> things, Window window, TileObject object, Renderable renderable, int offsetX, int offsetY, int turn)
	{
		// Only the scene itself: never a player or an NPC that is on the tile
		if (renderable instanceof Model || renderable instanceof DynamicObject)
		{
			things.add(new Thing(renderable, object.getX() + offsetX - window.west * TILE, object.getZ(),
				object.getY() + offsetY - window.south * TILE, turn & 2047));
		}
	}

	/** The same for the same room, wherever the game puts it. Things that move are the same in every pose. */
	private static String nameOf(WorldView view, Window window, List<Tile> tiles, List<Thing> things)
	{
		long name = mix(mix(VERSION, window.east - window.west), window.north - window.south);
		for (Tile tile : tiles)
		{
			SceneTilePaint paint = tile.getSceneTilePaint();
			SceneTileModel model = tile.getSceneTileModel();
			name = mix(name, heightAt(view, tile.getRenderLevel(), tile.getSceneLocation().getX(), tile.getSceneLocation().getY()));
			name = paint == null ? mix(name, 0) : mix(mix(mix(name, paint.getSwColor()), paint.getNeColor()), paint.getTexture());
			name = model == null ? mix(name, 0) : mix(mix(name, Arrays.hashCode(model.getTriangleColorA())), Arrays.hashCode(model.getFaceX()));
		}
		for (Thing thing : things)
		{
			name = mix(mix(mix(mix(name, thing.x), thing.y), thing.z), thing.turn);
			name = mix(name, thing.renderable instanceof Model ? ((Model) thing.renderable).getFaceCount() : -1);
		}
		return String.format("%016x", name);
	}

	private static long mix(long into, long value)
	{
		long mixed = (into ^ value) * 0x9E3779B97F4A7C15L;
		return mixed ^ (mixed >>> 32);
	}

	private static int heightAt(WorldView view, int plane, int x, int y)
	{
		int[][] heights = view.getTileHeights()[plane];
		return heights[Math.min(x, heights.length - 1)][Math.min(y, heights[0].length - 1)];
	}

	private Scenery copy(WorldView view, Window window, List<Tile> tiles, List<Thing> things)
	{
		int width = window.east - window.west;
		int height = window.north - window.south;
		int[] floor = new int[(width + 1) * (height + 1)];
		Point before = null;
		for (Tile tile : tiles)
		{
			// The floor you stand on comes first; what's under it in the same place doesn't count
			if (!tile.getSceneLocation().equals(before))
			{
				setHeights(view, window, tile, floor, width);
			}
			before = tile.getSceneLocation();
		}
		Map<Integer, Integer> textures = new TreeMap<>();
		List<Scenery.Shape> shapes = new ArrayList<>();
		shapes.add(floorShape(view, window, tiles));

		Map<Model, Integer> known = new IdentityHashMap<>();
		int[] places = new int[things.size() * Scenery.PLACE];
		int count = 0;
		int faces = 0;
		for (Thing thing : things)
		{
			boolean fixed = thing.renderable instanceof Model;
			Integer shape = fixed ? known.get((Model) thing.renderable) : null;
			if (shape == null)
			{
				Model model = fixed ? (Model) thing.renderable : modelNow((DynamicObject) thing.renderable);
				Scenery.Shape copy = model == null ? null : shape(model);
				if (copy == null || faces + copy.getA().length > MAX_FACES)
				{
					continue;
				}
				shape = shapes.size();
				shapes.add(copy);
				if (fixed)
				{
					// One that moves is posed in a model the game uses again for the next
					known.put(model, shape);
				}
			}
			faces += shapes.get(shape).getA().length;
			places[count++] = shape;
			places[count++] = thing.x;
			places[count++] = thing.y;
			places[count++] = thing.z;
			places[count++] = thing.turn;
			if (faces > MAX_FACES)
			{
				break;
			}
		}
		for (Scenery.Shape shape : shapes)
		{
			for (int i = 0; shape.getTextures() != null && i < shape.getTextures().length; i++)
			{
				if (shape.getTextures()[i] >= 0)
				{
					textures.computeIfAbsent(shape.getTextures()[i], texture -> client.getTextureProvider().getDefaultColor(texture));
				}
			}
		}
		return new Scenery(width, height, floor, shapes, Arrays.copyOf(places, count), textures);
	}

	private static Model modelNow(DynamicObject object)
	{
		Model model = object.getModelZbuf();
		return model == null ? object.getModel() : model;
	}

	private static void setHeights(WorldView view, Window window, Tile tile, int[] floor, int width)
	{
		int x = tile.getSceneLocation().getX();
		int y = tile.getSceneLocation().getY();
		for (int corner = 0; corner < 4; corner++)
		{
			int east = corner & 1;
			int north = corner >> 1;
			floor[(y + north - window.south) * (width + 1) + x + east - window.west] = heightAt(view, tile.getRenderLevel(), x + east, y + north);
		}
	}

	private static Scenery.Shape floorShape(WorldView view, Window window, List<Tile> tiles)
	{
		ShapeBuilder shape = new ShapeBuilder();
		for (Tile tile : tiles)
		{
			int x = tile.getSceneLocation().getX();
			int y = tile.getSceneLocation().getY();
			int west = (x - window.west) * TILE;
			int south = (y - window.south) * TILE;
			SceneTilePaint paint = tile.getSceneTilePaint();
			if (paint != null && paint.getNeColor() != HIDDEN)
			{
				int level = tile.getRenderLevel();
				int sw = shape.corner(west, heightAt(view, level, x, y), south);
				int se = shape.corner(west + TILE, heightAt(view, level, x + 1, y), south);
				int ne = shape.corner(west + TILE, heightAt(view, level, x + 1, y + 1), south + TILE);
				int nw = shape.corner(west, heightAt(view, level, x, y + 1), south + TILE);
				shape.face(ne, nw, se, paint.getNeColor(), paint.getNwColor(), paint.getSeColor(), paint.getTexture());
				shape.face(sw, se, nw, paint.getSwColor(), paint.getSeColor(), paint.getNwColor(), paint.getTexture());
			}
			SceneTileModel model = tile.getSceneTileModel();
			if (model != null)
			{
				addFloor(shape, model, window);
			}
		}
		return shape.build();
	}

	/** A tile with more than one kind of floor on it. Its corners are measured from the corner of the scene. */
	private static void addFloor(ShapeBuilder shape, SceneTileModel model, Window window)
	{
		int first = shape.corners;
		for (int i = 0; i < model.getVertexX().length; i++)
		{
			shape.corner(model.getVertexX()[i] - window.west * TILE, model.getVertexY()[i], model.getVertexZ()[i] - window.south * TILE);
		}
		int[] textures = model.getTriangleTextureId();
		for (int i = 0; i < model.getFaceX().length; i++)
		{
			if (model.getTriangleColorA()[i] != HIDDEN)
			{
				shape.face(first + model.getFaceX()[i], first + model.getFaceY()[i], first + model.getFaceZ()[i], model.getTriangleColorA()[i],
					model.getTriangleColorB()[i], model.getTriangleColorC()[i], textures == null ? -1 : textures[i]);
			}
		}
	}

	/** @return null when there's nothing to see of it */
	private static Scenery.Shape shape(Model model)
	{
		int count = model.getFaceCount();
		int[] third = model.getFaceColors3();
		if (count == 0 || third == null)
		{
			return null;
		}
		byte[] clear = model.getFaceTransparencies();
		short[] textures = model.getFaceTextures();
		int corners = model.getVerticesCount();
		ShapeBuilder shape = new ShapeBuilder();
		for (int i = 0; i < corners; i++)
		{
			shape.corner(Math.round(model.getVerticesX()[i]), Math.round(model.getVerticesY()[i]), Math.round(model.getVerticesZ()[i]));
		}
		for (int i = 0; i < count; i++)
		{
			int see = clear == null ? 0 : clear[i] & 0xFF;
			// The last values of transparency aren't drawn either
			if (third[i] != NOT_DRAWN && see < 254)
			{
				boolean flat = third[i] == ONE_COLOR;
				shape.face(model.getFaceIndices1()[i], model.getFaceIndices2()[i], model.getFaceIndices3()[i], model.getFaceColors1()[i],
					flat ? 0 : model.getFaceColors2()[i], third[i], textures == null ? -1 : textures[i]);
				shape.clear(see);
			}
		}
		return shape.faces == 0 ? null : shape.build();
	}

	/** Collects corners and faces. */
	private static final class ShapeBuilder
	{
		private int[][] points = new int[3][256];
		private int[][] sides = new int[8][256];
		private int corners;
		private int faces;
		private boolean textured;
		private boolean seeThrough;

		int corner(int x, int y, int z)
		{
			points = grown(points, corners);
			points[0][corners] = x;
			points[1][corners] = y;
			points[2][corners] = z;
			return corners++;
		}

		void face(int a, int b, int c, int colorA, int colorB, int colorC, int texture)
		{
			sides = grown(sides, faces);
			int[] values = {a, b, c, colorA, colorB, colorC, texture, 0};
			for (int i = 0; i < values.length; i++)
			{
				sides[i][faces] = values[i];
			}
			textured |= texture >= 0;
			faces++;
		}

		/** For the last face. */
		void clear(int value)
		{
			sides[7][faces - 1] = value;
			seeThrough |= value > 0;
		}

		private static int[][] grown(int[][] arrays, int count)
		{
			if (count < arrays[0].length)
			{
				return arrays;
			}
			int[][] bigger = new int[arrays.length][];
			for (int i = 0; i < arrays.length; i++)
			{
				bigger[i] = Arrays.copyOf(arrays[i], count * 2);
			}
			return bigger;
		}

		Scenery.Shape build()
		{
			return new Scenery.Shape(cut(points[0], corners), cut(points[1], corners), cut(points[2], corners), cut(sides[0], faces),
				cut(sides[1], faces), cut(sides[2], faces), cut(sides[3], faces), cut(sides[4], faces), cut(sides[5], faces),
				textured ? cut(sides[6], faces) : null, seeThrough ? cut(sides[7], faces) : null);
		}

		private static int[] cut(int[] values, int count)
		{
			return Arrays.copyOf(values, count);
		}
	}
}

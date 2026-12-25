package com.runeparser.track;

import com.google.gson.Gson;
import com.runeparser.rank.KillReport;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.DynamicObject;
import net.runelite.api.GameObject;
import net.runelite.api.Model;
import net.runelite.api.NPC;
import net.runelite.api.Point;
import net.runelite.api.Renderable;
import net.runelite.api.SceneTilePaint;
import net.runelite.api.Tile;
import net.runelite.api.WallObject;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SceneryReaderTest
{
	/** In the scene; you stand on 50, 50 and can walk from 48 to 52 and from 49 to 52. */
	private static final int WEST = 48 - SceneryReader.MARGIN;
	private static final int SOUTH = 49 - SceneryReader.MARGIN;
	private static final int WIDTH = 5 + 2 * SceneryReader.MARGIN;
	private static final int HEIGHT = 4 + 2 * SceneryReader.MARGIN;
	private static final int HIDDEN = 12345678;

	private FakeGame game;
	private FakeGame.Monster graardor;
	/** What stands on each tile. */
	private final GameObject[][][] objects = new GameObject[104][104][];
	private final WallObject[][] walls = new WallObject[104][104];
	private int floorColor = 6000;
	private final Model pillar = model(3, 77);

	@Before
	public void setUp() throws Exception
	{
		game = new FakeGame();
		game.login();
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		game.collision = new int[104][104];
		for (int[] column : game.collision)
		{
			Arrays.fill(column, CollisionDataFlag.BLOCK_MOVEMENT_FLOOR);
		}
		for (int x = 48; x < 53; x++)
		{
			Arrays.fill(game.collision[x], 49, 53, 0);
		}
		game.heights = new int[4][105][105];
		for (int x = 0; x < 105; x++)
		{
			Arrays.fill(game.heights[0][x], -10 * x);
		}
		game.tiles = new Tile[4][104][104];
		for (int x = 0; x < 104; x++)
		{
			for (int y = 0; y < 104; y++)
			{
				game.tiles[0][x][y] = tile(x, y);
			}
		}
	}

	private Tile tile(int x, int y)
	{
		SceneTilePaint paint = FakeGame.fake(SceneTilePaint.class, asked -> "getTexture".equals(asked) ? (Object) (-1)
			: x == 60 && y == 60 ? HIDDEN : asked.endsWith("Color") ? floorColor : null);
		return FakeGame.fake(Tile.class, asked ->
		{
			switch (asked)
			{
				case "getSceneLocation":
					return new Point(x, y);
				case "getSceneTilePaint":
					return paint;
				case "getGameObjects":
					return objects[x][y];
				case "getWallObject":
					return walls[x][y];
				default:
					return null;
			}
		});
	}

	/** One face that shows, one that is hidden and one that is see-through. */
	private static Model model(int faces, int color)
	{
		return FakeGame.fake(Model.class, asked ->
		{
			switch (asked)
			{
				case "getFaceCount":
					return faces;
				case "getVerticesCount":
					return 3;
				case "getVerticesX":
					return new float[]{0, 64, 0, 999};
				case "getVerticesY":
					return new float[]{0, 0, -200, 999};
				case "getVerticesZ":
					return new float[]{0, 0, 64, 999};
				case "getFaceIndices1":
					return new int[]{0, 0, 0};
				case "getFaceIndices2":
					return new int[]{1, 1, 1};
				case "getFaceIndices3":
					return new int[]{2, 2, 2};
				case "getFaceColors1":
				case "getFaceColors2":
					return new int[]{color, color, color};
				case "getFaceColors3":
					return new int[]{-1, -2, color};
				case "getFaceTransparencies":
					return new byte[]{0, 0, 100};
				default:
					return null;
			}
		});
	}

	/** Something on a tile and, when it's bigger, the ones next to it. */
	private void place(Renderable renderable, int x, int y, int size, int turn)
	{
		GameObject object = FakeGame.fake(GameObject.class, asked ->
		{
			switch (asked)
			{
				case "getRenderable":
					return renderable;
				case "getSceneMinLocation":
					return new Point(x, y);
				case "getX":
					return x * 128 + size * 64;
				case "getY":
					return y * 128 + size * 64;
				case "getZ":
					return -500;
				case "getModelOrientation":
					return turn;
				default:
					return null;
			}
		});
		for (int tileX = x; tileX < x + size; tileX++)
		{
			for (int tileY = y; tileY < y + size; tileY++)
			{
				objects[tileX][tileY] = new GameObject[]{null, object};
			}
		}
	}

	private KillRecord fight()
	{
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 20);
		game.ticks(3);
		game.die(graardor);
		game.ticks(12);
		return game.kills.get(game.kills.size() - 1);
	}

	private static List<LookEvent.Place> places(KillRecord kill)
	{
		return kill.getLooks().stream().map(LookEvent::getPlace).filter(Objects::nonNull).collect(Collectors.toList());
	}

	@Test
	public void theRoomIsCopiedOnceAndEveryKillSaysWhereItWas()
	{
		KillRecord first = fight();
		assertEquals(1, places(first).size());
		LookEvent.Place place = places(first).get(0);
		assertEquals(3150 + WEST, place.getX());
		assertEquals(3149 + SOUTH, place.getY());
		assertEquals(1, game.rooms.size());
		Scenery room = game.rooms.get(place.getRoom());
		assertEquals(WIDTH, room.getWidth());
		assertEquals(HEIGHT, room.getHeight());

		game.rooms.clear();
		graardor = new FakeGame.Monster(2215, "General Graardor", 8);
		KillRecord second = fight();
		assertEquals(place, places(second).get(0));
		assertTrue("It's there already", game.rooms.isEmpty());
	}

	@Test
	public void theFloorHasItsColorsAndHeights()
	{
		Scenery room = game.rooms.get(places(fight()).get(0).getRoom());
		assertEquals((WIDTH + 1) * (HEIGHT + 1), room.getFloor().length);
		assertEquals(-10 * WEST, room.getFloor()[0]);
		assertEquals("One tile to the east", -10 * (WEST + 1), room.getFloor()[1]);
		assertEquals("Along the north", -10 * WEST, room.getFloor()[HEIGHT * (WIDTH + 1)]);
		Scenery.Shape floor = room.getShapes().get(0);
		assertEquals("Two for each tile but the one that isn't drawn", (WIDTH * HEIGHT - 1) * 2, floor.getA().length);
		assertEquals(6000, floor.getColorA()[0]);
		assertNull(floor.getTextures());
	}

	@Test
	public void whatStandsInTheRoomIsCopiedButNobodyInIt()
	{
		place(pillar, 49, 50, 2, 512);
		place(pillar, 45, 50, 1, 0);
		place(FakeGame.fake(NPC.class, asked -> null), 50, 52, 1, 0);
		// Too far away
		place(pillar, 90, 90, 1, 0);
		Model flame = model(1, 5);
		place(FakeGame.fake(DynamicObject.class, asked -> asked.startsWith("getModel") ? flame : null), 47, 47, 1, 0);
		walls[46][46] = FakeGame.fake(WallObject.class, asked -> "getRenderable1".equals(asked) ? pillar : null);
		Scenery room = game.rooms.get(places(fight()).get(0).getRoom());

		assertEquals("The floor, the pillar and the flame", 3, room.getShapes().size());
		assertEquals(4 * Scenery.PLACE, room.getPlaces().length);
		int[] nearest = Arrays.copyOf(room.getPlaces(), Scenery.PLACE);
		assertArrayEquals("Once, though it's on four tiles", new int[]{1, (50 - WEST) * 128, -500, (51 - SOUTH) * 128, 512}, nearest);

		Scenery.Shape shape = room.getShapes().get(1);
		assertArrayEquals("Not the one that the game doesn't draw", new int[]{-1, 77}, shape.getColorC());
		assertArrayEquals(new int[]{0, 100}, shape.getClear());
		assertArrayEquals("Only the corners it uses", new int[]{0, 0, -200}, shape.getY());
	}

	@Test
	public void anotherRoomHasAnotherName()
	{
		String before = places(fight()).get(0).getRoom();
		graardor = new FakeGame.Monster(2215, "General Graardor", 8);
		place(pillar, 45, 50, 1, 0);
		String with = places(fight()).get(0).getRoom();
		assertNotEquals(before, with);
		graardor = new FakeGame.Monster(2215, "General Graardor", 9);
		place(pillar, 45, 50, 1, 512);
		assertNotEquals("Turned", with, places(fight()).get(0).getRoom());
		assertEquals(3, game.rooms.size());
	}

	@Test
	public void aRoomIsTheSameAfterItWasSaved()
	{
		place(pillar, 49, 50, 2, 512);
		Scenery room = game.rooms.get(places(fight()).get(0).getRoom());
		Gson gson = new Gson();
		assertEquals(room, gson.fromJson(gson.toJson(room), Scenery.class));
	}

	@Test
	public void theRoomIsNeverUploaded()
	{
		KillRecord kill = fight();
		String upload = new Gson().toJson(KillReport.from(kill, "id", "test", true));
		assertFalse(upload.contains(places(kill).get(0).getRoom()));
	}
}

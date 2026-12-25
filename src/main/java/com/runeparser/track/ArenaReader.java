package com.runeparser.track;

import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;

/**
 * The room you fight in, for the replay on the website: the tiles you can walk to and the walls between them. It
 * comes from the game's own map for walking, read when the fight starts and again when something in the room changed
 * or you went far from where you were. Client thread only.
 */
class ArenaReader
{
	/** Tiles kept each way from where you stood when it was read. */
	static final int REACH = 32;
	/** This far from there, the room around where you are now is read. */
	private static final int MOVED_TILES = 16;
	/** Enough for a floor that falls apart piece by piece. */
	private static final int MAX_CHANGES = 40;

	/* What a tile's digit in the timeline adds up to */
	private static final int WALKABLE = 1;
	private static final int WALL_NORTH = 2;
	private static final int WALL_EAST = 4;

	private final Client client;
	private WorldPoint center;
	private boolean changed;
	private TimelineEvent last;
	private int events;

	ArenaReader(Client client)
	{
		this.client = client;
	}

	void reset()
	{
		center = null;
		changed = false;
		last = null;
		events = 0;
	}

	/** Something in the scene came or went, so tiles may be blocked now, or free. */
	void onSceneChanged()
	{
		changed = true;
	}

	/** @return the room when it's new or changed since the last tick, else null */
	TimelineEvent onGameTick(int tick)
	{
		Player local = client.getLocalPlayer();
		WorldPoint here = local == null ? null : local.getWorldLocation();
		if (here == null || events >= MAX_CHANGES)
		{
			return null;
		}
		if (center == null || center.getPlane() != here.getPlane() || center.distanceTo2D(here) > MOVED_TILES)
		{
			center = here;
			changed = true;
		}
		if (!changed)
		{
			return null;
		}
		changed = false;
		TimelineEvent arena = read(local.getWorldView(), here, tick);
		if (arena == null || isSame(arena, last))
		{
			return null;
		}
		last = arena;
		events++;
		return arena;
	}

	private static boolean isSame(TimelineEvent arena, TimelineEvent before)
	{
		return before != null && arena.getX().equals(before.getX()) && arena.getY().equals(before.getY())
			&& arena.getPlane().equals(before.getPlane()) && arena.getWidth().equals(before.getWidth())
			&& arena.getFloor().equals(before.getFloor());
	}

	private TimelineEvent read(WorldView view, WorldPoint here, int tick)
	{
		CollisionData[] maps = view == null ? null : view.getCollisionMaps();
		if (maps == null || here.getPlane() >= maps.length || maps[here.getPlane()] == null)
		{
			return null;
		}
		int[][] flags = maps[here.getPlane()].getFlags();
		int side = 2 * REACH + 1;
		// The corner of what's kept, in the scene
		int west = center.getX() - REACH - view.getBaseX();
		int south = center.getY() - REACH - view.getBaseY();

		// From your own tile to every tile you can walk to
		boolean[][] reached = new boolean[side][side];
		int[] queue = new int[side * side];
		int startX = here.getX() - view.getBaseX() - west;
		int startY = here.getY() - view.getBaseY() - south;
		reached[startX][startY] = true;
		queue[0] = startX * side + startY;
		int minX = startX;
		int maxX = startX;
		int minY = startY;
		int maxY = startY;
		for (int next = 0, size = 1; next < size; next++)
		{
			int x = queue[next] / side;
			int y = queue[next] % side;
			minX = Math.min(minX, x);
			maxX = Math.max(maxX, x);
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y);
			for (int direction = 0; direction < 4; direction++)
			{
				int dx = direction == 0 ? 1 : direction == 1 ? -1 : 0;
				int dy = direction == 2 ? 1 : direction == 3 ? -1 : 0;
				int toX = x + dx;
				int toY = y + dy;
				if (toX >= 0 && toY >= 0 && toX < side && toY < side && !reached[toX][toY]
					&& canStep(flags, west + x, south + y, dx, dy))
				{
					reached[toX][toY] = true;
					queue[size++] = toX * side + toY;
				}
			}
		}

		StringBuilder floor = new StringBuilder((maxX - minX + 1) * (maxY - minY + 1));
		for (int y = minY; y <= maxY; y++)
		{
			for (int x = minX; x <= maxX; x++)
			{
				int tile = reached[x][y] ? WALKABLE : 0;
				if (tile != 0 && y < maxY && reached[x][y + 1] && isWallBetween(flags, west + x, south + y, 0, 1))
				{
					tile += WALL_NORTH;
				}
				if (tile != 0 && x < maxX && reached[x + 1][y] && isWallBetween(flags, west + x, south + y, 1, 0))
				{
					tile += WALL_EAST;
				}
				floor.append((char) ('0' + tile));
			}
		}
		return TimelineEvent.arena(tick, view.getBaseX() + west + minX, view.getBaseY() + south + minY, here.getPlane(),
			maxX - minX + 1, floor.toString());
	}

	private static boolean isWallBetween(int[][] flags, int x, int y, int dx, int dy)
	{
		return !canStep(flags, x, y, dx, dy) || !canStep(flags, x + dx, y + dy, -dx, -dy);
	}

	/** Whether the game lets you walk one tile over, by what's on that tile and on its side facing you. */
	private static boolean canStep(int[][] flags, int x, int y, int dx, int dy)
	{
		int toX = x + dx;
		int toY = y + dy;
		if (toX < 0 || toY < 0 || toX >= flags.length || toY >= flags[toX].length)
		{
			return false;
		}
		int side = dx > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST : dx < 0 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
			: dy > 0 ? CollisionDataFlag.BLOCK_MOVEMENT_SOUTH : CollisionDataFlag.BLOCK_MOVEMENT_NORTH;
		return (flags[toX][toY] & (CollisionDataFlag.BLOCK_MOVEMENT_FULL | side)) == 0;
	}
}

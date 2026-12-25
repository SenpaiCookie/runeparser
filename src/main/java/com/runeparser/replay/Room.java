package com.runeparser.replay;

import com.runeparser.track.TimelineEvent;
import java.util.ArrayDeque;
import java.util.Deque;

/** The room you fought in from a tick on: where you can walk, and where the walls are. */
final class Room
{
	private static final int OPEN = 1;
	private static final int WALL_NORTH = 2;
	private static final int WALL_EAST = 4;

	final int tick;
	final int x;
	final int y;
	final int width;
	final int height;
	private final String floor;
	/** The tiles you can't walk on that go on to the edge of what was recorded, so they're outside the room. */
	private final boolean[] outside;

	private Room(TimelineEvent event)
	{
		tick = event.getTick();
		x = event.getX();
		y = event.getY();
		width = event.getWidth();
		floor = event.getFloor();
		height = floor.length() / width;
		outside = findOutside();
	}

	/** @return null when the event doesn't hold a whole room */
	static Room of(TimelineEvent event)
	{
		return event.getX() == null || event.getY() == null || event.getWidth() == null || event.getWidth() <= 0 || event.getFloor() == null
			|| event.getFloor().length() < event.getWidth() ? null : new Room(event);
	}

	boolean isOpen(int tileX, int tileY)
	{
		return (digit(tileX, tileY) & OPEN) != 0;
	}

	/** A pillar or a hole inside the room. */
	boolean isSolid(int tileX, int tileY)
	{
		return contains(tileX, tileY) && !isOpen(tileX, tileY) && !outside[(tileY - y) * width + tileX - x];
	}

	/** Whether something stops you going from a tile to the one next to it. */
	boolean isWall(int tileX, int tileY, int dx, int dy)
	{
		if (!isOpen(tileX, tileY) || !isOpen(tileX + dx, tileY + dy))
		{
			return true;
		}
		if (dy != 0)
		{
			return (digit(tileX, dy > 0 ? tileY : tileY - 1) & WALL_NORTH) != 0;
		}
		return (digit(dx > 0 ? tileX : tileX - 1, tileY) & WALL_EAST) != 0;
	}

	private boolean contains(int tileX, int tileY)
	{
		return tileX >= x && tileY >= y && tileX < x + width && tileY < y + height;
	}

	private int digit(int tileX, int tileY)
	{
		return contains(tileX, tileY) ? floor.charAt((tileY - y) * width + tileX - x) - '0' : 0;
	}

	private boolean[] findOutside()
	{
		boolean[] found = new boolean[width * height];
		Deque<int[]> todo = new ArrayDeque<>();
		for (int i = 0; i < width; i++)
		{
			visit(found, todo, x + i, y);
			visit(found, todo, x + i, y + height - 1);
		}
		for (int i = 0; i < height; i++)
		{
			visit(found, todo, x, y + i);
			visit(found, todo, x + width - 1, y + i);
		}
		while (!todo.isEmpty())
		{
			int[] tile = todo.pop();
			visit(found, todo, tile[0] + 1, tile[1]);
			visit(found, todo, tile[0] - 1, tile[1]);
			visit(found, todo, tile[0], tile[1] + 1);
			visit(found, todo, tile[0], tile[1] - 1);
		}
		return found;
	}

	private void visit(boolean[] found, Deque<int[]> todo, int tileX, int tileY)
	{
		if (!contains(tileX, tileY) || isOpen(tileX, tileY) || found[(tileY - y) * width + tileX - x])
		{
			return;
		}
		found[(tileY - y) * width + tileX - x] = true;
		todo.push(new int[]{tileX, tileY});
	}
}

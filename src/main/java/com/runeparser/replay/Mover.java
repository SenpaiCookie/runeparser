package com.runeparser.replay;

import com.runeparser.track.LookEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** You or an NPC through the fight: where it stood, and for the 3D view what it looked like. */
final class Mover
{
	/** Nobody walks further in a tick; what does is somewhere else at once. */
	private static final int LONGEST_STEP = 2;

	/** Null when it's you. */
	final Integer index;
	/** The NPC id it appeared with; null when it's you or not known. */
	Integer id;
	String name;
	/** Its width in tiles. */
	int size = 1;
	/** The tick it disappeared; null when it was there until the end. */
	Integer gone;
	/** Where it came from when it was already on its way as it appeared; null when it just stood there. */
	Step from;
	/** Something the boss sends across the room, that can't be hit. */
	boolean hazard;
	final List<Step> steps = new ArrayList<>();
	/** What it looked like from each of these ticks on, everything filled in. */
	final List<LookEvent> looks = new ArrayList<>();

	Mover(Integer index)
	{
		this.index = index;
	}

	/** A tile it stood on from a tick on. */
	static final class Step
	{
		final int tick;
		final int x;
		final int y;

		Step(int tick, int x, int y)
		{
			this.tick = tick;
			this.x = x;
			this.y = y;
		}
	}

	/** Notes that it stands on a tile. */
	void stand(int tick, int x, int y)
	{
		Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
		if (last == null || last.x != x || last.y != y)
		{
			steps.add(new Step(tick, x, y));
		}
	}

	boolean isHere(double tick)
	{
		return !steps.isEmpty() && tick >= steps.get(0).tick && (gone == null || tick < gone);
	}

	/**
	 * Its south-west tile as it's seen at a moment, or null before its first step. The game puts everybody on their new
	 * tile when a tick starts, and shows them walking there until it ends.
	 */
	double[] at(double tick)
	{
		Step to = trueTile(tick);
		if (to == null)
		{
			return null;
		}
		int[] stride = stride(tick);
		double left = stride == null ? 0 : 1 - (tick - to.tick);
		return stride == null ? new double[]{to.x, to.y} : new double[]{to.x - stride[0] * left, to.y - stride[1] * left};
	}

	/** The south-west tile the game has it on, whatever it looks like; null before its first step. */
	Step trueTile(double tick)
	{
		int i = stepAt(tick);
		return i < 0 ? null : steps.get(i);
	}

	/** How it's moving at a moment, in tiles a tick; null when it stands still. */
	int[] stride(double tick)
	{
		int i = stepAt(tick);
		Step before = i > 0 ? steps.get(i - 1) : i == 0 ? from : null;
		if (before == null || tick - steps.get(i).tick >= 1)
		{
			return null;
		}
		int east = steps.get(i).x - before.x;
		int north = steps.get(i).y - before.y;
		return Math.max(Math.abs(east), Math.abs(north)) > LONGEST_STEP ? null : new int[]{east, north};
	}

	private int stepAt(double tick)
	{
		int low = 0;
		int high = steps.size() - 1;
		while (low <= high)
		{
			int middle = (low + high) >>> 1;
			if (steps.get(middle).tick <= tick)
			{
				low = middle + 1;
			}
			else
			{
				high = middle - 1;
			}
		}
		return high;
	}

	/** Since when it has stood the way it does, as that can be an animation that ends. */
	int standsSince(double tick)
	{
		int since = steps.isEmpty() ? 0 : steps.get(0).tick;
		Integer stand = looks.isEmpty() ? null : looks.get(0).getStand();
		for (LookEvent look : looks)
		{
			if (look.getTick() <= tick && !Objects.equals(stand, look.getStand()))
			{
				stand = look.getStand();
				since = look.getTick();
			}
		}
		return since;
	}

	/** What it looked like, or null when that wasn't recorded. */
	LookEvent lookAt(double tick)
	{
		LookEvent found = null;
		for (LookEvent look : looks)
		{
			if (look.getTick() > tick)
			{
				// It was already there when the first look was recorded
				return found == null ? look : found;
			}
			found = look;
		}
		return found;
	}
}

package com.runeparser.replay;

import java.util.HashMap;
import java.util.Map;

/** Lets things in the room become see-through and solid again little by little, so nothing pops in and out while it plays. */
final class Fading
{
	/** How long something stays see-through after it was last in the way, in ticks. */
	private static final double HOLD = 1;
	/** How much it changes in a tick, out of 255. */
	private static final double SPEED = 700;
	/** After a bigger step than this it wasn't playing, so everything is as it should be at once. */
	private static final double JUMP = .5;

	private final Map<Object, Amount> amounts = new HashMap<>();
	private double last;
	private double passed;

	private static final class Amount
	{
		double now;
		int wanted;
		double until;
	}

	void clear()
	{
		amounts.clear();
	}

	/** The moment that is going to be drawn. */
	void moveTo(double tick)
	{
		passed = tick - last;
		last = tick;
	}

	/**
	 * @param wanted how see-through it should be, from 0 to 255
	 * @return how see-through it is now
	 */
	int of(Object thing, int wanted)
	{
		Amount amount = amounts.get(thing);
		boolean isNew = amount == null;
		if (isNew)
		{
			if (wanted == 0)
			{
				return 0;
			}
			amount = new Amount();
			amounts.put(thing, amount);
		}
		if (passed <= 0 || passed > JUMP)
		{
			amount.now = wanted;
			amount.wanted = wanted;
			amount.until = last + HOLD;
			return wanted;
		}
		if (wanted >= amount.wanted)
		{
			amount.wanted = wanted;
			amount.until = last + HOLD;
		}
		else if (last >= amount.until)
		{
			amount.wanted = wanted;
		}
		double step = SPEED * passed;
		amount.now += Math.max(-step, Math.min(step, amount.wanted - amount.now));
		return (int) Math.round(amount.now);
	}
}

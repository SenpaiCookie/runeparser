package com.runeparser.track;

import java.util.List;

/**
 * Hitsplats that show as yours but aren't damage: when Ocellus starts his second phase, the game shows the
 * hitpoints he has left (5,250 and up) as one hit by you.
 */
public final class ImpossibleHits
{
	/** No attack comes near this. The rankings server refuses kills with a hit above it. */
	private static final int MAX_HIT = 5000;

	private ImpossibleHits()
	{
	}

	static boolean isImpossible(int amount)
	{
		return amount > MAX_HIT;
	}

	/**
	 * Takes them out of a kill saved before they were recognised, whose timeline is loaded.
	 *
	 * @return how much damage the kill had too much
	 */
	public static int removeFrom(KillRecord kill)
	{
		List<TimelineEvent> timeline = kill.getTimeline();
		if (timeline == null)
		{
			return 0;
		}
		int removed = 0;
		for (TimelineEvent event : timeline)
		{
			if (TimelineEvent.HIT.equals(event.getType()) && event.getHits() != null)
			{
				removed += event.getHits().stream().filter(ImpossibleHits::isImpossible).mapToInt(Integer::intValue).sum();
			}
		}
		if (removed == 0)
		{
			return 0;
		}
		timeline.removeIf(event -> TimelineEvent.HIT.equals(event.getType()) && event.getHits() != null
			&& !event.getHits().isEmpty() && event.getHits().stream().allMatch(ImpossibleHits::isImpossible));
		for (TimelineEvent event : timeline)
		{
			if (TimelineEvent.HIT.equals(event.getType()) && event.getHits() != null)
			{
				event.getHits().removeIf(ImpossibleHits::isImpossible);
			}
		}
		if (removed >= kill.getDamage())
		{
			// Already taken off, but the timeline wasn't saved after it
			return 0;
		}
		kill.setDamage(kill.getDamage() - removed);
		kill.setDps(kill.getDamage() / Math.max(1, kill.getDurationSeconds()));
		return removed;
	}
}

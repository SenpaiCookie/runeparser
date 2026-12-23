package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ImpossibleHitsTest
{
	@Test
	public void takesThemOutOfASavedKillOnce()
	{
		KillRecord kill = kill();
		assertEquals(7610, ImpossibleHits.removeFrom(kill));
		assertEquals(50, kill.getDamage());
		assertEquals(5.0, kill.getDps(), 0.001);
		assertEquals(Arrays.asList(30), kill.getTimeline().get(0).getHits());
		assertEquals(Arrays.asList(20), kill.getTimeline().get(1).getHits());
		assertEquals(2, kill.getTimeline().size());
		assertEquals(0, ImpossibleHits.removeFrom(kill));

		// The old timeline again, because the new one couldn't be saved
		kill.setTimeline(kill().getTimeline());
		assertEquals(0, ImpossibleHits.removeFrom(kill));
		assertEquals(50, kill.getDamage());
		assertEquals(2, kill.getTimeline().size());
	}

	@Test
	public void leavesOtherKillsAlone()
	{
		KillRecord kill = new KillRecord();
		assertEquals(0, ImpossibleHits.removeFrom(kill));
		kill.setTimeline(new ArrayList<>(Arrays.asList(hit(0, 110), TimelineEvent.hp(1, 100))));
		kill.setDamage(110);
		assertEquals(0, ImpossibleHits.removeFrom(kill));
		assertEquals(110, kill.getDamage());
		assertEquals(2, kill.getTimeline().size());
	}

	private static KillRecord kill()
	{
		KillRecord kill = new KillRecord();
		kill.setDamage(7660);
		kill.setDurationSeconds(10);
		kill.setTimeline(new ArrayList<>(Arrays.asList(hit(0, 30), hit(5, 7610), hit(6, 20))));
		return kill;
	}

	private static TimelineEvent hit(int tick, Integer... hits)
	{
		List<Integer> amounts = new ArrayList<>(Arrays.asList(hits));
		return TimelineEvent.hit(tick, amounts, null, null, false);
	}
}

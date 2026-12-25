package com.runeparser.track;

import com.google.gson.Gson;
import com.runeparser.track.Comparison.Verdict;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ComparisonTest
{
	private final List<KillRecord> kills = new ArrayList<>();

	/** A kill after those there are, in as many seconds. */
	private KillRecord kill(double seconds, int ticksLost, int damageTaken)
	{
		KillRecord kill = new KillRecord();
		kill.setBoss("Vardorvis");
		kill.setTeamSize(1);
		kill.setTimestamp(1000 + kills.size());
		kill.setDurationSeconds(seconds);
		kill.setTally(new Tally(ticksLost, damageTaken));
		kills.add(0, kill);
		return kill;
	}

	private Comparison compare(KillRecord kill)
	{
		return new Comparison(kill, kill.getTally(), kills);
	}

	@Test
	public void whatIsUsualIsTheMiddle()
	{
		kill(80, 9, 100);
		kill(90, 60, 400);
		kill(83.4, 7, 98);
		Comparison compared = compare(kill(76, 4, 135));
		assertEquals(3, compared.getKills());
		assertEquals(new Comparison.Line("1:16, usually 1:23.4", Verdict.BETTER), compared.getTime());
		assertEquals(new Comparison.Line("4 ticks lost, usually 9", Verdict.BETTER), compared.getTicksLost());
		assertEquals(new Comparison.Line("135 damage taken, usually 100", Verdict.WORSE), compared.getDamageTaken());
	}

	@Test
	public void aLittleOffIsAsUsual()
	{
		kill(80, 1, 100);
		kill(80, 1, 100);
		kill(80, 2, 104);
		kill(80, 2, 104);
		Comparison compared = compare(kill(83, 1, 107));
		assertEquals(new Comparison.Line("1:23, usually 1:20", Verdict.SAME), compared.getTime());
		assertEquals("1 tick lost, usually 2", compared.getTicksLost().getText());
		assertEquals(Verdict.SAME, compared.getTicksLost().getVerdict());
		assertEquals(Verdict.SAME, compared.getDamageTaken().getVerdict());
	}

	@Test
	public void withTooFewKillsThereIsNothingUsual()
	{
		kill(80, 9, 100);
		kill(80, 9, 100);
		Comparison compared = compare(kill(76, 1, 50));
		assertEquals(0, compared.getKills());
		assertEquals("1 tick lost", compared.getTicksLost().getText());
		assertEquals("50 damage taken", compared.getDamageTaken().getText());
		assertNull(compared.getTicksLost().getVerdict());
	}

	@Test
	public void onlyTheLastTenBeforeItCount()
	{
		for (int i = 0; i < 9; i++)
		{
			kill(200, 50, 500);
		}
		for (int i = 0; i < 10; i++)
		{
			kill(80, 9, 100);
		}
		KillRecord kill = kill(80, 9, 100);
		for (int i = 0; i < 9; i++)
		{
			kill(60, 0, 0);
		}
		Comparison compared = compare(kill);
		assertEquals(10, compared.getKills());
		assertEquals("9 ticks lost, usually 9", compared.getTicksLost().getText());
	}

	@Test
	public void otherKindsOfFightsDoNotCount()
	{
		assertFalse(countsWith(other -> other.setBoss("Vorkath")));
		assertFalse(countsWith(other -> other.setMode("Awakened")));
		assertFalse(countsWith(other -> other.setRaid("Tombs of Amascut")));
		assertFalse(countsWith(other -> other.setTeamSize(2)));
		assertFalse(countsWith(other -> other.setRaidLevel(300)));
		assertFalse("You didn't finish it", countsWith(other -> other.setDied(true)));
		assertFalse("Not counted yet", countsWith(other -> other.setTally(null)));
		assertFalse("Counted in another way", countsWith(other -> other.setTally(new Gson().fromJson("{\"ticksLost\":9}", Tally.class))));
		assertTrue(countsWith(other -> other.setRaidLevel(50)));
		assertTrue("What's saved is read back", countsWith(other -> other.setTally(new Gson().fromJson(new Gson().toJson(other.getTally()), Tally.class))));
	}

	private boolean countsWith(Consumer<KillRecord> change)
	{
		kills.clear();
		kill(80, 9, 100);
		kill(80, 9, 100);
		change.accept(kill(80, 9, 100));
		return compare(kill(80, 9, 100)).getKills() == 3;
	}

	@Test
	public void inACrowdOneMoreDoesNotMatter()
	{
		for (int players : new int[]{8, 20, 41})
		{
			kill(80, 9, 100).setTeamSize(players);
		}
		KillRecord kill = kill(80, 9, 100);
		kill.setTeamSize(30);
		assertEquals(3, compare(kill).getKills());
	}

	@Test
	public void aFailedKillIsNotCompared()
	{
		for (int i = 0; i < 4; i++)
		{
			kill(80, 9, 100);
		}
		KillRecord failed = kill(20, 1, 99);
		failed.setDied(true);
		assertEquals(0, compare(failed).getKills());
		assertEquals("1 tick lost", compare(failed).getTicksLost().getText());
	}
}

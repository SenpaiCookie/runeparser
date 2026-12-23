package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RaidSplitsTest
{
	@Test
	public void officialTimesGiveRoomsAndTheRunningBetween()
	{
		// Maiden 2:00, done at 2:10 total (10 s before it); Bloat 0:45, done at 3:25 (30 s running)
		List<RaidRecord.Split> splits = RaidTracker.buildSplits(Arrays.asList(
			new RaidTracker.SplitEvent("The Maiden of Sugadinti", 120.0, 130.0, 300),
			new RaidTracker.SplitEvent("The Pestilent Bloat", 45.0, 205.0, 450)), 100, 205, RaidMessages.TOB);

		assertEquals(2, splits.size());
		assertEquals(120.0, splits.get(0).getDuration(), 1e-9);
		assertEquals(10.0, splits.get(0).getBefore(), 1e-9);
		assertEquals(45.0, splits.get(1).getDuration(), 1e-9);
		assertEquals(30.0, splits.get(1).getBefore(), 1e-9);
		assertEquals(160.0, splits.get(1).getStart(), 1e-9);
	}

	@Test
	public void withoutOfficialTimesRoomsAreTimedInTicks()
	{
		// A room message 100 ticks after the start, with no times in it
		List<RaidRecord.Split> splits = RaidTracker.buildSplits(Arrays.asList(
			new RaidTracker.SplitEvent("Kephri", null, null, 100)), 0, 100, RaidMessages.TOA);
		assertEquals(60.0, splits.get(0).getDuration(), 1e-9);
		assertEquals(false, splits.get(0).isOfficial());
	}

	@Test
	public void coxGetsAnOlmSplitForTheTimeAfterTheLastFloor()
	{
		List<RaidRecord.Split> splits = RaidTracker.buildSplits(Arrays.asList(
			new RaidTracker.SplitEvent("Upper level", 400.0, 400.0, 700),
			new RaidTracker.SplitEvent("Middle level", 500.0, 900.0, 1500)), 0, 1200, RaidMessages.COX);
		assertEquals(3, splits.size());
		assertEquals("Great Olm", splits.get(2).getRoom());
		assertEquals(300.0, splits.get(2).getDuration(), 1e-9);
	}
}

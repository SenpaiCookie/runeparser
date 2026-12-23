package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

public class DurationParserTest
{
	@Test
	public void readsTheGameTimer()
	{
		assertEquals(95.4, DurationParser.fromMessage("Fight duration: 1:35.40. Personal best: 1:10.20"), 1e-9);
		assertEquals(58.0, DurationParser.fromMessage("Fight duration: 0:58 (new personal best)"), 1e-9);
		assertEquals(3723.0, DurationParser.fromMessage("Fight duration: 1:02:03."), 1e-9);
		assertNull(DurationParser.fromMessage("Your Vorkath kill count is: 123."));
	}

	@Test
	public void onlyRealFightTimesCount()
	{
		// The whole Gauntlet, not the fight with the Hunllef
		assertNull(DurationParser.fromMessage("Challenge duration: 7:15. Personal best: 6:58."));
		assertNull(DurationParser.fromMessage("Fight duration: 0:00."));
	}

	@Test
	public void formatsForDisplay()
	{
		assertEquals("1:35.4", DurationParser.format(95.4));
		assertEquals("1:35", DurationParser.format(95.0));
		assertEquals("0:59", DurationParser.format(59.0));
		assertEquals("1:00", DurationParser.format(59.97));
	}
}

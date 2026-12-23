package com.runeparser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PublishDelayTest
{
	@Test
	public void wildernessKillsWaitAtLeastSixHours()
	{
		assertEquals(60, PublishDelay.ONE_HOUR.minutesFor(false));
		assertEquals(360, PublishDelay.ONE_HOUR.minutesFor(true));
		assertEquals(24 * 60, PublishDelay.ONE_DAY.minutesFor(true));
	}

	@Test
	public void hiddenUntilThePublicTimePasses()
	{
		long now = System.currentTimeMillis() / 1000;
		assertTrue(PublishDelay.isHidden(now + 600));
		assertFalse(PublishDelay.isHidden(now - 1));
		assertFalse(PublishDelay.isHidden(null));
	}
}

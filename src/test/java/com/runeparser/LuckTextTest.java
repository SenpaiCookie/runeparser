package com.runeparser;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class LuckTextTest
{
	@Test
	public void parsesReadAsAScoreAndNotAsAPlace()
	{
		assertEquals("62 against 120 players", LuckText.parse(61.7, 120));
		assertEquals("100 against 1,204 players", LuckText.parse(100, 1204));
		assertEquals("0 against 1 player", LuckText.parse(0, 1));
	}

	@Test
	public void luckNeverClaimsCertainty()
	{
		assertEquals("99th", LuckText.ordinal(100));
		assertEquals("1st", LuckText.ordinal(0));
		assertEquals("12th", LuckText.ordinal(12));
		assertEquals("22nd", LuckText.ordinal(22));
	}
}

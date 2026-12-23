package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class RaidMessagesTest
{
	@Test
	public void theTheatresLastRoomIsVerzik()
	{
		assertTrue(RaidMessages.roomIsBoss("The Final Challenge", "Verzik Vitur"));
		assertFalse(RaidMessages.roomIsBoss("The Final Challenge", "Xarpus"));
	}

	@Test
	public void theatreOfBloodWave()
	{
		// <br> tags are removed with the other tags, so the parts run together
		RaidMessages.Split split = RaidMessages.parseSplit(
			"Wave 'The Maiden of Sugadinti' (Hard Mode) complete!Duration: 1:58.20Total: 2:05.40");
		assertEquals(RaidMessages.TOB, split.getRaid());
		assertEquals("The Maiden of Sugadinti", split.getRoom());
		assertEquals("Hard mode", split.getMode());
		assertEquals(118.2, split.getDuration(), 1e-9);
		assertEquals(125.4, split.getTotal(), 1e-9);
	}

	@Test
	public void tombsOfAmascutChallenge()
	{
		RaidMessages.Split split = RaidMessages.parseSplit(
			"Challenge complete: Path of Het. Duration: 2:30.00. Total: 10:22.80");
		assertEquals(RaidMessages.TOA, split.getRaid());
		assertEquals("Path of Het", split.getRoom());
		assertEquals(150.0, split.getDuration(), 1e-9);
		assertEquals(622.8, split.getTotal(), 1e-9);

		RaidMessages.Split bare = RaidMessages.parseSplit("Challenge complete: Kephri.");
		assertEquals("Kephri", bare.getRoom());
		assertNull(bare.getDuration());
	}

	@Test
	public void chambersOfXericLevel()
	{
		RaidMessages.Split split = RaidMessages.parseSplit("Upper level complete! Duration: 7:21 Total: 7:21");
		assertEquals(RaidMessages.COX, split.getRaid());
		assertEquals("Upper level", split.getRoom());
		assertEquals(441.0, split.getDuration(), 1e-9);
	}

	@Test
	public void roomStarts()
	{
		// Seen in the Fractured Archive; a retry after a wipe sends it again
		assertEquals("Archive Guardian", RaidMessages.parseChallengeStarted("Challenge started: Archive Guardian."));
		assertEquals("Path of Het", RaidMessages.parseChallengeStarted("Challenge started: Path of Het."));
		assertNull(RaidMessages.parseChallengeStarted("Challenge complete: Archive Guardian. Duration: 2:06. Total: 2:06"));
	}

	@Test
	public void completions()
	{
		RaidMessages.Completion cox = RaidMessages.parseCompletion(
			"Congratulations - your raid is complete!Team size: 3 players Duration: 25:43 (new personal best)");
		assertEquals(RaidMessages.COX, cox.getRaid());
		assertEquals(Integer.valueOf(3), cox.getTeamSize());
		assertEquals(1543.0, cox.getSeconds(), 1e-9);

		RaidMessages.Completion solo = RaidMessages.parseCompletion(
			"Congratulations - your raid is complete!Team size: Solo Duration: 30:01.20 Personal best: 28:00");
		assertEquals(Integer.valueOf(1), solo.getTeamSize());

		RaidMessages.Completion tob = RaidMessages.parseCompletion("Theatre of Blood total completion time: 20:10.20");
		assertEquals(RaidMessages.TOB, tob.getRaid());
		assertEquals(1210.2, tob.getSeconds(), 1e-9);
		assertEquals(true, tob.isTotal());

		RaidMessages.Completion toa = RaidMessages.parseCompletion(
			"Tombs of Amascut: Expert Mode challenge completion time: 24:00.60");
		assertEquals("Expert mode", toa.getMode());
		assertEquals(false, toa.isTotal());

		RaidMessages.Completion count = RaidMessages.parseCompletion("Your completed Theatre of Blood: Hard Mode count is: 1,204.");
		assertEquals(RaidMessages.TOB, count.getRaid());
		assertEquals("Hard mode", count.getMode());
		assertEquals(Integer.valueOf(1204), count.getCount());

		RaidMessages.Completion cm = RaidMessages.parseCompletion("Your completed Chambers of Xeric Challenge Mode count is: 12.");
		assertEquals("Challenge Mode", cm.getMode());
	}

	@Test
	public void fracturedArchive()
	{
		RaidMessages.Split split = RaidMessages.parseSplit(
			"Challenge complete: Archive Guardian. Duration: 2:12.60. Total: 2:40.20");
		assertEquals(RaidMessages.TFA, split.getRaid());
		assertEquals(132.6, split.getDuration(), 1e-9);

		// A room name we don't know: the raid in progress decides
		assertNull(RaidMessages.parseSplit("Challenge complete: Some new room. Duration: 1:00.00. Total: 9:00.00").getRaid());

		RaidMessages.Completion done = RaidMessages.parseCompletion("The Fractured Archive: Total completion time: 31:05.40");
		assertEquals(RaidMessages.TFA, done.getRaid());
		assertEquals(1865.4, done.getSeconds(), 1e-9);

		RaidMessages.Completion count = RaidMessages.parseCompletion("Your completed Fractured Archive count is: 7.");
		assertEquals(RaidMessages.TFA, count.getRaid());
		assertEquals(Integer.valueOf(7), count.getCount());
	}

	@Test
	public void otherMessagesAreIgnored()
	{
		assertNull(RaidMessages.parseSplit("Your Vorkath kill count is: 5."));
		assertNull(RaidMessages.parseCompletion("Fight duration: 1:35.40. Personal best: 1:10.20"));
	}

	@Test
	public void roomMessagesMatchTheirBoss()
	{
		assertTrue(RaidMessages.roomIsBoss("Moia", "Moia"));
		assertTrue(RaidMessages.roomIsBoss("Bork", "Bork and the Smorks"));
		assertTrue(RaidMessages.roomIsBoss("The Nylocas", "Nylocas Vasilias"));
		assertTrue(RaidMessages.roomIsBoss("Ba-Ba", "Ba-Ba"));
		assertFalse("a puzzle path isn't a boss", RaidMessages.roomIsBoss("Path of Het", "Akkha"));
		assertTrue("a path ends its own fight", RaidMessages.roomIsBoss("Path of Het", "Path of Het"));
		assertFalse("but not another path's", RaidMessages.roomIsBoss("Path of Het", "Path of Apmeken"));
		assertFalse(RaidMessages.roomIsBoss("Ba-Ba", "Path of Apmeken"));
		assertFalse(RaidMessages.roomIsBoss("The Maiden of Sugadinti", "Sotetseg"));
	}
}

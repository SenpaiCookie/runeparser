package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.WorldType;
import org.junit.Before;
import org.junit.Test;

/** Raid runs from the first hit to the saved run: only completed ones count, with all their kills. */
public class RaidTrackerTest
{
	private static final String MAIDEN_DONE = "Wave 'The Maiden of Sugadinti' (Normal Mode) complete!Duration: 2:00.00Total: 2:10.00";
	private static final String VERZIK_DONE = "Wave 'The Final Challenge' (Normal Mode) complete!Duration: 5:00.00Total: 16:00.00";
	private static final String TOB_DONE = "Theatre of Blood total completion time: 16:00.00";

	private FakeGame game;
	private int nextIndex = 1;

	@Before
	public void setUp() throws Exception
	{
		game = new FakeGame();
		game.login();
		game.instance = true;
	}

	private FakeGame.Monster fight(int id, String name)
	{
		FakeGame.Monster boss = new FakeGame.Monster(id, name, nextIndex++);
		game.attack(boss);
		game.ticks(1);
		game.hit(boss, 40);
		game.ticks(3);
		return boss;
	}

	private void maiden()
	{
		FakeGame.Monster maiden = fight(8360, "The Maiden of Sugadinti");
		game.say(MAIDEN_DONE);
		game.die(maiden);
		game.ticks(20);
	}

	@Test
	public void theLastBossIsPartOfItsRun()
	{
		maiden();
		FakeGame.Monster verzik = fight(8374, "Verzik Vitur");
		game.die(verzik);
		game.say(VERZIK_DONE);
		game.say(TOB_DONE);
		game.ticks(40);

		assertEquals(1, game.raids.size());
		assertEquals(2, game.kills.size());
		RaidRecord run = game.raids.get(0);
		assertTrue(run.getBossKills().contains(game.kills.get(0).getId()));
		assertTrue(run.getBossKills().contains(game.kills.get(1).getId()));
		assertEquals(80, run.getDamage());
		assertEquals(960, run.getTotalSeconds(), 1e-9);
		assertEquals("the game's own time for the room", 300, game.kills.get(1).getDurationSeconds(), 1e-9);
		assertTrue("no second, empty run", game.raidsNotCompleted.isEmpty());
	}

	@Test
	public void theRaidsEndIsTheLastBossesEnd()
	{
		// Olm's death isn't always seen: his head doesn't leave the way other bosses do
		fight(7551, "Great Olm");
		game.say("Congratulations - your raid is complete!Team size: Solo Duration: 25:43");
		game.ticks(40);
		assertEquals(1, game.kills.size());
		assertEquals(Collections.singletonList(game.kills.get(0).getId()), game.raids.get(0).getBossKills());
	}

	@Test
	public void leavingEndsTheRun()
	{
		maiden();
		game.instance = false;
		game.ticks(12);
		assertEquals(Collections.singletonList(RaidMessages.TOB), game.raidsNotCompleted);

		game.instance = true;
		maiden();
		game.say(TOB_DONE);
		game.ticks(10);
		assertEquals("only the second run's kill", Collections.singletonList(game.kills.get(1).getId()),
			game.raids.get(0).getBossKills());
	}

	@Test
	public void youCanGoBackIntoTheChambers()
	{
		game.say("Upper level complete! Duration: 7:21 Total: 7:21");
		game.ticks(1);
		game.instance = false;
		game.ticks(50);
		game.instance = true;
		game.ticks(1);
		game.say("Congratulations - your raid is complete!Team size: 3 players Duration: 25:43");
		game.ticks(10);
		assertTrue(game.raidsNotCompleted.isEmpty());
		assertEquals("the floor and Olm", 2, game.raids.get(0).getSplits().size());
	}

	@Test
	public void aRoomThatEndsTwiceIsANewRun()
	{
		game.say(MAIDEN_DONE);
		game.ticks(200);
		game.say(MAIDEN_DONE);
		game.say(TOB_DONE);
		game.ticks(10);
		assertEquals(1, game.raidsNotCompleted.size());
		assertEquals(1, game.raids.size());
		assertEquals(1, game.raids.get(0).getSplits().size());
	}

	@Test
	public void aRoomThatStartsAgainAfterItWasDoneIsANewRun()
	{
		game.say("Challenge complete: Archive Guardian. Duration: 2:30.00. Total: 2:30.00");
		game.ticks(100);
		game.say("Challenge started: Archive Guardian.");
		assertEquals(Collections.singletonList(RaidMessages.TFA), game.raidsNotCompleted);
	}

	@Test
	public void aLateMessageAboutARecordedRunIsNotAnotherRun()
	{
		game.say(MAIDEN_DONE);
		game.say(TOB_DONE);
		game.ticks(20);
		game.say("Your completed Theatre of Blood count is: 12.");
		game.ticks(20);
		assertEquals(1, game.raids.size());
	}

	@Test
	public void aKillRecordedAfterYouLeftDoesNotWaitForever()
	{
		fight(8360, "The Maiden of Sugadinti");
		game.instance = false;
		game.ticks(12);
		assertEquals(1, game.raidsNotCompleted.size());
		// Her death comes in after the run was given up
		game.die(new FakeGame.Monster(8360, "The Maiden of Sugadinti", 1));
		game.ticks(30);
		assertEquals(1, game.kills.size());
		assertEquals(2, game.raidsNotCompleted.size());
	}

	@Test
	public void loggingOutRightAfterTheEndKeepsTheRun()
	{
		FakeGame.Monster verzik = fight(8374, "Verzik Vitur");
		game.die(verzik);
		game.say(TOB_DONE);
		game.logout();
		assertEquals(1, game.raids.size());
		assertEquals(1, game.raids.get(0).getBossKills().size());
	}

	/** The rooms of the Theatre after Maiden, and its end. */
	private void restOfTheTheatre()
	{
		int minute = 4;
		for (String room : new String[]{"The Pestilent Bloat", "The Nylocas", "Sotetseg", "Xarpus", "The Final Challenge"})
		{
			game.say("Wave '" + room + "' (Normal Mode) complete!Duration: 1:30.00Total: " + minute + ":00.00");
			minute += 2;
			game.ticks(5);
		}
		game.say(TOB_DONE);
		game.ticks(40);
	}

	private void logBackIn(int minutesLater)
	{
		game.logout();
		game.millis += minutesLater * 60_000L;
	}

	@Test
	public void aFullRunIsNotPartial()
	{
		maiden();
		restOfTheTheatre();
		assertFalse(game.raids.get(0).isPartial());
	}

	@Test
	public void aDisconnectDoesNotEndTheRun()
	{
		maiden();
		logBackIn(2);
		// You log in outside and go back in
		game.instance = false;
		game.ticks(60);
		game.instance = true;
		game.ticks(5);
		restOfTheTheatre();

		assertTrue(game.raidsNotCompleted.isEmpty());
		assertEquals(1, game.raids.size());
		RaidRecord run = game.raids.get(0);
		assertEquals(6, run.getSplits().size());
		assertEquals(Collections.singletonList(game.kills.get(0).getId()), run.getBossKills());
		assertFalse(run.isPartial());
	}

	@Test
	public void theRunGoesOnWithTheFirstMessageAfterADisconnect()
	{
		maiden();
		logBackIn(2);
		restOfTheTheatre();
		assertEquals(6, game.raids.get(0).getSplits().size());
		assertTrue(game.raidsNotCompleted.isEmpty());
	}

	@Test
	public void theRunIsOverWhenYouAreBackTooLate()
	{
		maiden();
		logBackIn(6);
		// Back at the login screen without having been in the game: the time isn't started over
		logBackIn(6);
		assertTrue("nothing is decided before you're back", game.raidsNotCompleted.isEmpty());
		game.ticks(1);
		assertEquals(Collections.singletonList(RaidMessages.TOB), game.raidsNotCompleted);
	}

	@Test
	public void theRunIsOverWhenYouStayOutsideAfterADisconnect()
	{
		maiden();
		logBackIn(1);
		game.instance = false;
		game.ticks(90);
		assertTrue(game.raidsNotCompleted.isEmpty());
		game.ticks(20);
		assertEquals(1, game.raidsNotCompleted.size());
	}

	@Test
	public void aRunOutsideInstancesIsOverWhenNothingOfItComesAfterADisconnect()
	{
		game.instance = false;
		game.say("Challenge complete: Archive Guardian. Duration: 2:30.00. Total: 2:30.00");
		logBackIn(1);
		game.ticks(900);
		assertTrue(game.raidsNotCompleted.isEmpty());
		game.ticks(200);
		assertEquals(1, game.raidsNotCompleted.size());
	}

	@Test
	public void anotherRaidAfterADisconnectEndsTheRun()
	{
		maiden();
		logBackIn(1);
		game.say("Upper level complete! Duration: 7:21 Total: 7:21");
		assertEquals(Collections.singletonList(RaidMessages.TOB), game.raidsNotCompleted);
	}

	@Test
	public void anotherAccountNeverGoesOnWithTheRun()
	{
		maiden();
		game.logout();
		game.account = 2;
		restOfTheTheatre();
		assertEquals(Collections.singletonList(RaidMessages.TOB), game.raidsNotCompleted);
		RaidRecord run = game.raids.get(0);
		assertTrue("the first account's kill", run.getBossKills().isEmpty());
		assertEquals(5, run.getSplits().size());
		assertTrue(run.isPartial());
	}

	@Test
	public void theSameAccountOnALeaguesWorldDoesNotGoOnWithTheRun()
	{
		maiden();
		game.logout();
		game.world.add(WorldType.DEADMAN);
		game.ticks(1);
		assertEquals(1, game.raidsNotCompleted.size());
	}

	@Test
	public void aRaidWhoseClockWentBackIsAnotherOne()
	{
		game.say("Challenge complete: Path of Het. Duration: 2:30.00. Total: 12:22.80");
		logBackIn(1);
		game.say("Challenge complete: Path of Crondis. Duration: 1:30.00. Total: 1:30.00");
		assertEquals(Collections.singletonList(RaidMessages.TOA), game.raidsNotCompleted);
	}

	@Test
	public void onlyTheLastRoomsAreNotAFullRun()
	{
		game.say(VERZIK_DONE);
		game.say(TOB_DONE);
		game.ticks(10);
		assertTrue(game.raids.get(0).isPartial());
	}

	@Test
	public void aTimeInTicksWillNotDoAfterADisconnect()
	{
		game.say("Challenge complete: Archive Guardian. Duration: 2:30.00. Total: 2:30.00");
		logBackIn(1);
		game.say("Your completed Fractured Archive count is: 7.");
		game.ticks(10);
		assertTrue(game.raids.get(0).isPartial());
	}

	private static boolean sawAllOf(String raid, Object... roomsAndTimes)
	{
		List<RaidTracker.SplitEvent> rooms = new ArrayList<>();
		for (int i = 0; i < roomsAndTimes.length; i += 3)
		{
			rooms.add(new RaidTracker.SplitEvent((String) roomsAndTimes[i], (Double) roomsAndTimes[i + 1], (Double) roomsAndTimes[i + 2], 0));
		}
		return RaidTracker.sawAllOf(raid, rooms);
	}

	@Test
	public void everyRaidHasItsOwnSignsOfAFullRun()
	{
		assertFalse(sawAllOf(RaidMessages.COX));
		assertTrue(sawAllOf(RaidMessages.COX, "Upper level", 400.0, 400.0, "Lower level", 500.0, 900.0));
		assertFalse("joined later", sawAllOf(RaidMessages.COX, "Middle level", 400.0, 800.0, "Lower level", 500.0, 1300.0));
		assertFalse("missed a floor", sawAllOf(RaidMessages.COX, "Upper level", 400.0, 400.0));

		assertTrue(sawAllOf(RaidMessages.TOA, "Path of Het", null, null, "Akkha", null, null, "Zebak", null, null,
			"Kephri", null, null, "Ba-Ba", null, null, "The Wardens", null, null));
		assertFalse(sawAllOf(RaidMessages.TOA, "Akkha", null, null, "Kephri", null, null, "The Wardens", null, null));

		assertTrue(sawAllOf(RaidMessages.TFA, "Archive Guardian", 127.0, 300.0, "Ocellus", 465.0, 1078.0));
		assertTrue("another first room, by the raid's clock", sawAllOf(RaidMessages.TFA, "Ezekiel", 127.0, 130.0));
		assertFalse(sawAllOf(RaidMessages.TFA, "Xarth", 117.0, 575.0, "Ocellus", 465.0, 1078.0));
		assertFalse(sawAllOf(RaidMessages.TFA, "Ocellus", null, null));
	}
}

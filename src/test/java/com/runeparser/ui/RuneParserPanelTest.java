package com.runeparser.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.runeparser.PublishDelay;
import com.runeparser.rank.DeletedData;
import com.runeparser.track.KillRecord;
import com.runeparser.track.RaidRecord;
import com.runeparser.track.TimelineEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;

public class RuneParserPanelTest
{
	@Test
	public void turningOnRankingsSaysWhatHappensNext()
	{
		assertEquals("The website is on. You can watch your next kill there right away; other players can't see it for 1 hour (6 hours in the "
			+ "Wilderness).", RuneParserPanel.turnedOnText(true, PublishDelay.ONE_HOUR));
		String withoutName = RuneParserPanel.turnedOnText(false, PublishDelay.ONE_WEEK);
		assertTrue(withoutName, withoutName.contains("for 1 week."));
		assertTrue(withoutName, withoutName.contains("isn't in the rankings"));
	}

	@Test
	public void onlyWhatHasNothingElseAgainstItIsWaiting()
	{
		List<String> none = Collections.emptyList();
		List<String> one = Collections.singletonList("The name is being checked");
		assertTrue(RuneParserPanel.isWaiting(none, one));
		assertTrue(RuneParserPanel.isWaiting(null, one));
		assertFalse(RuneParserPanel.isWaiting(one, one));
		assertFalse(RuneParserPanel.isWaiting(none, none));
		// Saved by an earlier version
		assertFalse(RuneParserPanel.isWaiting(null, null));
	}

	@Test
	public void publishingAllSaysHowManyAndWarnsAboutTheWilderness()
	{
		KillRecord kill = new KillRecord();
		KillRecord wilderness = new KillRecord();
		wilderness.setWilderness(true);
		List<RaidRecord> noRuns = Collections.emptyList();
		String one = RuneParserPanel.publishAllQuestion(Collections.singletonList(kill), noRuns);
		assertTrue(one, one.contains("see 1 kill on the website") && !one.contains("Wilderness"));
		String all = RuneParserPanel.publishAllQuestion(Arrays.asList(kill, wilderness), Collections.singletonList(new RaidRecord()));
		assertTrue(all, all.contains("see 2 kills and 1 raid run on") && all.contains("1 from the Wilderness"));

		KillRecord failed = new KillRecord();
		failed.setDied(true);
		String some = RuneParserPanel.publishAllQuestion(Arrays.asList(kill, failed), noRuns);
		assertTrue(some, some.contains("see 2 kills, 1 failed kill among them, on the website"));
		String only = RuneParserPanel.publishAllQuestion(Collections.singletonList(failed), noRuns);
		assertTrue(only, only.contains("see 1 kill, which failed, on the website"));
	}

	@Test
	public void aFailedKillShowsTheLastHitsThatHurt()
	{
		List<TimelineEvent> events = new ArrayList<>();
		for (int amount : new int[]{9, 0, 8, 7, 0, 6, 5, 41})
		{
			events.add(TimelineEvent.taken(events.size(), amount, "damage"));
		}
		events.add(TimelineEvent.death(7));
		assertEquals(Arrays.asList(8, 7, 6, 5, 41), RuneParserPanel.lastHits(events).stream().map(TimelineEvent::getAmount).collect(Collectors.toList()));
		assertTrue(RuneParserPanel.lastHits(Collections.emptyList()).isEmpty());

		KillRecord failed = new KillRecord();
		assertEquals("You died", RuneParserPanel.failedLine(failed));
		failed.setBossLeft(0);
		assertEquals("You died, boss at 0%", RuneParserPanel.failedLine(failed));
	}

	@Test
	public void deletingSaysWhatWasDeleted()
	{
		assertEquals("Deleted from the website: 1 kill and 2 raid runs. Nothing new is sent until you turn it on again.", deleted("{\"kills\": 1, \"runs\": 2}"));
		assertEquals("There were no kills or raids of this account on the website. Nothing new is sent until you turn it on again.", deleted("{}"));
		assertTrue(deleted("{\"kills\": 3, \"runs\": 0, \"banned\": true}").contains("3 kills and 0 raid runs. The account is still banned."));
	}

	private static String deleted(String answer)
	{
		return RuneParserPanel.deletedText(new Gson().fromJson(answer, DeletedData.class));
	}
}

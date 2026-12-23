package com.runeparser.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.runeparser.PublishDelay;
import com.runeparser.rank.DeletedData;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class RuneParserPanelTest
{
	@Test
	public void turningOnRankingsSaysWhatHappensNext()
	{
		assertEquals("Rankings are on. Your next kill will be uploaded, and stays hidden from the site for 1 hour (6 hours in the "
			+ "Wilderness).", RuneParserPanel.turnedOnText(true, PublishDelay.ONE_HOUR));
		String withoutName = RuneParserPanel.turnedOnText(false, PublishDelay.ONE_WEEK);
		assertTrue(withoutName, withoutName.contains("for 1 week."));
		assertTrue(withoutName, withoutName.contains("won't get a rank"));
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
	public void deletingSaysWhatWasDeleted()
	{
		assertEquals("Deleted from the rankings server: 1 kill and 2 raid runs. Rankings are off.", deleted("{\"kills\": 1, \"runs\": 2}"));
		assertEquals("There were no kills or raids of this account on the rankings server. Rankings are off.", deleted("{}"));
		assertTrue(deleted("{\"kills\": 3, \"runs\": 0, \"banned\": true}").contains("3 kills and 0 raid runs. The account is still banned."));
	}

	private static String deleted(String answer)
	{
		return RuneParserPanel.deletedText(new Gson().fromJson(answer, DeletedData.class));
	}
}

package com.runeparser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.runeparser.calc.MonsterRepository;
import com.runeparser.rank.DeletedData;
import com.runeparser.rank.KillReport;
import com.runeparser.rank.PublishResult;
import com.runeparser.rank.RaidRankingResult;
import com.runeparser.rank.RaidReport;
import com.runeparser.rank.RankingClient;
import com.runeparser.rank.RankingResult;
import com.runeparser.track.KillHistory;
import com.runeparser.track.KillRecord;
import com.runeparser.track.RaidHistory;
import com.runeparser.track.RaidMessages;
import com.runeparser.track.RaidRecord;
import com.runeparser.track.TimelineEvent;
import com.runeparser.track.TimelineStore;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.api.WorldType;
import net.runelite.client.callback.ClientThread;
import okhttp3.OkHttpClient;
import org.junit.Before;
import org.junit.Test;

/** What is uploaded and what isn't, without a game or a server: anything that reaches the server fails the test. */
public class RankingsTest
{
	private static final String OFF = "Not sent to the website";
	private static final String WAITING = "Uploads when the raid is completed";
	private static final String NOT_COMPLETED = "Raid not completed: not uploaded";

	private final Settings settings = new Settings();
	private final List<KillRecord> savedKills = new ArrayList<>();
	private final List<RaidRecord> savedRaids = new ArrayList<>();
	private final List<String> answers = new ArrayList<>();
	/** Whose data the server was asked to delete, and what to tell when it has. */
	private final List<String> deleting = new ArrayList<>();
	private Consumer<DeletedData> onDeleted;
	private Consumer<String> onNotDeleted;
	/** Run by hand, as if the game's next tick came. */
	private final List<Runnable> later = new ArrayList<>();
	private Rankings rankings;

	private static final class Settings implements RuneParserConfig
	{
		boolean on = true;
		boolean name;
		String server = RuneParserConfig.super.serverUrl();

		@Override
		public boolean uploadKills()
		{
			return on;
		}

		@Override
		public boolean showName()
		{
			return name;
		}

		@Override
		public String serverUrl()
		{
			return server;
		}
	}

	@Before
	public void setUp() throws IOException
	{
		// Logged in on a normal world, but the game has no player (yet), as right after you logged out
		Client client = (Client) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Client.class}, (proxy, method, args) ->
			"getAccountHash".equals(method.getName()) ? (Object) 1L
				: "getWorldType".equals(method.getName()) ? EnumSet.of(WorldType.MEMBERS) : null);
		RankingClient server = new RankingClient(new OkHttpClient(), new Gson())
		{
			@Override
			public void submit(String url, String secret, KillReport report, Consumer<RankingResult> onResult, Consumer<String> onError)
			{
				throw new AssertionError("uploaded a kill");
			}

			@Override
			public void submitRaid(String url, String secret, RaidReport report, Consumer<RaidRankingResult> onResult,
				Consumer<String> onError)
			{
				throw new AssertionError("uploaded a raid");
			}

			@Override
			public void publish(String url, String secret, String kind, long id, String playerId, Consumer<PublishResult> onResult,
				Consumer<String> onError)
			{
				throw new AssertionError("published");
			}

			@Override
			public void deleteData(String url, String secret, String playerId, Consumer<DeletedData> onResult, Consumer<String> onError)
			{
				deleting.add(playerId + " " + secret);
				onDeleted = onResult;
				onNotDeleted = onError;
			}
		};
		KillHistory kills = new KillHistory(null, new Gson())
		{
			@Override
			public boolean isLoggedIn()
			{
				return true;
			}

			@Override
			public boolean contains(KillRecord record)
			{
				return savedKills.contains(record);
			}

			@Override
			public List<KillRecord> snapshot()
			{
				return new ArrayList<>(savedKills);
			}
		};
		RaidHistory raids = new RaidHistory(null, new Gson())
		{
			@Override
			public boolean contains(RaidRecord record)
			{
				return savedRaids.contains(record);
			}

			@Override
			public List<RaidRecord> snapshot()
			{
				return new ArrayList<>(savedRaids);
			}
		};
		MonsterRepository monsters;
		try (InputStream in = getClass().getResourceAsStream("/com/runeparser/monsters.json"))
		{
			monsters = MonsterRepository.load(new Gson(), in);
		}
		ClientThread clientThread = new ClientThread()
		{
			@Override
			public void invokeLater(Runnable task)
			{
				later.add(task);
			}
		};
		rankings = new Rankings(client, clientThread, null, settings, server, monsters, new TimelineStore(null, new Gson(), null),
			kills, raids, new ChatLines(null), () -> { }, () -> { })
		{
			@Override
			String uploadSecret()
			{
				return "secret";
			}
		};
	}

	/** A kill as it's saved: without its timeline. */
	private KillRecord maiden(String id)
	{
		KillRecord kill = new KillRecord();
		kill.setId(id);
		kill.setBoss("The Maiden of Sugadinti");
		kill.setRaid(RaidMessages.TOB);
		savedKills.add(kill);
		return kill;
	}

	private KillRecord waitingMaiden(String id)
	{
		KillRecord kill = maiden(id);
		kill.setTimeline(Collections.singletonList(TimelineEvent.position(1, 3200, 3200, 0)));
		kill.setRankingStatus(rankings.statusOfNew(kill));
		rankings.onKill(kill);
		assertEquals(WAITING, kill.getRankingStatus());
		return kill;
	}

	private RaidRecord run(String... kills)
	{
		RaidRecord run = new RaidRecord();
		run.setId("run");
		run.setRaid(RaidMessages.TOB);
		run.setBossKills(Arrays.asList(kills));
		savedRaids.add(run);
		return run;
	}

	@Test
	public void nothingIsPublishedWhileRankingsAreOff()
	{
		settings.on = false;
		KillRecord kill = maiden("a");
		kill.setServerKillId(7L);
		RaidRecord run = run("a");
		run.setServerRaidId(8L);
		rankings.publish(kill, answers::add);
		rankings.publish(run, answers::add);
		assertEquals(Arrays.asList("the website is off, turn it on first", "the website is off, turn it on first"), answers);
	}

	@Test
	public void withoutYourNameTheUploadCanBeTriedAgain()
	{
		settings.name = true;
		KillRecord kill = waitingMaiden("a");
		RaidRecord run = run("a");
		run.setRankingStatus(rankings.statusOfNewRun(run));
		rankings.onRaidCompleted(run);
		assertEquals("Not uploaded: your name isn't known yet, try again", kill.getRankingStatus());
		assertTrue(kill.isUploadFailed());
		assertEquals("Not uploaded: your name isn't known yet, try again", run.getRankingStatus());
		assertTrue(run.isUploadFailed());
	}

	@Test
	public void aPartOfARaidIsNotUploadedAndNeitherAreItsKills()
	{
		KillRecord kill = waitingMaiden("a");
		RaidRecord run = run("a");
		run.setPartial(true);
		run.setRankingStatus(rankings.statusOfNewRun(run));
		rankings.onRaidCompleted(run);
		assertEquals("Not a full run: not uploaded", run.getRankingStatus());
		assertEquals("Not a full run: not uploaded", kill.getRankingStatus());
		assertFalse(run.isUploadFailed() || kill.isUploadFailed());
	}

	@Test
	public void aKillStillWaitsForItsRaidAfterTheRecordsWereLoadedAgain()
	{
		KillRecord before = waitingMaiden("a");
		// Logged out: no records. Logged in again: the same ones, read from the settings
		savedKills.clear();
		rankings.settleInterrupted();
		KillRecord loaded = maiden("a");
		loaded.setRankingStatus(WAITING);
		KillRecord older = maiden("b");
		older.setRankingStatus(WAITING);
		rankings.settleInterrupted();

		assertEquals(WAITING, loaded.getRankingStatus());
		assertSame(before.getTimeline(), loaded.getTimeline());
		assertEquals("its raid ended long ago", NOT_COMPLETED, older.getRankingStatus());

		rankings.onRaidNotCompleted(RaidMessages.TOB);
		assertEquals(NOT_COMPLETED, loaded.getRankingStatus());
	}

	@Test
	public void anotherAccountsWaitingKillsAreLeftAlone()
	{
		waitingMaiden("a");
		savedKills.clear();
		KillRecord theirs = maiden("c");
		theirs.setRankingStatus(WAITING);
		rankings.settleInterrupted();
		assertEquals(NOT_COMPLETED, theirs.getRankingStatus());
		assertNull(theirs.getTimeline());
	}

	@Test
	public void recordsSavedByEarlierVersionsGetTodaysWords()
	{
		KillRecord kill = maiden("a");
		kill.setRankingStatus("Rankings off");
		RaidRecord run = run();
		run.setRankingStatus("Not uploaded (rankings were off)");
		KillRecord interrupted = maiden("b");
		interrupted.setRankingStatus("Ranking...");
		rankings.settleInterrupted();
		assertEquals(OFF, kill.getRankingStatus());
		assertEquals(OFF, run.getRankingStatus());
		assertTrue(interrupted.isUploadFailed());

		settings.on = false;
		assertEquals(OFF, rankings.statusOfNew(kill));
	}

	@Test
	public void aWrongServerAddressIsExplained()
	{
		settings.server = "http://rankings.example.com";
		KillRecord kill = maiden("a");
		kill.setServerKillId(7L);
		assertTrue(rankings.openPage(kill).contains("https://"));
		assertTrue(rankings.openSite().contains("https://"));
	}

	private void delete()
	{
		rankings.deleteData(deleted -> answers.add("deleted " + deleted.getKills()), answers::add);
	}

	private void nextTick()
	{
		List<Runnable> tasks = new ArrayList<>(later);
		later.clear();
		tasks.forEach(Runnable::run);
	}

	private KillRecord uploaded(String id)
	{
		KillRecord kill = maiden(id);
		kill.setServerKillId(7L);
		kill.setPublicAt(1L);
		kill.setViewKey("key");
		kill.setRankPercentile(99.0);
		kill.setRankPlayers(12);
		return kill;
	}

	@Test
	public void afterDeletingNothingPointsAtTheServerAnyMore()
	{
		settings.on = false; // somebody who stopped using them
		settings.name = true; // which the game doesn't say right now, and isn't needed for this
		KillRecord kill = uploaded("a");
		KillRecord never = maiden("b");
		never.setRankingStatus(OFF);
		RaidRecord run = run("a");
		run.setServerRaidId(8L);
		run.setViewKey("key");
		run.setSplitPercentiles(Collections.singletonMap("The Maiden of Sugadinti", 50.0));
		delete();
		assertEquals(Collections.singletonList(RankingClient.playerId(1) + " secret"), deleting);
		assertEquals("not before the server says so", Long.valueOf(7), kill.getServerKillId());

		DeletedData deleted = new DeletedData();
		deleted.setKills(1);
		onDeleted.accept(deleted);
		nextTick();
		assertEquals(Collections.singletonList("deleted 1"), answers);
		KillRecord clean = new KillRecord();
		clean.setId("a");
		clean.setBoss(kill.getBoss());
		clean.setRaid(kill.getRaid());
		clean.setRankingStatus("Deleted from the website");
		assertEquals(clean, kill);
		assertEquals("Deleted from the website", run.getRankingStatus());
		assertNull(run.getServerRaidId());
		assertNull(run.getViewKey());
		assertNull(run.getSplitPercentiles());
		assertEquals(OFF, never.getRankingStatus());
	}

	@Test
	public void whenDeletingFailsNothingChanges()
	{
		KillRecord kill = uploaded("a");
		delete();
		onNotDeleted.accept("no answer");
		nextTick();
		assertEquals(Collections.singletonList("no answer"), answers);
		assertEquals(Long.valueOf(7), kill.getServerKillId());
		assertEquals("key", kill.getViewKey());
	}

	@Test
	public void deletingWaitsForAnUploadThatIsUnderWay()
	{
		KillRecord kill = maiden("a");
		kill.setRankingStatus("Uploading...");
		delete();
		assertEquals(Collections.singletonList("a kill is still being uploaded, try again in a moment"), answers);
		assertTrue(deleting.isEmpty());
	}

	@Test
	public void theNextAccountsRecordsAreLeftAlone()
	{
		uploaded("a");
		delete();
		savedKills.clear();
		KillRecord theirs = uploaded("c");
		onDeleted.accept(new DeletedData());
		nextTick();
		assertEquals(Long.valueOf(7), theirs.getServerKillId());
	}
}

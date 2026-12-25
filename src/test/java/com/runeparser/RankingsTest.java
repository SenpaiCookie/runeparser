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
import com.runeparser.rank.StartResult;
import com.runeparser.track.KillHistory;
import com.runeparser.track.KillRecord;
import com.runeparser.track.LiveFight;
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
import net.runelite.api.Skill;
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
	/** What the server was asked to publish in one go, and what to tell when it has. */
	private final List<String> publishing = new ArrayList<>();
	/** The failed kills that were sent. */
	private final List<String> uploaded = new ArrayList<>();
	private Consumer<PublishResult> onPublished;
	private Consumer<String> onNotPublished;
	private Consumer<DeletedData> onDeleted;
	private Consumer<String> onNotDeleted;
	/** The fights the server was told of, and what to tell when it has answered. */
	private final List<String> started = new ArrayList<>();
	private Consumer<StartResult> onStarted;
	private Consumer<String> onNotStarted;
	private KillReport lastReport;
	private long accountHash = 1;
	/** Run by hand, as if the game's next tick came. */
	private final List<Runnable> later = new ArrayList<>();
	private Rankings rankings;

	private static final class Settings implements RuneParserConfig
	{
		boolean on = true;
		boolean name;
		boolean failedToo;
		String server = RuneParserConfig.super.serverUrl();

		@Override
		public boolean uploadKills()
		{
			return on;
		}

		@Override
		public boolean uploadFailedKills()
		{
			return failedToo;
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
			"getAccountHash".equals(method.getName()) ? (Object) accountHash
				: "getWorldType".equals(method.getName()) ? EnumSet.of(WorldType.MEMBERS) : null);
		RankingClient server = new RankingClient(new OkHttpClient(), new Gson())
		{
			@Override
			public void start(String url, String secret, String playerId, String fight, Consumer<StartResult> onResult, Consumer<String> onError)
			{
				started.add(fight);
				onStarted = onResult;
				onNotStarted = onError;
			}

			@Override
			public void submit(String url, String secret, KillReport report, Consumer<RankingResult> onResult, Consumer<String> onError)
			{
				if (!Boolean.TRUE.equals(report.getDied()))
				{
					throw new AssertionError("uploaded a kill");
				}
				uploaded.add(report.getClientId());
				lastReport = report;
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
			public void publishAll(String url, String secret, String playerId, List<Long> kills, List<Long> raids,
				Consumer<PublishResult> onResult, Consumer<String> onError)
			{
				publishing.add("kills " + kills + " raids " + raids);
				onPublished = onResult;
				onNotPublished = onError;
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

	@Test
	public void theRoomsOwnDamageIsNoTeamMateInASoloRun()
	{
		KillRecord alone = waitingMaiden("a");
		alone.setTeamSize(1);
		alone.setOthersDamage(140);
		settings.on = false;
		RaidRecord run = run("a");
		run.setTeamSize(1);
		rankings.onRaidCompleted(run);
		assertTrue(alone.isSolo());

		settings.on = true;
		KillRecord together = waitingMaiden("b");
		settings.on = false;
		run = run("b");
		run.setTeamSize(3);
		rankings.onRaidCompleted(run);
		assertFalse(together.isSolo());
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

	/** A failed kill as the plugin handles a new one. */
	private KillRecord failed(String id)
	{
		KillRecord kill = new KillRecord();
		kill.setId(id);
		kill.setBoss("Vardorvis");
		kill.setDied(true);
		kill.setTimeline(Collections.singletonList(TimelineEvent.death(40)));
		kill.setRankingStatus(rankings.statusOfNew(kill));
		kill.setSendable(rankings.isLeftToYou(kill));
		savedKills.add(kill);
		rankings.onKill(kill);
		return kill;
	}

	private void runLater()
	{
		List<Runnable> now = new ArrayList<>(later);
		later.clear();
		now.forEach(Runnable::run);
	}

	private static StartResult ticket(String ticket)
	{
		StartResult result = new StartResult();
		result.setTicket(ticket);
		return result;
	}

	@Test
	public void theWebsiteIsToldOfAFightOnlyWhenItsOn()
	{
		LiveFight fight = new LiveFight("Vardorvis", Collections.singletonMap(Skill.ATTACK, 14_000_000));
		settings.on = false;
		rankings.onStart(fight);
		assertTrue(started.isEmpty());

		settings.on = true;
		accountHash = -1;
		rankings.onStart(fight);
		assertTrue("not logged in", started.isEmpty());

		accountHash = 1;
		rankings.onStart(fight);
		assertEquals(Collections.singletonList("Vardorvis"), started);
		onStarted.accept(ticket("first"));
		assertNull("only on the client thread", fight.getTicket());
		runLater();
		assertEquals("first", fight.getTicket());
	}

	@Test
	public void aTicketIsAskedForTwiceAtMost()
	{
		LiveFight fight = new LiveFight("Vardorvis", Collections.emptyMap());
		rankings.onStart(fight);
		for (int i = 0; i < 3; i++)
		{
			onNotStarted.accept("no internet");
			runLater();
		}
		assertEquals(Arrays.asList("Vardorvis", "Vardorvis"), started);
		assertNull(fight.getTicket());
	}

	@Test
	public void aKillGoesWithItsTicketAndYourXpOnlyWithYourName()
	{
		settings.failedToo = true;
		KillRecord kill = failedWith("a", "ticket");
		assertEquals("ticket", lastReport.getTicket());
		assertNull("it would say who you are", lastReport.getExperience());
		assertEquals("a second try has it too", "ticket", kill.getTicket());
	}

	private KillRecord failedWith(String id, String ticket)
	{
		KillRecord kill = new KillRecord();
		kill.setId(id);
		kill.setBoss("Vardorvis");
		kill.setDied(true);
		kill.setTimeline(Collections.singletonList(TimelineEvent.death(40)));
		LiveFight live = new LiveFight("Vardorvis", Collections.singletonMap(Skill.ATTACK, 14_000_000));
		live.setTicket(ticket);
		kill.setLive(live);
		kill.setExperience(live.experienceByName());
		kill.setRankingStatus(rankings.statusOfNew(kill));
		savedKills.add(kill);
		rankings.onKill(kill);
		return kill;
	}

	@Test
	public void failedKillsStayHereUnlessYouSendThem()
	{
		KillRecord kept = failed("a");
		assertEquals("Only on this computer", kept.getRankingStatus());
		assertTrue(kept.isSendable());
		assertEquals(Collections.emptyList(), uploaded);

		// With the website off not even by hand
		settings.on = false;
		rankings.send(kept);
		KillRecord off = failed("b");
		assertEquals(OFF, off.getRankingStatus());
		assertTrue(off.isSendable());
		assertEquals(Collections.emptyList(), uploaded);

		settings.on = true;
		rankings.send(kept);
		rankings.send(kept);
		assertEquals(Collections.singletonList("a"), uploaded);
		assertFalse(kept.isSendable());

		settings.failedToo = true;
		assertFalse(failed("c").isSendable());
		assertEquals(Arrays.asList("a", "c"), uploaded);
		// A setting for failed kills says nothing about the others
		assertFalse(rankings.isLeftToYou(maiden("d")));
	}

	@Test
	public void theChatSaysHowFarYouGot()
	{
		KillRecord kill = failed("a");
		kill.setDurationSeconds(72);
		assertEquals("You died to Vardorvis after 1:12. The side panel shows what hit you.", ChatLines.failedSummary(kill));
		kill.setBossLeft(23);
		assertEquals("You died to Vardorvis after 1:12, with 23% of its hitpoints left. The side panel shows what hit you.", ChatLines.failedSummary(kill));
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
		rankings.publishAll(savedKills, savedRaids, answers::add);
		assertEquals(Collections.nCopies(3, "the website is off, turn it on first"), answers);
	}

	private KillRecord hidden(String id, long serverId)
	{
		KillRecord kill = maiden(id);
		kill.setServerKillId(serverId);
		kill.setPublicAt(System.currentTimeMillis() / 1000 + 3600);
		return kill;
	}

	@Test
	public void everythingHiddenIsPublishedInOneGo()
	{
		KillRecord first = hidden("a", 1);
		KillRecord second = hidden("b", 2);
		KillRecord inRun = hidden("c", 3);
		KillRecord gone = hidden("d", 4);
		KillRecord open = hidden("e", 5);
		open.setPublicAt(100L);
		KillRecord notUploaded = maiden("f");
		KillRecord ofAnotherAccount = hidden("g", 7);
		savedKills.remove(ofAnotherAccount);
		RaidRecord run = run("c");
		run.setServerRaidId(8L);
		run.setPublicAt(first.getPublicAt());
		inRun.setRunId("run");

		rankings.publishAll(Arrays.asList(first, second, gone, open, notUploaded, ofAnotherAccount), savedRaids, answers::add);
		assertEquals(Collections.singletonList("kills [1, 2, 4] raids [8]"), publishing);
		assertTrue("not before the server did it", PublishDelay.isHidden(first.getPublicAt()) && answers.isEmpty());

		PublishResult result = new Gson().fromJson("{\"publicAt\": 1000, \"kills\": [1, 2], \"raids\": [8]}", PublishResult.class);
		onPublished.accept(result);
		later.remove(0).run();
		for (Long publicAt : Arrays.asList(first.getPublicAt(), second.getPublicAt(), inRun.getPublicAt(), run.getPublicAt()))
		{
			assertEquals(Long.valueOf(1000), publicAt);
		}
		assertTrue(PublishDelay.isHidden(gone.getPublicAt()));
		assertEquals(Collections.singletonList("1 of the 4 is no longer on the website"), answers);
	}

	@Test
	public void whenPublishingAllFailsEverythingStaysHidden()
	{
		KillRecord kill = hidden("a", 1);
		rankings.publishAll(savedKills, savedRaids, answers::add);
		onNotPublished.accept("the server can't be reached");
		later.remove(0).run();
		assertTrue(PublishDelay.isHidden(kill.getPublicAt()));
		assertEquals(Collections.singletonList("the server can't be reached"), answers);

		kill.setPublicAt(100L);
		rankings.publishAll(savedKills, savedRaids, answers::add);
		assertEquals("nothing left to ask for", 1, publishing.size());
		assertNull(answers.get(1));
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

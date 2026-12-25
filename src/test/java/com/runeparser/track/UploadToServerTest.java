package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNotNull;

import com.google.gson.Gson;
import com.runeparser.rank.DeletedData;
import com.runeparser.rank.KillReport;
import com.runeparser.rank.PublishResult;
import com.runeparser.rank.RaidRankingResult;
import com.runeparser.rank.RaidReport;
import com.runeparser.rank.RankingClient;
import com.runeparser.rank.RankingResult;
import com.runeparser.rank.StartResult;
import com.runeparser.rank.UploadToken;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.runelite.api.HitsplatID;
import net.runelite.api.Skill;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The plugin's own uploads against a real rankings server, to see that the two still understand each
 * other. Skipped unless RUNEPARSER_TEST_SERVER has the address of one with an empty test database:
 * {@code python ranking_server.py --port 8099 --db test.sqlite3}.
 */
public class UploadToServerTest
{
	private static final String SERVER = System.getenv("RUNEPARSER_TEST_SERVER");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private static final String LATE = "It wasn't sent right after the fight, and only those are ranked";
	private final RankingClient client = new RankingClient(new OkHttpClient(), new Gson());
	private final BlockingQueue<Object> answers = new LinkedBlockingQueue<>();
	private final String secret = UploadToken.newSecret();
	private final String playerId = RankingClient.playerId(System.nanoTime());

	@Before
	public void needsAServer()
	{
		assumeNotNull(SERVER);
	}

	private Object answer() throws Exception
	{
		Object answer = answers.poll(10, TimeUnit.SECONDS);
		assertNotNull("no answer", answer);
		return answer;
	}

	private static KillRecord graardor(int damagePerHit) throws Exception
	{
		FakeGame game = new FakeGame();
		game.login();
		FakeGame.Monster graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		game.loadout = FakeGame.warhammer().build();
		game.special(graardor);
		game.ticks(1);
		game.hit(graardor, 15);
		game.ticks(5);
		game.loadout = FakeGame.whip().build();
		for (int left = 240; left > 0; left -= damagePerHit)
		{
			game.attack(graardor);
			game.xpFor(Skill.ATTACK, damagePerHit);
			game.ticks(1);
			game.hit(graardor, damagePerHit);
			game.ticks(3);
		}
		// Time on an add goes up too, and the server's checks have nothing against it
		FakeGame.Monster add = new FakeGame.Monster(2216, "Sergeant Strongstack", 8);
		game.attack(add);
		game.ticks(1);
		game.hit(add, 30);
		game.ticks(3);
		game.die(graardor);
		game.ticks(12);
		return game.kills.get(0);
	}

	private Object submit(KillRecord kill, String as) throws Exception
	{
		return submit(kill, as, playerId);
	}

	private Object submit(KillRecord kill, String as, String id) throws Exception
	{
		KillReport report = KillReport.from(kill, id, "test", false);
		report.setPublishAfterMinutes(60);
		client.submit(SERVER, as, report, answers::add, answers::add);
		return answer();
	}

	@Test
	public void aKillIsStoredOnceAndOnlyItsOwnerCanPublishIt() throws Exception
	{
		KillRecord kill = graardor(20);
		RankingResult first = (RankingResult) submit(kill, secret);
		assertNotNull(first.getViewKey());
		assertNotNull(first.getPublicAt());
		// Only the missing name and ticket keep it from the rankings: the server's checks have nothing to say
		assertEquals(first.getNotRanked().toString(), 2, first.getNotRanked().size());
		assertTrue(first.getNotRanked().contains(LATE));
		assertTrue(first.getWaiting().toString(), first.getWaiting().isEmpty());
		assertEquals(first.getKillId(), ((RankingResult) submit(kill, secret)).getKillId());

		String stranger = UploadToken.newSecret();
		assertTrue(((String) submit(graardor(24), stranger)).contains("another RuneLite install"));
		client.publish(SERVER, stranger, "kills", first.getKillId(), playerId, answers::add, answers::add);
		assertTrue(answer() instanceof String);
		client.publish(SERVER, secret, "kills", first.getKillId(), playerId, answers::add, answers::add);
		assertTrue(((PublishResult) answer()).getPublicAt() <= System.currentTimeMillis() / 1000 + 5);
	}

	/** A fight of two seconds, so that the website's own clock can agree with how long it took. */
	@Test
	public void aFightTheWebsiteWasToldOfCountsOnce() throws Exception
	{
		FakeGame game = new FakeGame();
		game.login();
		FakeGame.Monster graardor = new FakeGame.Monster(2215, "General Graardor", 7);
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 40);
		assertEquals(1, game.started.size());
		LiveFight fight = game.started.get(0);
		assertEquals("General Graardor", fight.getName());
		client.start(SERVER, secret, playerId, fight.getName(), answers::add, answers::add);
		fight.setTicket(((StartResult) answer()).getTicket());
		game.ticks(2);
		game.die(graardor);
		game.ticks(12);

		KillRecord kill = game.kills.get(0);
		assertSame(fight, kill.getLive());
		assertEquals(7, kill.getExperience().size());
		kill.setTicket(fight.getTicket());
		RankingResult answer = (RankingResult) submit(kill, secret);
		assertFalse(answer.getNotRanked().toString(), answer.getNotRanked().contains(LATE));

		kill.setId(UUID.randomUUID().toString());
		assertTrue("a ticket is for one kill", ((RankingResult) submit(kill, secret)).getNotRanked().contains(LATE));
	}

	/** Two players in one fight, each with their own game: whose hits are whose is all that's different. */
	@Test
	public void teammatesConfirmEachOther() throws Exception
	{
		String[] ids = {playerId, RankingClient.playerId(System.nanoTime())};
		String[] secrets = {secret, UploadToken.newSecret()};
		FakeGame[] games = {new FakeGame(), new FakeGame()};
		FakeGame.Monster[] graardors = new FakeGame.Monster[2];
		for (int i = 0; i < 2; i++)
		{
			games[i].login();
			// Their games didn't start on the same tick
			games[i].ticks(3 * i);
			games[i].varps.put(VarPlayerID.HPBAR_HUD_NPC, 2215);
			games[i].varbits.put(VarbitID.HPBAR_HUD_BASEHP, 400);
			games[i].varbits.put(VarbitID.HPBAR_HUD_HP, 400);
			graardors[i] = new FakeGame.Monster(2215, "General Graardor", 7);
		}
		int left = 400;
		for (int turn = 0; turn < 14; turn++)
		{
			int hitter = turn % 2, watcher = 1 - hitter, damage = 20 + turn;
			left -= damage;
			for (int i = 0; i < 2; i++)
			{
				graardors[i].hpPercent = Math.max(1, 100 * left / 400);
			}
			games[hitter].attack(graardors[hitter]);
			games[hitter].ticks(1);
			games[watcher].ticks(1);
			games[hitter].hit(graardors[hitter], damage);
			games[watcher].splat(graardors[watcher], HitsplatID.DAMAGE_OTHER, damage);
			games[hitter].ticks(2);
			games[watcher].ticks(2);
		}

		long[] kills = new long[2];
		String[] keys = new String[2];
		for (int i = 0; i < 2; i++)
		{
			client.start(SERVER, secrets[i], ids[i], "General Graardor", answers::add, answers::add);
			String ticket = ((StartResult) answer()).getTicket();
			games[i].die(graardors[i]);
			games[i].ticks(12);
			KillRecord kill = games[i].kills.get(0);
			assertFalse(kill.isSolo());
			kill.setTicket(ticket);
			RankingResult answer = (RankingResult) submit(kill, secrets[i], ids[i]);
			assertFalse(answer.getNotRanked().toString(), answer.getNotRanked().contains(LATE));
			kills[i] = answer.getKillId();
			keys[i] = answer.getViewKey();
		}
		for (int i = 0; i < 2; i++)
		{
			Request request = new Request.Builder().url(SERVER + "/api/kills/" + kills[i]).header("X-View-Key", keys[i]).build();
			try (Response response = new OkHttpClient().newCall(request).execute())
			{
				String page = response.body().string();
				assertTrue(page.substring(0, Math.min(600, page.length())), page.contains("\"confirmed\":1") || page.contains("\"confirmed\": 1"));
			}
		}
	}

	@Test
	public void aRaidRunGoesUpWithItsKills() throws Exception
	{
		FakeGame game = new FakeGame();
		game.login();
		FakeGame.Monster akkha = new FakeGame.Monster(11789, "Akkha", 3);
		game.attack(akkha);
		game.ticks(1);
		game.hit(akkha, 40);
		game.ticks(5);
		game.die(akkha);
		game.ticks(12);
		KillRecord kill = game.kills.get(0);
		assertEquals("Tombs of Amascut", kill.getRaid());

		RaidRecord run = new RaidRecord();
		run.setId(UUID.randomUUID().toString());
		run.setRaid(kill.getRaid());
		run.setMode("Normal mode");
		run.setRaidLevel(150);
		run.setTeamSize(1);
		run.setTotalSeconds(1500);
		run.setOfficialTotal(true);
		run.setDamage(40);
		RaidRecord.Split split = new RaidRecord.Split();
		split.setRoom("Akkha");
		split.setDuration(90);
		split.setOfficial(true);
		run.setSplits(Collections.singletonList(split));
		kill.setRunId(run.getId());

		assertTrue(submit(kill, secret) instanceof RankingResult);
		client.submitRaid(SERVER, secret, RaidReport.from(run, playerId, "test"), answers::add, answers::add);
		Object answer = answer();
		assertTrue(answer.toString(), answer instanceof RaidRankingResult);
		assertNotNull(((RaidRankingResult) answer).getRaidId());
	}

	@Test
	public void aFailedKillIsTakenAndNeverRanked() throws Exception
	{
		KillRecord kill = graardor(20);
		kill.setDied(true);
		kill.setKillCount(null);
		kill.setBossLeft(12);
		RankingResult answer = (RankingResult) submit(kill, secret);
		assertNotNull(answer.getKillId());
		assertNull(answer.getOverall());
		assertEquals(Collections.singletonList("Failed kills are never ranked"), answer.getNotRanked());
	}

	@Test
	public void severalKillsArePublishedInOneGo() throws Exception
	{
		Long first = ((RankingResult) submit(graardor(20), secret)).getKillId();
		Long second = ((RankingResult) submit(graardor(24), secret)).getKillId();
		List<Long> none = Collections.emptyList();
		client.publishAll(SERVER, UploadToken.newSecret(), playerId, Arrays.asList(first, second), none, answers::add, answers::add);
		assertTrue(((String) answer()).contains("another RuneLite install"));
		client.publishAll(SERVER, secret, playerId, Arrays.asList(first, second, 999999999L), none, answers::add, answers::add);
		PublishResult result = (PublishResult) answer();
		assertEquals(Arrays.asList(first, second), result.getKills());
		assertEquals(none, result.getRaids());
		assertTrue(result.getPublicAt() <= System.currentTimeMillis() / 1000 + 5);
	}

	@Test
	public void youCanGetYourDataAndHaveItDeleted() throws Exception
	{
		RankingResult kill = (RankingResult) submit(graardor(20), secret);
		Filepath file = Filepath.Unchecked.getRooted(folder.getRoot().toPath().resolve("mine.zip"));
		String stranger = UploadToken.newSecret();
		client.downloadData(SERVER, stranger, playerId, file, () -> answers.add("done"), answers::add);
		assertTrue(((String) answer()).contains("another RuneLite install"));
		client.deleteData(SERVER, stranger, playerId, answers::add, answers::add);
		assertTrue(((String) answer()).contains("another RuneLite install"));

		client.downloadData(SERVER, secret, playerId, file, () -> answers.add("done"), answers::add);
		assertEquals("done", answer());
		try (ZipFile zip = new ZipFile(Filepath.Unchecked.getFile(file)))
		{
			ZipEntry mine = zip.getEntry("kills/" + kill.getKillId() + " general-graardor.json");
			assertNotNull(Collections.list(zip.entries()).toString(), mine);
			assertTrue(mine.getSize() > 1000);
			assertNotNull(zip.getEntry("account.json"));
		}

		client.deleteData(SERVER, secret, playerId, answers::add, answers::add);
		DeletedData deleted = (DeletedData) answer();
		assertEquals(1, deleted.getKills());
		assertEquals(0, deleted.getRuns());
		client.downloadData(SERVER, secret, playerId, file, () -> answers.add("done"), answers::add);
		assertTrue(((String) answer()).contains("nothing about this account"));
	}
}

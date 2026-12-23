package com.runeparser.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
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
import com.runeparser.rank.UploadToken;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.runelite.api.Skill;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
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
		KillReport report = KillReport.from(kill, playerId, "test", false);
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
		// Only the missing name keeps it from the rankings: the server's checks have nothing to say
		assertEquals(first.getNotRanked().toString(), 1, first.getNotRanked().size());
		assertTrue(first.getWaiting().toString(), first.getWaiting().isEmpty());
		assertEquals(first.getKillId(), ((RankingResult) submit(kill, secret)).getKillId());

		String stranger = UploadToken.newSecret();
		assertTrue(((String) submit(graardor(24), stranger)).contains("another RuneLite install"));
		client.publish(SERVER, stranger, "kills", first.getKillId(), playerId, answers::add, answers::add);
		assertTrue(answer() instanceof String);
		client.publish(SERVER, secret, "kills", first.getKillId(), playerId, answers::add, answers::add);
		assertTrue(((PublishResult) answer()).getPublicAt() <= System.currentTimeMillis() / 1000 + 5);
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

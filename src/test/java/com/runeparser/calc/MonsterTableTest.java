package com.runeparser.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import java.io.InputStream;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Checks the generated boss table the plugin ships with.
 */
public class MonsterTableTest
{
	private static MonsterRepository monsters;

	@BeforeClass
	public static void load() throws Exception
	{
		try (InputStream in = MonsterTableTest.class.getResourceAsStream("/com/runeparser/monsters.json"))
		{
			assertNotNull("monsters.json is missing", in);
			monsters = MonsterRepository.load(new Gson(), in);
		}
	}

	@Test
	public void wardensObeliskAndCoreDieWithoutEndingTheFight()
	{
		MonsterStats obelisk = monsters.find(11751, "Obelisk");
		assertEquals("Wardens", obelisk.getEncounter());
		assertEquals("Phase 1", obelisk.getVariant());
		assertFalse(obelisk.endsFightOnDeath());
		// The core is destroyed at the end of phase 2
		MonsterStats core = monsters.find(11771, "Core");
		assertEquals("Wardens", core.getEncounter());
		assertFalse(core.endsFightOnDeath());
		assertTrue(monsters.find(11762, "Tumeken's Warden").endsFightOnDeath());
	}

	@Test
	public void apmekenAndHetPathsAreRoomsWithTheirNpcs()
	{
		assertEquals("Path of Apmeken", monsters.find(11713, "Baboon Thrower").getEncounter());
		assertEquals("Path of Apmeken", monsters.find(11718, "Baboon Thrall").getEncounter());
		assertEquals("Path of Het", monsters.find(11707, "Het's Seal").getEncounter());
		assertTrue(monsters.isRoom("Path of Apmeken"));
		assertTrue(monsters.isRoom("Path of Het"));
		// Bosses with a phase that dies on the way are still bosses
		assertFalse(monsters.isRoom("Wardens"));
		assertFalse(monsters.isRoom("Ba-Ba"));
		assertFalse(monsters.isRoom("Vorkath"));
	}

	@Test
	public void brutusAndDemonicBrutusAreSeparateBosses()
	{
		MonsterStats brutus = monsters.find(15626, "Brutus");
		assertEquals("Brutus", brutus.getEncounter());
		assertEquals(58, brutus.getHitpoints());

		MonsterStats demonic = monsters.find(15628, "Demonic Brutus");
		assertEquals("Demonic Brutus", demonic.getEncounter());
		assertEquals(750, demonic.getHitpoints());
	}

	@Test
	public void partyScaledHitpointsStillAllowSetupDps()
	{
		MonsterStats moia = monsters.find(16667, "Moia");
		assertTrue("only her hitpoints scale with the party", moia.isDpsSupported());
		assertFalse(moia.isLuckSupported());
		assertEquals("The Smorks", monsters.find(16640, "Bork").getArmourGrowsWith());
		assertFalse("CoX stats scale with the party", monsters.find(7551, "Great Olm").isDpsSupported());
		assertTrue(monsters.find(7222, "Scurrius").isDpsSupported());
	}

	@Test
	public void ocellusFourthPhaseStartsWithWhatHeSays()
	{
		assertEquals("Phase 3", monsters.find(16677, "Ocellus").getVariant());
		assertEquals("Phase 4", monsters.afterShout(16677, "Ocellus", "End...").getVariant());
		assertNull(monsters.afterShout(16677, "Ocellus", "The void... will take you..."));
		assertNull(monsters.afterShout(16674, "Ocellus", "End..."));
		assertNull(monsters.afterShout(16667, "Moia", "End..."));
	}

	@Test
	public void sharedIdsUseTheFirstForm()
	{
		// Normal and Awakened Leviathan share an id; the post-quest stats are used until we can tell them apart
		MonsterStats leviathan = monsters.find(12214, "The Leviathan");
		assertEquals("Post-quest", leviathan.getVariant());
		assertEquals(900, leviathan.getHitpoints());
	}

	@Test
	public void multiNpcBossesShareOneFight()
	{
		assertEquals("Grotesque Guardians", monsters.find(7852, "Dawn").getEncounter());
		assertEquals("Royal Titans", monsters.find(14147, "Eldric the Ice King").getEncounter());
		assertTrue(monsters.isKnownBoss("Grotesque Guardians"));
	}

	@Test
	public void raidsAndDamageReductionHaveNoLuck()
	{
		MonsterStats verzik = monsters.find(8374, "Verzik Vitur");
		assertEquals("Normal mode", verzik.getMode());
		assertFalse(verzik.isLuckSupported());
		assertFalse(monsters.find(319, "Corporeal Beast").isLuckSupported());
		assertTrue(monsters.find(8061, "Vorkath").isLuckSupported());
	}

	@Test
	public void vardorvisDefenceScales()
	{
		MonsterStats vardorvis = monsters.find(12223, "Vardorvis");
		assertEquals(Integer.valueOf(145), vardorvis.getDefenceLevelAtZeroHp());
	}

	@Test
	public void lowestDefencesComeFromTheTable()
	{
		assertEquals(Integer.valueOf(50), monsters.find(11730, "Zebak").getMinDefence());
		assertEquals(Integer.valueOf(120), monsters.find(11761, "Elidinis' Warden").getMinDefence());
		MonsterStats vardorvis = monsters.find(12223, "Vardorvis");
		assertEquals(Integer.valueOf(vardorvis.getDefenceLevel()), vardorvis.getMinDefence());
	}

	@Test
	public void questAndAwakenedVardorvisHaveTheirOwnStats()
	{
		MonsterStats quest = monsters.find(12224, "Vardorvis");
		assertEquals("Quest", quest.getMode());
		assertEquals(180, quest.defenceLevelAt(1.0));
		assertEquals(130, quest.defenceLevelAt(0));

		MonsterStats normal = monsters.find(12223, "Vardorvis");
		MonsterStats awakened = monsters.inMode(normal, "Awakened");
		assertEquals("Awakened", awakened.getMode());
		assertTrue(awakened.getDefenceLevel() > normal.getDefenceLevel());
		assertEquals(normal, monsters.inMode(normal, null));
	}

	@Test
	public void questVersionsAreTheirOwnMode()
	{
		assertEquals("Quest", monsters.find(16309, "Mad Angel").getMode());
		assertNull(monsters.find(16305, "Mad Angel").getMode());
		assertEquals(755, monsters.find(16305, "Mad Angel").getHitpoints());
		assertEquals("Quest", monsters.find(15010, "Shellbane gryphon").getMode());
		assertNull(monsters.find(14860, "Shellbane gryphon").getMode());
	}

	@Test
	public void bossesWhoseDamageTheTableCantTellHaveNoSetupDps()
	{
		assertFalse(monsters.find(15742, "Maggot King").isDpsSupported());
		assertFalse("at most 24 a hit", monsters.find(8917, "Fragment of Seren").isDpsSupported());
		assertTrue(monsters.find(8094, "Galvek").isDpsSupported());
	}

	@Test
	public void unknownFormsBelongToTheirNamesFight()
	{
		assertEquals("Wardens", monsters.encounterOf(11765, "Elidinis' Warden"));
		assertEquals("Kephri", monsters.encounterOf(11720, "Kephri"));
		assertNull(monsters.encounterOf(1, "Goblin"));
		assertNull(monsters.encounterOf(1, null));
	}

	@Test
	public void formsThatCantBeHurtSayWhy()
	{
		MonsterStats charging = monsters.find(11764, "Tumeken's Warden");
		assertEquals("Wardens", charging.getEncounter());
		assertNotNull(charging.getImmune());
		assertNull(monsters.find(11762, "Tumeken's Warden").getImmune());
	}

	@Test
	public void someMonstersDefendAgainstMagicWithDefence()
	{
		MonsterStats brawler = monsters.find(11709, "Baboon Brawler");
		assertEquals(brawler.getDefenceLevel(), brawler.magicDefenceLevel(DefenceDrain.NONE));
	}
}

package com.runeparser.track;

import com.google.gson.Gson;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.WeaponCategory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import net.runelite.api.ChatMessageType;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.HeadIcon;
import net.runelite.api.HitsplatID;
import net.runelite.api.Projectile;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.SpotanimID;
import net.runelite.api.gameval.SpriteID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Whole fights, from the first swing to the saved kill. */
public class FightTrackerTest
{
	private FakeGame game;
	private FakeGame.Monster graardor;

	@Before
	public void setUp() throws Exception
	{
		game = new FakeGame();
		game.login();
		graardor = new FakeGame.Monster(2215, "General Graardor", 7);
	}

	private static List<TimelineEvent> of(KillRecord kill, String type)
	{
		return kill.getTimeline().stream().filter(e -> type.equals(e.getType())).collect(Collectors.toList());
	}

	private static List<List<Integer>> hits(KillRecord kill, boolean matched)
	{
		return of(kill, TimelineEvent.HIT).stream().filter(e -> e.getMatched() == matched).map(TimelineEvent::getHits)
			.collect(Collectors.toList());
	}

	/** A whip attack that lands a tick later, with its XP. */
	private void whip(FakeGame.Monster monster, int damage)
	{
		game.attack(monster);
		game.xpFor(Skill.ATTACK, damage);
		game.ticks(1);
		game.hit(monster, damage);
		game.ticks(3);
	}

	private KillRecord finish(FakeGame.Monster boss)
	{
		game.die(boss);
		game.ticks(12);
		assertEquals(1, game.kills.size());
		return game.kills.get(0);
	}

	@Test
	public void aKillHasItsAttacksDamageAndSetup()
	{
		whip(graardor, 30);
		whip(graardor, 0);
		whip(graardor, 25);
		whip(graardor, 20);
		KillRecord kill = finish(graardor);

		assertEquals("General Graardor", kill.getBoss());
		assertEquals(75, kill.getDamage());
		assertEquals(4, of(kill, TimelineEvent.ATTACK).size());
		assertEquals(Arrays.asList(Arrays.asList(30), Arrays.asList(0), Arrays.asList(25), Arrays.asList(20)), hits(kill, true));
		assertNotNull(kill.getSetupDps());
		assertEquals("Abyssal whip", kill.getWeapon());
		assertEquals(Integer.valueOf(30), of(kill, TimelineEvent.ATTACK).get(0).getXpDamage());
	}

	@Test
	public void aHitOnYouIsFromTheAttackThatStartedOnItsTick()
	{
		whip(graardor, 30);
		// The game sends your hit before the animation it belongs to
		game.hitMe(20);
		game.attackedBy(graardor, 7018);
		whip(graardor, 25);

		TimelineEvent taken = of(finish(graardor), TimelineEvent.TAKEN).get(0);
		assertEquals("attack", taken.getCause());
		assertEquals(Integer.valueOf(7018), taken.getAnimation());
		assertEquals("General Graardor", taken.getSource());
	}

	@Test
	public void aProjectileFlyingOverYouHitsYou()
	{
		whip(graardor, 30);
		game.flyingPast(4269, 6);
		game.hitMe(12);
		game.ticks(1);
		game.flyingPast(4269, 1);
		game.hitMe(25);
		whip(graardor, 25);

		List<TimelineEvent> taken = of(finish(graardor), TimelineEvent.TAKEN);
		assertEquals("unknown", taken.get(0).getCause());
		assertEquals("projectile", taken.get(1).getCause());
		assertEquals(Integer.valueOf(4269), taken.get(1).getProjectile());
	}

	@Test
	public void aFlyingAxeIsFollowedWithoutTouchingAnyone()
	{
		FakeGame.Monster vardorvis = new FakeGame.Monster(NpcID.VARDORVIS, "Vardorvis", 7);
		FakeGame.Monster axe = new FakeGame.Monster(NpcID.VARDORVIS_BIG_TENTACLE, null, 9);
		FakeGame.Monster bystander = new FakeGame.Monster(1, "Man", 10);
		whip(vardorvis, 30);
		game.tracker.onNpcSpawned(axe.npc);
		game.tracker.onNpcSpawned(bystander.npc);
		game.ticks(2);
		// Lets go on the spot, then flies
		axe.id = NpcID.VARDORVIS_AXE;
		game.tracker.onNpcChanged(axe.npc);
		game.ticks(1);
		axe.at = new WorldPoint(3203, 3209, 0);
		game.ticks(1);
		game.tracker.onNpcDespawned(axe.npc);
		whip(vardorvis, 25);

		KillRecord kill = finish(vardorvis);
		List<TimelineEvent> seen = of(kill, TimelineEvent.NPC).stream().filter(e -> e.getIndex() == 9).collect(Collectors.toList());
		assertEquals(Arrays.asList(12225, 12227, 12227, null), seen.stream().map(TimelineEvent::getId).collect(Collectors.toList()));
		assertEquals(Integer.valueOf(3203), seen.get(2).getX());
		assertEquals(Boolean.FALSE, seen.get(3).getOn());
		assertTrue(of(kill, TimelineEvent.NPC).stream().noneMatch(e -> e.getIndex() == 10));
		assertTrue("only hazards have their id", of(kill, TimelineEvent.NPC).stream().noneMatch(e -> e.getIndex() == 7 && e.getId() != null));
	}

	@Test
	public void whatIsFiredAtYouIsInTheReplayOnce()
	{
		whip(graardor, 30);
		Projectile spell = game.projectile(graardor, 1202);
		game.tracker.onProjectile(spell);
		game.ticks(1);
		game.tracker.onProjectile(spell);
		whip(graardor, 25);

		List<TimelineEvent> missiles = of(finish(graardor), TimelineEvent.MISSILE);
		assertEquals(1, missiles.size());
		TimelineEvent missile = missiles.get(0);
		assertEquals(Integer.valueOf(1202), missile.getProjectile());
		assertEquals("General Graardor", missile.getSource());
		assertEquals(Integer.valueOf(7), missile.getIndex());
		assertEquals(Integer.valueOf(1), missile.getFlight());
		assertEquals(Integer.valueOf(3207), missile.getY());
		assertNull("aimed at you, not at a tile", missile.getTiles());
	}

	@Test
	public void aProjectileHitsOnlyOnce()
	{
		whip(graardor, 30);
		Projectile spell = game.projectile(graardor, 1202);
		game.tracker.onProjectile(spell);
		game.ticks(1);
		game.hitMe(0);
		game.ticks(1);
		// Still on screen when something else hits you
		game.tracker.onProjectile(spell);
		game.hitMe(8);
		whip(graardor, 25);

		List<TimelineEvent> taken = of(finish(graardor), TimelineEvent.TAKEN);
		assertEquals(Integer.valueOf(1202), taken.get(0).getProjectile());
		assertEquals("unknown", taken.get(1).getCause());
	}

	@Test
	public void aThrallHitDoesNotTakeTheShadowsPlace()
	{
		game.loadout = FakeGame.shadow().build();
		for (int damage : new int[]{50, 40, 60})
		{
			// The shadow's hit lands four ticks after the cast; the thrall hits in between
			game.attack(graardor);
			game.xpFor(Skill.MAGIC, damage);
			game.ticks(2);
			game.hit(graardor, 3);
			game.ticks(2);
			game.hit(graardor, damage);
			game.ticks(1);
		}
		KillRecord kill = finish(graardor);

		// The first cast comes before anything is known about the XP, but its own XP already tells
		assertEquals(Arrays.asList(Arrays.asList(50), Arrays.asList(40), Arrays.asList(60)), hits(kill, true));
		assertEquals(Collections.nCopies(3, Arrays.asList(3)), hits(kill, false));
	}

	@Test
	public void aMissedShadowCastWaitsForItsOwnSplash()
	{
		game.loadout = FakeGame.shadow().build();
		for (int damage : new int[]{50, 0, 60})
		{
			game.attack(graardor);
			game.xpFor(Skill.MAGIC, damage);
			game.ticks(2);
			game.hit(graardor, 2);
			game.ticks(2);
			game.hit(graardor, damage);
			game.ticks(1);
		}
		assertEquals(Arrays.asList(Arrays.asList(50), Arrays.asList(0), Arrays.asList(60)), hits(finish(graardor), true));
	}

	@Test
	public void aWarhammerSpecialLowersDefenceForTheAttacksAfterIt()
	{
		whip(graardor, 20);
		game.loadout = FakeGame.warhammer().build();
		game.special(graardor);
		game.xpFor(Skill.ATTACK, 50);
		game.ticks(1);
		game.hit(graardor, 50);
		game.ticks(5);
		game.loadout = FakeGame.whip().build();
		whip(graardor, 20);
		KillRecord kill = finish(graardor);

		List<TimelineEvent> drains = of(kill, TimelineEvent.DEFENCE);
		assertEquals(1, drains.size());
		assertEquals(Integer.valueOf(250), drains.get(0).getBase());
		assertEquals(Integer.valueOf(175), drains.get(0).getLevel());
		assertEquals("Dragon warhammer", drains.get(0).getItem());
		List<TimelineEvent> hits = of(kill, TimelineEvent.HIT);
		double before = hits.get(0).getAccuracy();
		double after = hits.get(2).getAccuracy();
		assertTrue(before + " -> " + after, after > before * 1.1);
	}

	@Test
	public void aWarhammerThatMissesLowersNothing()
	{
		game.loadout = FakeGame.warhammer().build();
		game.special(graardor);
		game.ticks(1);
		game.hit(graardor, 0);
		game.ticks(5);
		assertTrue(of(finish(graardor), TimelineEvent.DEFENCE).isEmpty());
	}

	@Test
	public void theSetupIsTheOneAtTheEndOfTheAttacksTick()
	{
		// Switching and attacking on one tick: the animation came before the whip's combat style
		game.loadout = FakeGame.whip().weaponCategory(null).build();
		game.attack(graardor);
		game.loadout = FakeGame.whip().build();
		game.ticks(1);
		game.hit(graardor, 30);
		game.ticks(3);
		assertEquals("slash / accurate", of(finish(graardor), TimelineEvent.ATTACK).get(0).getStyle());
	}

	@Test
	public void attacksIntoAProtectionPrayerAreWastedNotMissed()
	{
		graardor.overheadArchives = new int[]{SpriteID.HEADICONS_PRAYER};
		graardor.overheadSprites = new short[]{(short) HeadIcon.MELEE.ordinal()};
		whip(graardor, 0);
		graardor.overheadSprites = new short[]{(short) HeadIcon.MAGIC.ordinal()};
		whip(graardor, 0);
		KillRecord kill = finish(graardor);

		assertEquals("Protect from Melee", of(kill, TimelineEvent.ATTACK).get(0).getImmune());
		assertNull(of(kill, TimelineEvent.ATTACK).get(1).getImmune());
	}

	@Test
	public void theWardensAreOneFightFromTheObeliskOn()
	{
		// The Obelisk and the core have no combat level
		FakeGame.Monster obelisk = new FakeGame.Monster(11751, "Obelisk", 1);
		obelisk.combatLevel = 0;
		whip(obelisk, 30);
		game.die(obelisk);
		// Each phase dies, and the next one only comes after a while
		FakeGame.Monster second = new FakeGame.Monster(11754, "Elidinis' Warden", 4);
		whip(second, 25);
		game.die(second);
		FakeGame.Monster downed = new FakeGame.Monster(11758, "Tumeken's Warden", 5);
		whip(downed, 35);
		game.die(downed);
		game.ticks(20);
		assertEquals("not said in the middle of the fight", 0, game.kills.size());
		FakeGame.Monster warden = new FakeGame.Monster(11761, "Elidinis' Warden", 2);
		whip(warden, 40);
		FakeGame.Monster charging = new FakeGame.Monster(11763, "Elidinis' Warden", 2);
		whip(charging, 0);
		// Its death form isn't in the table
		KillRecord kill = finish(new FakeGame.Monster(11765, "Elidinis' Warden", 2));

		assertEquals("Wardens", kill.getBoss());
		assertEquals(130, kill.getDamage());
		List<TimelineEvent> attacks = of(kill, TimelineEvent.ATTACK);
		assertEquals(5, attacks.size());
		assertEquals("invulnerable while charging", attacks.get(4).getImmune());
	}

	@Test
	public void workingOnHetsSealIsNotAnAttack()
	{
		FakeGame.Monster seal = new FakeGame.Monster(11707, "Het's Seal", 3);
		seal.combatLevel = 0;
		game.attack(seal);
		game.ticks(1);
		game.hit(seal, 12);
		game.ticks(3);
		game.say("Challenge complete: Path of Het. Duration: 1:02. Total: 3:04.");
		game.ticks(12);
		assertEquals(1, game.kills.size());
		assertTrue(of(game.kills.get(0), TimelineEvent.ATTACK).isEmpty());
	}

	@Test
	public void hitsOnAShieldAreMarked()
	{
		FakeGame.Monster kephri = new FakeGame.Monster(11719, "Kephri", 4);
		game.attack(kephri);
		game.ticks(1);
		game.splat(kephri, HitsplatID.DAMAGE_ME_CYAN, 22);
		game.ticks(3);
		List<TimelineEvent> hits = of(finish(kephri), TimelineEvent.HIT);
		assertEquals(Boolean.TRUE, hits.get(0).getShield());
	}

	@Test
	public void anAwakenedBossIsScoredWithItsOwnStats()
	{
		FakeGame.Monster vardorvis = new FakeGame.Monster(12223, "Vardorvis", 5);
		game.attack(vardorvis);
		game.ticks(1);
		// More than normal Vardorvis has: only the Awakened one can take this much
		game.hit(vardorvis, 1400);
		game.ticks(3);
		KillRecord kill = finish(vardorvis);
		assertEquals("Awakened", kill.getMode());
		assertNotNull("setup DPS", kill.getSetupDps());
	}

	@Test
	public void theBossBarTellsNormalFromAwakened()
	{
		game.varps.put(VarPlayerID.HPBAR_HUD_NPC, 12223);
		// Still the Awakened kill before, on the first hit; then normal Vardorvis, who healed a lot
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, 1400);
		assertNull(vardorvisTaking(100, 1100).getMode());
		// Awakened, though the damage seen isn't enough to tell
		assertEquals("Awakened", vardorvisTaking(100, 600, 1400).getMode());
	}

	@Test
	public void theTimelineSaysHowManyHitpointsTheBossHas()
	{
		game.varps.put(VarPlayerID.HPBAR_HUD_NPC, 12223);
		game.varbits.put(VarbitID.HPBAR_HUD_HP, 500);
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, 700);
		FakeGame.Monster vardorvis = new FakeGame.Monster(12223, "Vardorvis", 5);
		whipAt(vardorvis, 90);
		whipAt(vardorvis, 80);
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, 1400);
		whipAt(vardorvis, 70);
		// Somebody else's bar
		game.varps.put(VarPlayerID.HPBAR_HUD_NPC, 1);
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, 9000);
		whipAt(vardorvis, 60);
		assertEquals(Arrays.asList(700, null, 1400, null), of(finish(vardorvis), TimelineEvent.HP).stream().limit(4)
			.map(TimelineEvent::getHitpoints).collect(Collectors.toList()));
	}

	/** A kill of Vardorvis with two hits; the bar shows his hitpoints from the second on. */
	private KillRecord vardorvisTaking(int first, int second, int... hitpoints)
	{
		game.kills.clear();
		FakeGame.Monster vardorvis = new FakeGame.Monster(12223, "Vardorvis", 5);
		game.attack(vardorvis);
		game.ticks(1);
		game.hit(vardorvis, first);
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, hitpoints.length > 0 ? hitpoints[0] : 700);
		game.ticks(3);
		game.attack(vardorvis);
		game.ticks(1);
		game.hit(vardorvis, second);
		game.ticks(3);
		return finish(vardorvis);
	}

	/** Three hits on this boss, which has this much left after the last, and then you die on the tick of a fourth. */
	private void dieTo(FakeGame.Monster boss, int hpPercent)
	{
		whip(boss, 30);
		whip(boss, 20);
		boss.hpPercent = hpPercent;
		whip(boss, 25);
		game.attack(boss);
		game.xpFor(Skill.ATTACK, 10);
		game.ticks(1);
		game.attackedBy(boss, 7018);
		game.hitMe(41);
		game.tracker.onLocalPlayerDeath();
	}

	@Test
	public void dyingAloneIsAFailedKill()
	{
		dieTo(graardor, 23);
		// What else the game sends on that tick comes after the death, and belongs to the fight
		game.hit(graardor, 10);
		game.hitMe(7);
		game.ticks(2);
		// The boss goes on hitting where you were, your thrall goes on hitting the boss, and then you come back to life
		game.hitMe(50);
		game.hit(graardor, 3);
		game.tracker.onVarbitChanged(VarbitID.PRAYER_PIETY, 1);
		game.ticks(12);

		assertEquals(1, game.kills.size());
		KillRecord failed = game.kills.get(0);
		assertTrue(failed.isDied());
		assertEquals(Integer.valueOf(23), failed.getBossLeft());
		assertNull(failed.getKillCount());
		assertEquals(85, failed.getDamage());
		int end = of(failed, TimelineEvent.DEATH).get(0).getTick();
		assertEquals(1, of(failed, TimelineEvent.DEATH).size());
		assertEquals(end * 0.6, failed.getDurationSeconds(), 0.01);
		assertEquals(end, failed.getTimeline().stream().mapToInt(TimelineEvent::getTick).max().getAsInt());
		assertEquals(Arrays.asList(41, 7), of(failed, TimelineEvent.TAKEN).stream().map(TimelineEvent::getAmount).collect(Collectors.toList()));
		assertEquals("General Graardor", of(failed, TimelineEvent.TAKEN).get(0).getSource());
		// The last one still belongs to its attack
		assertEquals(4, of(failed, TimelineEvent.ATTACK).size());
		assertEquals(Arrays.asList(Arrays.asList(30), Arrays.asList(20), Arrays.asList(25), Arrays.asList(10)), hits(failed, true));
	}

	@Test
	public void theNextTryIsAFightOfItsOwn()
	{
		dieTo(graardor, 40);
		game.ticks(6);
		// The one that waits for you in a new instance
		graardor = new FakeGame.Monster(2215, "General Graardor", 9);
		whip(graardor, 30);
		game.die(graardor);
		game.ticks(12);
		assertEquals(Arrays.asList(true, false), game.kills.stream().map(KillRecord::isDied).collect(Collectors.toList()));
		assertEquals(30, game.kills.get(1).getDamage());
	}

	@Test
	public void aKillTheGameCountsIsNoFailedOne()
	{
		dieTo(graardor, 1);
		game.ticks(2);
		game.say("Your General Graardor kill count is: 12.");
		game.ticks(12);
		assertEquals(1, game.kills.size());
		assertEquals(false, game.kills.get(0).isDied());
		assertNull(game.kills.get(0).getBossLeft());
		assertEquals(Integer.valueOf(12), game.kills.get(0).getKillCount());
	}

	@Test
	public void aKillCountTheGameSendsAsSpamCounts()
	{
		whip(graardor, 200);
		game.die(graardor);
		game.say(ChatMessageType.SPAM, "Your General Graardor kill count is: 12.");
		game.ticks(12);
		assertEquals(Integer.valueOf(12), game.kills.get(0).getKillCount());
	}

	private List<String> started()
	{
		return game.started.stream().map(LiveFight::getName).collect(Collectors.toList());
	}

	@Test
	public void theStartOfAFightIsToldOnce()
	{
		whip(graardor, 30);
		whip(graardor, 30);
		assertEquals(Collections.singletonList("General Graardor"), started());
		game.die(graardor);
		game.ticks(12);
		KillRecord kill = game.kills.get(0);
		assertSame(game.started.get(0), kill.getLive());
		// What it was at the start, for every combat skill
		assertEquals(Arrays.asList("Attack", "Defence", "Hitpoints", "Magic", "Prayer", "Ranged", "Strength"), new ArrayList<>(kill.getExperience().keySet()));
	}

	@Test
	public void theWebsiteOnlyHearsOfBossesItKnows()
	{
		whip(new FakeGame.Monster(1, "Some New Boss", 3), 50);
		assertTrue(started().isEmpty());
	}

	@Test
	public void aRaidIsToldOfAndNotItsBosses()
	{
		whip(new FakeGame.Monster(11789, "Akkha", 3), 40);
		assertEquals(Collections.singletonList("Tombs of Amascut"), started());
	}

	@Test
	public void aFailedKillOfAnAwakenedBossIsKnownWithoutItsBar()
	{
		// 75 of the damage was a twentieth of it: far more than the normal one has
		FakeGame.Monster vardorvis = new FakeGame.Monster(12223, "Vardorvis", 5);
		dieTo(vardorvis, 95);
		game.ticks(12);
		assertEquals("Awakened", game.kills.get(0).getMode());
		game.kills.clear();
		dieTo(new FakeGame.Monster(12223, "Vardorvis", 6), 88);
		game.ticks(12);
		assertNull(game.kills.get(0).getMode());
	}

	@Test
	public void someDeathsAreNotKept()
	{
		// In a raid, which only counts as a full run
		dieTo(new FakeGame.Monster(11789, "Akkha", 3), 50);
		// In the Wilderness, where another player may have done it
		dieTo(new FakeGame.Monster(6609, "Callisto", 8), 50);
		// An ordinary monster
		dieTo(new FakeGame.Monster(2216, "Sergeant Strongstack", 8), 50);
		// Right after your first hit
		game.attack(graardor);
		game.ticks(1);
		game.hit(graardor, 30);
		game.tracker.onLocalPlayerDeath();
		// With somebody else on the boss, the fight goes on without you
		game.ticks(30);
		graardor = new FakeGame.Monster(2215, "General Graardor", 9);
		whip(graardor, 30);
		game.splat(graardor, HitsplatID.DAMAGE_OTHER, 20);
		dieTo(graardor, 50);
		game.ticks(150);
		assertTrue(game.kills.toString(), game.kills.isEmpty());
	}

	@Test
	public void failedKillsDontPushOutYourKills()
	{
		KillHistory history = new KillHistory(null, new Gson());
		for (int i = 0; i < 9; i++)
		{
			KillRecord record = new KillRecord();
			record.setId(String.valueOf(i));
			record.setDied(i % 3 > 0);
			List<String> dropped = history.add(record, 2);
			assertEquals(i == 4 ? Arrays.asList("1") : i == 5 ? Arrays.asList("2") : i == 6 ? Arrays.asList("0") : i == 7 ? Arrays.asList("4")
				: i == 8 ? Arrays.asList("5") : Collections.emptyList(), dropped);
		}
		assertEquals(Arrays.asList("8", "7", "6", "3"), history.snapshot().stream().map(KillRecord::getId).collect(Collectors.toList()));
	}

	@Test
	public void otherPlayersOnAnotherBossDontEndYourFight()
	{
		FakeGame.Monster rex = new FakeGame.Monster(2267, "Dagannoth Rex", 1);
		FakeGame.Monster prime = new FakeGame.Monster(2266, "Dagannoth Prime", 2);
		whip(rex, 100);
		// You run around for a while; someone else keeps hitting the boss next to yours
		for (int i = 0; i < 10; i++)
		{
			game.splat(prime, HitsplatID.DAMAGE_OTHER, 20);
			game.ticks(4);
		}
		whip(rex, 155);
		KillRecord kill = finish(rex);
		assertEquals("Dagannoth Rex", kill.getBoss());
		assertEquals(255, kill.getDamage());
	}

	@Test
	public void yourFirstHitCountsWhenOthersWereFightingAnotherBoss()
	{
		FakeGame.Monster prime = new FakeGame.Monster(2266, "Dagannoth Prime", 2);
		game.splat(prime, HitsplatID.DAMAGE_OTHER, 20);
		game.ticks(1);
		FakeGame.Monster rex = new FakeGame.Monster(2267, "Dagannoth Rex", 1);
		whip(rex, 100);
		assertEquals(100, finish(rex).getDamage());
	}

	@Test
	public void aTeamsHitsBeforeYoursAreInTheFight()
	{
		game.splat(graardor, HitsplatID.DAMAGE_OTHER, 40);
		game.ticks(5);
		whip(graardor, 30);
		KillRecord kill = finish(graardor);
		assertEquals(40, kill.getOthersDamage());
		assertEquals(30, kill.getDamage());
	}

	/** What the boss's hitpoints were at the start of the fight. */
	private static Integer firstHp(KillRecord kill)
	{
		return of(kill, TimelineEvent.HP).get(0).getPercent();
	}

	/** Your team brings a boss down while you're on something else. */
	private void teamHits(FakeGame.Monster boss, int hpPercent)
	{
		boss.hpPercent = hpPercent;
		game.splat(boss, HitsplatID.DAMAGE_OTHER, 40);
	}

	@Test
	public void leavingARaidBossForAnAddKeepsItsFight()
	{
		FakeGame.Monster guardian = new FakeGame.Monster(16659, "Archive Guardian", 1);
		FakeGame.Monster inert = inertGuardian();
		game.special(guardian);
		game.ticks(2);
		game.hit(guardian, 0, 4);
		game.ticks(4);
		for (int hp = 90; hp >= 60; hp -= 6)
		{
			teamHits(guardian, hp);
			whip(inert, 20);
		}
		teamHits(guardian, 56);
		whip(guardian, 30);

		KillRecord kill = finish(guardian);
		assertEquals("Archive Guardian", kill.getBoss());
		assertEquals(Integer.valueOf(100), firstHp(kill));
		assertEquals(34, kill.getDamage());
		assertEquals(7 * 40, kill.getOthersDamage());
		List<TimelineEvent> attacks = of(kill, TimelineEvent.ATTACK);
		assertEquals(2, attacks.size());
		assertEquals(Boolean.TRUE, attacks.get(0).getSpecial());

		// The time on the add is in the timeline, apart from the fight's own attacks and damage
		List<TimelineEvent> onAdd = of(kill, TimelineEvent.ADD_ATTACK);
		assertEquals(6, onAdd.size());
		assertEquals("Inert Guardian", onAdd.get(0).getName());
		assertEquals("Abyssal whip", onAdd.get(0).getItem());
		assertEquals(Integer.valueOf(4), onAdd.get(0).getSpeed());
		assertEquals(Integer.valueOf(inert.index), onAdd.get(0).getIndex());
		assertEquals(4, onAdd.get(1).getTick() - onAdd.get(0).getTick());
		List<TimelineEvent> addHits = of(kill, TimelineEvent.ADD_HIT);
		assertEquals(6, addHits.size());
		assertEquals(Collections.singletonList(20), addHits.get(0).getHits());
		assertEquals(onAdd.get(0).getTick() + 1, addHits.get(0).getTick());
	}

	/** It has no combat level, though you do attack it. */
	private static FakeGame.Monster inertGuardian()
	{
		FakeGame.Monster inert = new FakeGame.Monster(16662, "Inert Guardian", 2);
		inert.combatLevel = 0;
		return inert;
	}

	@Test
	public void anAttackOnAnAddThatAlsoHitsTheBossIsOneOnTheBoss()
	{
		whip(graardor, 30);
		FakeGame.Monster add = new FakeGame.Monster(2216, "Sergeant Strongstack", 8);
		game.loadout = FakeGame.whip().weaponName("Red chinchompa").attackSpeed(3).build();
		game.attack(add);
		game.ticks(2);
		// The add's hitsplat comes first
		game.hit(add, 11);
		game.hit(graardor, 12);
		game.ticks(5);
		// And one that only reaches the add
		game.attack(add);
		game.ticks(2);
		game.hit(add, 13);
		game.ticks(5);

		KillRecord kill = finish(graardor);
		assertEquals(42, kill.getDamage());
		assertEquals(2, of(kill, TimelineEvent.ATTACK).size());
		assertEquals(1, of(kill, TimelineEvent.ADD_ATTACK).size());
		assertEquals(2, of(kill, TimelineEvent.ADD_HIT).size());
	}

	@Test
	public void venatorBowShotsBouncingBetweenXarthAndHisCorpsesAreAllKept()
	{
		FakeGame.Monster xarth = new FakeGame.Monster(16686, "Xarth", 1);
		FakeGame.Monster corpse = new FakeGame.Monster(16687, "Corpse", 2);
		FakeGame.Monster other = new FakeGame.Monster(16687, "Corpse", 3);
		whip(xarth, 30);
		game.loadout = FakeGame.whip().weaponName("Echo venator bow").attackSpeed(4).build();
		// Aimed at a corpse, then off to Xarth and the other corpse, a tick apart
		game.attack(corpse);
		game.ticks(2);
		game.hit(corpse, 31);
		game.ticks(1);
		game.hit(xarth, 21);
		game.ticks(1);
		game.hit(other, 19);
		// The next one never reaches Xarth
		game.attack(corpse);
		game.ticks(2);
		game.hit(corpse, 30);
		game.ticks(1);
		game.hit(other, 18);
		game.ticks(5);
		// Aimed at Xarth, and off to a corpse
		game.attack(xarth);
		game.ticks(2);
		game.hit(xarth, 25);
		game.ticks(1);
		game.hit(other, 17);
		game.ticks(5);

		KillRecord kill = finish(xarth);
		assertEquals("only what he took is damage on him", 76, kill.getDamage());
		assertEquals(3, of(kill, TimelineEvent.ATTACK).size());
		assertEquals(1, of(kill, TimelineEvent.ADD_ATTACK).size());
		List<TimelineEvent> onCorpses = of(kill, TimelineEvent.ADD_HIT);
		assertEquals(5, onCorpses.size());
		assertEquals(31 + 19 + 30 + 18 + 17, onCorpses.stream().flatMap(e -> e.getHits().stream()).mapToInt(Integer::intValue).sum());
		assertTrue(onCorpses.stream().allMatch(e -> "Corpse".equals(e.getName())));
	}

	@Test
	public void venatorBowShotsOnMoiasBindersAreKeptWhileSheIsGone()
	{
		FakeGame.Monster moia = new FakeGame.Monster(16667, "Moia", 1);
		FakeGame.Monster binder = new FakeGame.Monster(16670, "Undead binder", 2);
		FakeGame.Monster other = new FakeGame.Monster(16670, "Undead binder", 3);
		whip(moia, 25);
		game.loadout = FakeGame.whip().weaponName("Echo venator bow").attackSpeed(4).build();
		venator(binder, 40, other, 30);
		// Between two phases she isn't there at all
		game.tracker.onNpcDespawned(moia.npc);
		venator(binder, 41, other, 31);
		venator(other, 42, binder, 32);
		venator(moia, 20, binder, 33);

		KillRecord kill = finish(moia);
		assertEquals(45, kill.getDamage());
		assertEquals(2, of(kill, TimelineEvent.ATTACK).size());
		assertEquals(3, of(kill, TimelineEvent.ADD_ATTACK).size());
		assertEquals(40 + 30 + 41 + 31 + 42 + 32 + 33, onAdds(kill));
	}

	@Test
	public void aThrallHittingTheBossDoesNotTakeAShotAtAnAdd()
	{
		FakeGame.Monster moia = new FakeGame.Monster(16667, "Moia", 1);
		FakeGame.Monster binder = new FakeGame.Monster(16670, "Undead binder", 2);
		FakeGame.Monster other = new FakeGame.Monster(16670, "Undead binder", 3);
		game.varbits.put(VarbitID.ARCEUUS_RESURRECTION_ACTIVE, 1);
		whip(moia, 25);
		game.loadout = FakeGame.whip().weaponName("Echo venator bow").attackSpeed(4)
			.weaponCategory(WeaponCategory.BOW).styleIndex(1).build();
		for (int thrall : new int[]{1, 0, 3})
		{
			game.attack(binder);
			game.xpFor(Skill.RANGED, 61 + 30);
			game.ticks(2);
			game.hit(moia, thrall);
			game.hit(binder, 61);
			game.ticks(1);
			game.hit(other, 30);
			game.ticks(3);
		}
		// This one does get to her, for as little as a thrall would hit
		game.attack(binder);
		game.xpFor(Skill.RANGED, 50);
		// She gives 12.5% more XP than her binders
		game.gain(Skill.RANGED, 13);
		game.gain(Skill.HITPOINTS, 4);
		game.ticks(2);
		game.hit(binder, 50);
		game.ticks(1);
		game.hit(moia, 3);
		game.ticks(5);

		KillRecord kill = finish(moia);
		assertEquals(Arrays.asList(Arrays.asList(25), Arrays.asList(3)), hits(kill, true));
		assertEquals(Arrays.asList(Arrays.asList(1), Arrays.asList(0), Arrays.asList(3)), hits(kill, false));
		assertEquals(3, of(kill, TimelineEvent.ADD_ATTACK).size());
		assertEquals(3 * 91 + 50, onAdds(kill));
	}

	/** A venator bow's arrow and where it goes next, a tick later. */
	private void venator(FakeGame.Monster target, int damage, FakeGame.Monster next, int nextDamage)
	{
		game.attack(target);
		game.ticks(2);
		game.hit(target, damage);
		game.ticks(1);
		game.hit(next, nextDamage);
		game.ticks(3);
	}

	private static int onAdds(KillRecord kill)
	{
		return of(kill, TimelineEvent.ADD_HIT).stream().flatMap(e -> e.getHits().stream()).mapToInt(Integer::intValue).sum();
	}

	@Test
	public void touchingSomethingThatIsntAnAddHidesNoAttack()
	{
		whip(graardor, 30);
		FakeGame.Monster lever = new FakeGame.Monster(1, "Lever", 9);
		lever.combatLevel = 0;
		game.attack(lever);
		game.ticks(1);
		whip(graardor, 25);
		KillRecord kill = finish(graardor);
		assertEquals(2, of(kill, TimelineEvent.ATTACK).size());
		assertTrue(of(kill, TimelineEvent.ADD_ATTACK).isEmpty());
		assertTrue(hits(kill, false).isEmpty());
	}

	@Test
	public void aRaidBossFightStartsWithYourTeamWhileYoureOnAnAdd()
	{
		FakeGame.Monster guardian = new FakeGame.Monster(16659, "Archive Guardian", 1);
		FakeGame.Monster inert = inertGuardian();
		whip(inert, 20);
		teamHits(guardian, 97);
		whip(inert, 20);
		teamHits(guardian, 56);
		whip(guardian, 30);

		KillRecord kill = finish(guardian);
		assertEquals(Integer.valueOf(97), firstHp(kill));
		assertEquals(30, kill.getDamage());
		assertEquals(80, kill.getOthersDamage());
	}

	@Test
	public void moiaStaysOneFightWhenSheIsGoneBetweenPhases()
	{
		// A shot that hits several monsters lands on a binder just before it lands on her
		FakeGame.Monster moia = new FakeGame.Monster(16667, "Moia", 1);
		FakeGame.Monster binder = new FakeGame.Monster(16670, "Undead binder", 2);
		binder.combatLevel = 0;
		whip(moia, 25);
		game.ticks(20);
		game.tracker.onNpcDespawned(moia.npc);
		game.hit(binder, 30);
		game.hit(moia, 12);
		game.ticks(3);
		whip(moia, 30);
		assertEquals(67, finish(moia).getDamage());
	}

	@Test
	public void theHitpointsOcellusHasLeftArentYourDamage()
	{
		FakeGame.Monster ocellus = new FakeGame.Monster(16674, "Ocellus", 1);
		whip(ocellus, 25);
		game.splat(ocellus, HitsplatID.DAMAGE_MAX_ME_CYAN, 7610);
		game.ticks(2);
		whip(ocellus, 30);
		KillRecord kill = finish(ocellus);
		assertEquals(55, kill.getDamage());
		assertTrue(of(kill, TimelineEvent.HIT).stream().noneMatch(e -> e.getHits().contains(7610)));
	}

	@Test
	public void setupDpsNeedsHalfOfTheAttacks()
	{
		assertNull(fightWith(3, 1).getSetupDps());
		assertNotNull(fightWith(2, 2).getSetupDps());
	}

	/** Attacks with a weapon the calculator doesn't know, then with one it does. */
	private KillRecord fightWith(int unknown, int known)
	{
		game.kills.clear();
		FakeGame.Monster boss = new FakeGame.Monster(2215, "General Graardor", 7);
		game.loadout = FakeGame.whip().weaponName("Abyssal bludgeon").build();
		for (int i = 0; i < unknown; i++)
		{
			whip(boss, 20);
		}
		game.loadout = FakeGame.whip().build();
		for (int i = 0; i < known; i++)
		{
			whip(boss, 20);
		}
		return finish(boss);
	}

	private static List<Integer> attackTicks(KillRecord kill)
	{
		return of(kill, TimelineEvent.ATTACK).stream().map(TimelineEvent::getTick).collect(Collectors.toList());
	}

	@Test
	public void attacksFasterThanTheWeaponsSpeedAreKept()
	{
		// Dodging Ocellus' void chain lets you attack again after 2 ticks
		FakeGame.Monster ocellus = new FakeGame.Monster(16677, "Ocellus", 1);
		whip(ocellus, 30);
		for (int damage : new int[]{10, 0, 12, 40})
		{
			game.attack(ocellus);
			if (damage > 0)
			{
				game.xpFor(Skill.ATTACK, damage);
			}
			game.ticks(1);
			game.hit(ocellus, damage);
			game.ticks(1);
		}
		game.ticks(2);
		whip(ocellus, 20);
		KillRecord kill = finish(ocellus);

		assertEquals(Arrays.asList(-1, 3, 5, 7, 9, 13), attackTicks(kill));
		assertTrue(hits(kill, false).isEmpty());
		// Those that were followed too soon also did less damage: the calculator can't tell what they should do
		List<Boolean> known = of(kill, TimelineEvent.HIT).stream().map(e -> e.getMaxHit() != null).collect(Collectors.toList());
		assertEquals(Arrays.asList(true, false, false, false, true, true), known);
	}

	@Test
	public void aFlinchIsNoAttackAndHidesNone()
	{
		whip(graardor, 30);
		// A flinch while the whip isn't ready, and a thrall's hit that could have been its
		game.attack(graardor);
		game.xpFor(Skill.ATTACK, 25);
		game.ticks(1);
		game.hit(graardor, 25);
		game.flinch(graardor);
		game.ticks(1);
		game.hit(graardor, 3);
		game.ticks(2);
		// One just before the next attack
		game.flinch(graardor);
		game.ticks(2);
		whip(graardor, 20);
		KillRecord kill = finish(graardor);

		assertEquals(Arrays.asList(-1, 3, 9), attackTicks(kill));
		assertEquals(Arrays.asList(Arrays.asList(30), Arrays.asList(25), Arrays.asList(20)), hits(kill, true));
		assertEquals(Arrays.asList(Arrays.asList(3)), hits(kill, false));
	}

	@Test
	public void damageRightAfterAFlinchIsSomethingElses()
	{
		// Food delays the next attack, so a flinch no longer comes too soon to be one
		whip(graardor, 30);
		whip(graardor, 25);
		game.ticks(2);
		game.flinch(graardor, 9999);
		game.ticks(1);
		// Recoil
		game.hit(graardor, 1);
		game.ticks(1);
		whip(graardor, 20);
		KillRecord kill = finish(graardor);

		assertEquals(3, attackTicks(kill).size());
		assertEquals(Arrays.asList(Arrays.asList(30), Arrays.asList(25), Arrays.asList(20)), hits(kill, true));
		assertEquals(Arrays.asList(Arrays.asList(1)), hits(kill, false));
	}

	@Test
	public void whatVorkathTakesDuringHisSpecialsSaysNothingAboutLuck()
	{
		FakeGame.Monster vorkath = new FakeGame.Monster(8061, "Vorkath", 5);
		whip(vorkath, 20);
		for (int special : new int[]{SpotanimID.VORKATH_ACID_TRAVEL, SpotanimID.VORKATH_AREA_SMALL_TRAVEL, SpotanimID.DRAGON_RANGED_ICE_ATTACK})
		{
			game.tracker.onProjectile(game.projectile(vorkath, special));
			whip(vorkath, 10);
			game.ticks(15);
			whip(vorkath, 20);
		}
		List<Boolean> modelled = of(finish(vorkath), TimelineEvent.HIT).stream().map(e -> e.getMaxHit() != null).collect(Collectors.toList());
		assertEquals(Arrays.asList(true, false, true, false, true, false, true), modelled);
	}

	private static Loadout.LoadoutBuilder crossbows()
	{
		return FakeGame.whip().weaponCategory(WeaponCategory.CROSSBOW).styleIndex(1).weaponName("Ascension crossbows").attackSpeed(2)
			.rangedBonus(180).rangedStrengthBonus(60).ammoRangedStrengthBonus(58)
			.gear(Arrays.asList("ascensioncrossbows", "diamondascensionbolts(e)"));
	}

	@Test
	public void anAttackThatNeverLandsDoesNotTakeTheNextOnesHit()
	{
		game.loadout = crossbows().build();
		int[] damage = {20, 18, 22, -1, 24, 25, 8, 13};
		for (int i = 0; i < damage.length + 1; i++)
		{
			// Each lands 2 ticks later; the one with -1 never does, as the boss changes form
			if (i > 0 && damage[i - 1] >= 0)
			{
				game.hit(graardor, damage[i - 1]);
			}
			if (i < damage.length)
			{
				game.attack(graardor);
				if (damage[i] > 0)
				{
					game.xpFor(Skill.RANGED, damage[i]);
				}
			}
			game.ticks(2);
		}
		KillRecord kill = finish(graardor);
		assertEquals(Arrays.asList(-2, 0, 2, 6, 8, 10, 12), attackTicks(kill));
		assertNotNull("enchanted bolts are in the calculator", kill.getSetupDps());
	}

	private static List<String> health(KillRecord kill)
	{
		return of(kill, TimelineEvent.HP).stream().map(e -> e.getIndex() + ":" + e.getPercent()).collect(Collectors.toList());
	}

	private void whipAt(FakeGame.Monster monster, int hpPercent)
	{
		monster.hpPercent = hpPercent;
		whip(monster, 20);
	}

	@Test
	public void everyMonsterHasItsOwnHealth()
	{
		FakeGame.Monster bork = new FakeGame.Monster(16640, "Bork", 1), smorks = new FakeGame.Monster(16641, "The Smorks", 2);
		whipAt(bork, 90);
		whipAt(smorks, 70);
		whipAt(bork, 90);
		// The game doesn't show its bar at that moment: that isn't full health
		whipAt(smorks, -1);
		whipAt(smorks, 60);
		whipAt(bork, 0);
		assertEquals(Arrays.asList("1:90", "2:70", "2:60", "1:0"), health(finish(bork)));
	}

	@Test
	public void anotherBarThanItsHealthIsNotItsHealth()
	{
		FakeGame.Monster moia = new FakeGame.Monster(16667, "Moia", 1);
		whipAt(moia, 34);
		// The time until she explodes shows as an empty bar
		whipAt(moia, 0);
		whipAt(moia, 0);
		// The bar on top of the screen has her health
		game.varps.put(VarPlayerID.HPBAR_HUD_NPC, 16667);
		game.varbits.put(VarbitID.HPBAR_HUD_BASEHP, 2000);
		game.varbits.put(VarbitID.HPBAR_HUD_HP, 500);
		whipAt(moia, 0);
		game.varbits.put(VarbitID.HPBAR_HUD_HP, 0);
		whipAt(moia, 0);
		assertEquals(Arrays.asList("1:34", "1:25", "1:0"), health(finish(moia)));
	}

	@Test
	public void aShieldThatBreaksIsEmptyBeforeItIsFullAgain()
	{
		FakeGame.Monster flying = new FakeGame.Monster(16659, "Archive Guardian", 1);
		whipAt(flying, 10);
		whipAt(flying, 0);
		whipAt(flying, 95);
		assertEquals(Arrays.asList("1:10", "1:0", "1:95", "1:0"), healthAfterDeath(flying));
	}

	private List<String> healthAfterDeath(FakeGame.Monster monster)
	{
		whipAt(monster, 0);
		return health(finish(monster));
	}

	@Test
	public void ocellusGetsHisDefenceBackInEveryPhase()
	{
		// The same NPC, back for his third phase
		FakeGame.Monster first = new FakeGame.Monster(16674, "Ocellus", 1), third = new FakeGame.Monster(16677, "Ocellus", 1);
		game.loadout = FakeGame.warhammer().build();
		for (FakeGame.Monster ocellus : new FakeGame.Monster[]{first, third})
		{
			game.special(ocellus);
			game.xpFor(Skill.ATTACK, 40);
			game.ticks(1);
			game.hit(ocellus, 40);
			game.ticks(6);
		}
		List<TimelineEvent> drains = of(finish(third), TimelineEvent.DEFENCE);
		assertEquals(Arrays.asList(215, 250), drains.stream().map(TimelineEvent::getBase).collect(Collectors.toList()));
		assertEquals(Arrays.asList(151, 175), drains.stream().map(TimelineEvent::getLevel).collect(Collectors.toList()));
	}

	@Test
	public void ocellusIsEasierToHitOnceHeSaysEnd()
	{
		FakeGame.Monster ocellus = new FakeGame.Monster(16677, "Ocellus", 1);
		game.loadout = crossbows().build();
		shoot(ocellus);
		game.tracker.onOverheadText(ocellus.npc, "Obliteration...");
		shoot(ocellus);
		game.tracker.onOverheadText(ocellus.npc, "End...");
		shoot(ocellus);
		List<Double> accuracy = of(finish(ocellus), TimelineEvent.HIT).stream().map(TimelineEvent::getAccuracy).collect(Collectors.toList());
		assertEquals(accuracy.get(0), accuracy.get(1));
		assertTrue(accuracy.toString(), accuracy.get(2) > 1.5 * accuracy.get(1));
	}

	private void shoot(FakeGame.Monster monster)
	{
		game.attack(monster);
		game.xpFor(Skill.RANGED, 20);
		game.ticks(2);
		game.hit(monster, 20);
		game.ticks(2);
	}

	@Test
	public void theGuardiansDefenceFollowsWhatItLostOnTheGround()
	{
		FakeGame.Monster flying = new FakeGame.Monster(16659, "Archive Guardian", 1), grounded = new FakeGame.Monster(16660, "Archive Guardian", 1);
		game.loadout = crossbows().build();
		// Its shield's health says nothing, and on the ground its defence stays what it was
		for (FakeGame.Monster form : new FakeGame.Monster[]{flying, grounded})
		{
			form.hpPercent = 80;
			shoot(form);
			form.hpPercent = 40;
			shoot(form);
		}
		flying.hpPercent = 80;
		shoot(flying);
		List<Double> accuracy = of(finish(flying), TimelineEvent.HIT).stream().map(TimelineEvent::getAccuracy).collect(Collectors.toList());
		assertEquals(accuracy.get(0), accuracy.get(1));
		assertEquals(accuracy.get(2), accuracy.get(3));
		assertTrue(accuracy.toString(), accuracy.get(4) > 1.2 * accuracy.get(0));
	}

	@Test
	public void borksArmourGrowsAsTheSmorksLoseHealth()
	{
		FakeGame.Monster bork = new FakeGame.Monster(16640, "Bork", 1), smorks = new FakeGame.Monster(16641, "The Smorks", 2);
		whip(bork, 20);
		whipAt(smorks, 45);
		whip(bork, 20);
		whipAt(smorks, 5);
		whip(bork, 20);
		game.attackedBy(bork, AnimationID.NPC_BORK_STUN01);
		whip(bork, 20);
		List<Integer> most = of(finish(bork), TimelineEvent.HIT).stream().filter(e -> e.getIndex() == 1).map(TimelineEvent::getMaxHit)
			.collect(Collectors.toList());
		assertEquals(Integer.valueOf(most.get(0) - 4), most.get(1));
		assertEquals(Integer.valueOf(most.get(0) - 6), most.get(2));
		assertNull("stunned, he has none", most.get(3));
	}

	/** A room of 5 by 4 tiles around you, closed off by blocked tiles. */
	private void buildRoom()
	{
		game.collision = new int[104][104];
		for (int[] column : game.collision)
		{
			Arrays.fill(column, CollisionDataFlag.BLOCK_MOVEMENT_FLOOR);
		}
		for (int x = 48; x < 53; x++)
		{
			Arrays.fill(game.collision[x], 49, 53, 0);
		}
	}

	@Test
	public void theRoomIsReadOnceAndAgainWhenItChanges()
	{
		buildRoom();
		// A pillar, a wall between two tiles, and floor that nobody can get to
		game.collision[51][51] = CollisionDataFlag.BLOCK_MOVEMENT_OBJECT;
		game.collision[49][50] = CollisionDataFlag.BLOCK_MOVEMENT_EAST;
		game.collision[50][50] = CollisionDataFlag.BLOCK_MOVEMENT_WEST;
		game.collision[48][52] = CollisionDataFlag.BLOCK_MOVEMENT_NORTH;
		game.collision[60][60] = 0;
		whip(graardor, 20);
		game.ticks(5);
		game.tracker.onSceneChanged();
		game.ticks(5);
		// The corner falls away
		game.collision[52][49] = CollisionDataFlag.BLOCK_MOVEMENT_FLOOR;
		game.ticks(2);
		game.tracker.onSceneChanged();
		game.ticks(2);
		whip(graardor, 20);

		List<TimelineEvent> rooms = of(finish(graardor), TimelineEvent.ARENA);
		assertEquals(2, rooms.size());
		TimelineEvent room = rooms.get(0);
		assertEquals(Arrays.asList(3198, 3198, 0, 5), Arrays.asList(room.getX(), room.getY(), room.getPlane(), room.getWidth()));
		assertEquals("11111" + "15111" + "11101" + "11111", room.getFloor());
		assertEquals("11110" + "15111" + "11101" + "11111", rooms.get(1).getFloor());
		assertTrue(rooms.get(1).getTick() > room.getTick());
	}

	@Test
	public void openGroundIsOnlyReadNearYou()
	{
		game.collision = new int[104][104];
		whip(graardor, 20);
		TimelineEvent room = of(finish(graardor), TimelineEvent.ARENA).get(0);
		assertEquals(65, room.getWidth().intValue());
		assertEquals(65 * 65, room.getFloor().length());
	}

	@Test
	public void aFightIsOverSoonAfterTheLastHitOrWhenTheBossIsGone()
	{
		assertFalse(game.tracker.isInCombat());
		// Something on the way to the boss
		FakeGame.Monster boar = new FakeGame.Monster(12301, "Strangled Boar", 3);
		game.hit(boar, 1);
		game.ticks(10);
		assertTrue(game.tracker.isInCombat());
		game.tracker.onNpcSpawned(graardor.npc);
		game.ticks(10);
		assertFalse("The boss is there, but you haven't started on him", game.tracker.isInCombat());

		whip(graardor, 20);
		game.ticks(60);
		assertTrue("Running around for a while", game.tracker.isInCombat());
		game.tracker.onNpcDespawned(graardor.npc);
		assertFalse("You left", game.tracker.isInCombat());
	}

	@Test
	public void theRoomIsNotRecordedInTheWilderness()
	{
		buildRoom();
		FakeGame.Monster callisto = new FakeGame.Monster(6609, "Callisto", 8);
		whip(callisto, 20);
		KillRecord kill = finish(callisto);
		assertTrue(of(kill, TimelineEvent.ARENA).isEmpty() && of(kill, TimelineEvent.POSITION).isEmpty());
	}

	@Test
	public void timeTheBossCantBeAttackedIsNoted()
	{
		game.tracker.onNpcSpawned(graardor.npc);
		whip(graardor, 20);
		String[] attackable = graardor.actions;
		graardor.actions = new String[]{null, null};
		game.ticks(10);
		graardor.actions = attackable;
		game.ticks(3);
		// Out of the scene and back as another monster
		game.tracker.onNpcDespawned(graardor.npc);
		game.ticks(5);
		FakeGame.Monster back = new FakeGame.Monster(graardor.id, graardor.name, 77);
		game.tracker.onNpcSpawned(back.npc);
		game.ticks(2);
		whip(back, 20);
		List<TimelineEvent> away = of(finish(back), TimelineEvent.AWAY);
		assertEquals(4, away.size());
		assertEquals(10, away.get(1).getTick() - away.get(0).getTick());
		assertEquals(3, away.get(2).getTick() - away.get(1).getTick());
		assertEquals(5, away.get(3).getTick() - away.get(2).getTick());
		assertTrue(away.get(0).getOn() && !away.get(1).getOn() && away.get(2).getOn() && !away.get(3).getOn());
	}

	@Test
	public void aBossWithoutAnAttackOptionIsntAway()
	{
		graardor.actions = new String[]{"Mine"};
		whip(graardor, 20);
		game.ticks(5);
		whip(graardor, 20);
		assertTrue(of(finish(graardor), TimelineEvent.AWAY).isEmpty());
	}

	@Test
	public void aRaidBossOutOfSightKeepsItsFightWhileYoureOnAnAdd()
	{
		FakeGame.Monster guardian = new FakeGame.Monster(16659, "Archive Guardian", 1);
		FakeGame.Monster inert = inertGuardian();
		whip(guardian, 25);
		game.tracker.onNpcDespawned(guardian.npc);
		for (int i = 0; i < 6; i++)
		{
			whip(inert, 20);
		}
		whip(guardian, 30);
		assertEquals(55, finish(guardian).getDamage());
	}

	@Test
	public void otherPlayersOnABossDontEndYourFightWithSomethingElseOutsideRaids()
	{
		// It could be a boss the table doesn't know yet
		FakeGame.Monster unknown = new FakeGame.Monster(1, "Some New Boss", 3);
		whip(unknown, 50);
		game.splat(graardor, HitsplatID.DAMAGE_OTHER, 40);
		whip(unknown, 50);
		game.die(unknown);
		game.say("Your Some New Boss kill count is: 1.");
		game.ticks(12);
		assertEquals(1, game.kills.size());
		assertEquals(100, game.kills.get(0).getDamage());
	}

	@Test
	public void aHitAfterTheKillCountIsNotAnotherKill()
	{
		whip(graardor, 200);
		game.say("Your General Graardor kill count is: 12.");
		game.ticks(1);
		game.hit(graardor, 3);
		game.ticks(3);
		// Recorded by now, but the body is still there
		assertEquals(1, game.kills.size());
		game.hit(graardor, 3);
		game.ticks(2);
		KillRecord kill = finish(graardor);
		assertEquals(Integer.valueOf(12), kill.getKillCount());
		assertEquals(200, kill.getDamage());
	}

	@Test
	public void aThrallHittingSomethingElseDoesNotTakeYourAttack()
	{
		FakeGame.Monster add = new FakeGame.Monster(2216, "Sergeant Strongstack", 8);
		whip(graardor, 20);
		game.attack(graardor);
		game.xpFor(Skill.ATTACK, 25);
		game.ticks(1);
		game.hit(add, 2);
		game.hit(graardor, 25);
		game.ticks(3);
		assertEquals(Arrays.asList(Arrays.asList(20), Arrays.asList(25)), hits(finish(graardor), true));
	}

	@Test
	public void theFirstSpecialAfterTurningThePluginOnIsASpecial()
	{
		game.varps.put(VarPlayerID.SA_ENERGY, 1000);
		game.ticks(1);
		game.attack(graardor);
		game.tracker.onSpecialEnergyChanged(500);
		game.ticks(1);
		game.hit(graardor, 30);
		game.ticks(3);
		assertEquals(Boolean.TRUE, of(finish(graardor), TimelineEvent.ATTACK).get(0).getSpecial());
	}

	@Test
	public void loggingOutRightAfterAKillKeepsIt()
	{
		whip(graardor, 200);
		game.die(graardor);
		game.logout();
		assertEquals(1, game.kills.size());
		whip(new FakeGame.Monster(2215, "General Graardor", 9), 20);
		game.logout();
		assertEquals("a fight you left isn't a kill", 1, game.kills.size());
	}
}

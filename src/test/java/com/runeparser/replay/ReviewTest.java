package com.runeparser.replay;

import com.runeparser.track.KillRecord;
import com.runeparser.track.Tally;
import com.runeparser.track.TimelineEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.SpotanimID;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ReviewTest
{
	private static final int BOSS = 7;

	private final List<TimelineEvent> events = new ArrayList<>();
	private final KillRecord kill = new KillRecord();
	private TimelineEvent gear;

	@Before
	public void setUp()
	{
		kill.setBoss("Vardorvis");
		kill.setSolo(true);
		kill.setDps(10);
		gear = TimelineEvent.gear(0, Collections.singletonMap("Weapon", "Abyssal whip"), Arrays.asList("Piety", "Protect From Melee"));
		gear.setLevels(Map.of("Hitpoints", 99, "Prayer", 80, "Strength", 99));
		gear.setBaseLevels(Map.of("Hitpoints", 99, "Prayer", 95, "Strength", 99));
		events.add(gear);
		events.add(TimelineEvent.position(0, 5, 5, 0));
		TimelineEvent boss = TimelineEvent.npc(0, BOSS, 6, 6, 0);
		boss.setName("Vardorvis");
		boss.setSize(2);
		events.add(boss);
	}

	private TimelineEvent attack(int tick)
	{
		TimelineEvent attack = TimelineEvent.attack(tick, "Abyssal whip", "slash / controlled", false);
		attack.setSpeed(4);
		events.add(attack);
		return attack;
	}

	private void attacks(int... ticks)
	{
		Arrays.stream(ticks).forEach(this::attack);
	}

	private TimelineEvent taken(int tick, int amount, String cause)
	{
		TimelineEvent taken = TimelineEvent.taken(tick, amount, "damage");
		taken.setCause(cause);
		taken.setSource("attack".equals(cause) ? "Vardorvis" : null);
		events.add(taken);
		return taken;
	}

	private Review review()
	{
		events.sort((a, b) -> Integer.compare(a.getTick(), b.getTick()));
		return new Replay(kill, events, Collections.emptyList(), Collections.emptyMap()).review;
	}

	private static List<String> titles(Review review)
	{
		return review.moments.stream().map(moment -> moment.title).collect(Collectors.toList());
	}

	private static String spans(Review review)
	{
		return review.lost.stream().map(span -> span.from + "-" + span.to).collect(Collectors.joining(" "));
	}

	@Test
	public void aRaidYouDoAloneCountsTheSameBeforeAndAfterItIsDone()
	{
		attacks(0, 4, 40);
		events.add(TimelineEvent.hp(5, 90));
		events.add(TimelineEvent.hp(41, 80));
		kill.setRaid("Tombs of Amascut");
		kill.setTeamSize(1);
		assertEquals("The raid is done", 32, review().tally().getTicksLost());
		kill.setSolo(false);
		assertEquals("The raid is still going on", 32, review().tally().getTicksLost());
		kill.setTeamSize(3);
		assertEquals("With nobody hurting the boss, nobody could", 0, review().tally().getTicksLost());
	}

	@Test
	public void whatItCostIsCounted()
	{
		attacks(0, 4, 9);
		taken(3, 12, "attack");
		taken(6, 30, "ground");
		assertEquals(new Tally(1, 42), review().tally());
	}

	@Test
	public void lostTicksAreCounted()
	{
		attacks(0, 4, 9, 13, 23, 27);
		Review review = review();
		assertEquals("8-9 17-23", spans(review));
		assertEquals("A single tick is counted, but it's no moment", Collections.singletonList("6 ticks without attacking"), titles(review));
		assertEquals("After your attack with Abyssal whip. About 36 damage at your DPS", review.moments.get(0).text);
		assertEquals(7, review.tally().getTicksLost());
		assertEquals(3, (int) review.readyIn(1));
		assertEquals(0, (int) review.readyIn(17));
		assertEquals(0, review.lostBy(16));
		assertEquals(1, review.lostBy(17));
		assertEquals(6, review.lostBy(22));
		assertEquals(0, review.lostBy(23));
	}

	@Test
	public void timeTheBossCantBeAttackedIsntLost()
	{
		attacks(0, 4, 30);
		events.add(TimelineEvent.away(10, true));
		events.add(TimelineEvent.away(27, false));
		assertEquals("8-10 27-30", spans(review()));
	}

	@Test
	public void attacksOnOthersArentLostTime()
	{
		attacks(0, 4);
		TimelineEvent add = TimelineEvent.attack(8, "Abyssal whip", "slash / controlled", false);
		add.setType(TimelineEvent.ADD_ATTACK);
		add.setSpeed(4);
		events.add(add);
		attacks(12);
		assertEquals("", spans(review()));
	}

	@Test
	public void anOldKillsAttackSpeedIsItsFastest()
	{
		for (int tick : new int[]{0, 5, 11, 16})
		{
			events.add(TimelineEvent.attack(tick, "Scythe of Vitur", "slash / aggressive", false));
		}
		assertEquals("10-11", spans(review()));
	}

	@Test
	public void bigHitsSayWhereTheyCameFrom()
	{
		taken(5, 9, "attack");
		taken(20, 30, "attack");
		TimelineEvent magic = taken(40, 6, "projectile");
		magic.setProjectile(SpotanimID.OLM_WEAK_MAGE_PROJ);
		TimelineEvent prayed = taken(60, 6, "projectile");
		prayed.setProjectile(SpotanimID.OLM_WEAK_MAGE_PROJ);
		events.add(TimelineEvent.prayer(59, "Protect From Magic", true));
		events.add(TimelineEvent.prayer(60, "Protect From Magic", false));
		Review review = review();
		assertEquals(Arrays.asList("Took 30 from Vardorvis", "Took 6"), titles(review));
		assertEquals("With Protect From Melee on", review.moments.get(0).text);
		assertEquals("A magic attack. With Protect From Melee on", review.moments.get(1).text);
	}

	/** Vardorvis attacks as the spikes come up, so the recording says it was him. */
	@Test
	public void aSpikeUnderYouIsNoAttack()
	{
		events.add(TimelineEvent.effect(20, SpotanimID.VFX_VARDORVIS_SPIKE_COMBINED, 5, 5, 0));
		events.add(TimelineEvent.position(20, 8, 5, 0));
		TimelineEvent small = taken(20, 3, "attack");
		TimelineEvent spike = taken(20, 23, "attack");
		TimelineEvent later = taken(40, 23, "attack");
		Review review = review();
		assertEquals("Vardorvis", review.sourceOf(small));
		assertEquals("the ground", review.sourceOf(spike));
		assertEquals("Vardorvis", review.sourceOf(later));
		assertEquals("Took 23 from the ground", titles(review).get(0));
	}

	@Test
	public void anAxeOverYou()
	{
		TimelineEvent axe = TimelineEvent.npc(18, 30, 9, 3, 0);
		axe.setId(NpcID.VARDORVIS_AXE);
		axe.setSize(3);
		events.add(axe);
		events.add(TimelineEvent.npc(19, 30, 4, 4, 0));
		events.add(TimelineEvent.npc(20, 30, 1, 1, 0));
		TimelineEvent early = taken(19, 8, "unknown");
		TimelineEvent hit = taken(20, 15, "attack");
		TimelineEvent his = taken(20, 3, "attack");
		Review review = review();
		assertNull("It hits a tick after it was over you", review.sourceOf(early));
		assertEquals("an axe", review.sourceOf(hit));
		assertEquals("He attacks you too", "Vardorvis", review.sourceOf(his));
		assertEquals(Collections.singletonList("Took 15 from an axe"), titles(review));
	}

	@Test
	public void anAxeThatIsThrownWhereYouStand()
	{
		TimelineEvent held = TimelineEvent.npc(17, 30, 4, 4, 0);
		held.setId(NpcID.VARDORVIS_BIG_TENTACLE);
		held.setSize(3);
		events.add(held);
		TimelineEvent gone = TimelineEvent.npc(20, 30, null, null, null);
		gone.setOn(false);
		events.add(gone);
		TimelineEvent thrown = TimelineEvent.npc(20, 31, 6, 6, 0);
		thrown.setId(NpcID.VARDORVIS_AXE);
		thrown.setSize(3);
		events.add(thrown);
		TimelineEvent early = taken(19, 9, "attack");
		TimelineEvent hit = taken(20, 15, "attack");
		Review review = review();
		assertEquals("It does nothing while he holds it", "Vardorvis", review.sourceOf(early));
		assertEquals("an axe", review.sourceOf(hit));
	}

	private TimelineEvent hit(int tick, int amount, int maxHit)
	{
		TimelineEvent hit = TimelineEvent.hit(tick, Collections.singletonList(amount), maxHit, null, true);
		hit.setIndex(BOSS);
		events.add(hit);
		return hit;
	}

	@Test
	public void whatHappensAfterTheLastHitDoesntCount()
	{
		attack(0);
		hit(30, 5, 40);
		events.add(TimelineEvent.thrall(1, true));
		events.add(TimelineEvent.thrall(24, false));
		events.add(TimelineEvent.level(33, "Hitpoints", 9, 99));
		events.add(TimelineEvent.level(34, "Prayer", 0, 95));
		events.add(TimelineEvent.position(50, 5, 6, 0));
		assertEquals("6 ticks without a thrall aren't many", Collections.singletonList("5 damage in one go"), titles(review()));
	}

	@Test
	public void timeBeforeTheFirstBoostIsNamedAsThat()
	{
		gear.setThrall(false);
		attack(0);
		hit(60, 0, 40);
		events.add(TimelineEvent.level(20, "Strength", 118, 99));
		events.add(TimelineEvent.level(45, "Strength", 99, 99));
		events.add(TimelineEvent.thrall(10, true));
		Review review = review();
		assertEquals(Arrays.asList("No Strength boost for the first 0:12.0", "No thrall for the first 0:06.0", "No Strength boost for 0:09.0"),
			titles(review));
		assertEquals("You only boosted at 0:12.0", review.moments.get(0).text);
		assertEquals("You only summoned one at 0:06.0", review.moments.get(1).text);
		assertEquals("It's over once you have one", 9, review.moments.get(1).to);
		assertEquals("Your Strength was back to normal", review.moments.get(2).text);
	}

	@Test
	public void aSlowShotIsntBlamedOnTheNextWeapon()
	{
		events.add(TimelineEvent.prayer(1, "Piety", false));
		TimelineEvent shadow = TimelineEvent.attack(2, "Tumeken's shadow", "magic / accurate", false);
		shadow.setSpeed(5);
		events.add(shadow);
		attacks(7, 11);
		hit(7, 90, 80);
		hit(7, 20, 40);
		hit(11, 10, 40);
		Review review = review();
		assertEquals("It's the shadow that was misread, not the whip",
			Arrays.asList("90 damage in one go", "2 attacks without a boosting prayer"), titles(review));
		assertEquals("With Tumeken's shadow", review.moments.get(0).text);
	}

	@Test
	public void dyingPutsYourPrayersOut()
	{
		taken(12, 33, "attack");
		events.add(TimelineEvent.prayer(12, "Protect From Melee", false));
		events.add(TimelineEvent.death(12));
		Review review = review();
		assertEquals(Arrays.asList("You died", "Took 33 from Vardorvis"), titles(review));
		assertEquals("With Protect From Melee on", review.moments.get(0).text);
		assertEquals("With Protect From Melee on", review.moments.get(1).text);
	}

	@Test
	public void aPrayerThatCameTooLateIsNamed()
	{
		events.add(TimelineEvent.prayer(10, "Protect From Melee", false));
		events.add(TimelineEvent.prayer(12, "Protect From Melee", true));
		taken(12, 33, "attack");
		events.add(TimelineEvent.level(12, "Hitpoints", 7, 99));
		events.add(TimelineEvent.prayer(30, "Protect From Melee", false));
		taken(30, 20, "attack");
		Review review = review();
		assertEquals("The hit that nearly killed you is one moment", Arrays.asList("Took 33 from Vardorvis", "Took 20 from Vardorvis"), titles(review));
		assertEquals("Protect From Melee only came on that tick. Down to 7 hitpoints, your lowest", review.moments.get(0).text);
		assertEquals("Protect From Melee had just gone off", review.moments.get(1).text);
	}

	@Test
	public void standingInSomethingAddsUp()
	{
		for (int tick = 10; tick < 20; tick += 2)
		{
			taken(tick, 4, "ground");
		}
		taken(40, 4, "ground");
		Review review = review();
		assertEquals(Collections.singletonList("Took 20 from the ground in 5 hits"), titles(review));
		assertEquals(18, review.moments.get(0).to);
	}

	@Test
	public void attacksThatDoLess()
	{
		attack(0);
		attack(4).setImmune("Protect from Melee");
		attack(8).setImmune("Protect from Melee");
		attack(12);
		for (int tick : new int[]{16, 20})
		{
			TimelineEvent weaker = attack(tick);
			weaker.setBetter("slash / aggressive");
			weaker.setGain(6);
		}
		events.add(TimelineEvent.prayer(22, "Piety", false));
		attacks(24, 28);
		Review review = review();
		assertEquals(Arrays.asList("2 attacks did nothing", "2 attacks in a weaker stance", "2 attacks without a boosting prayer"), titles(review));
		assertEquals("Abyssal whip: slash / aggressive averages 6% more", review.moments.get(1).text);
	}

	@Test
	public void aWeaponThatWasReadWrongGivesNoAdvice()
	{
		attack(0).setImmune("Protect from Melee");
		TimelineEvent weaker = attack(4);
		weaker.setBetter("slash / aggressive");
		weaker.setGain(25);
		hit(0, 0, 15);
		hit(5, 78, 15);
		assertEquals(Collections.singletonList("78 damage in one go"), titles(review()));
	}

	@Test
	public void whatRanOut()
	{
		attacks(0, 4, 8, 12, 16, 20, 24, 28, 32, 36, 40);
		gear.setThrall(true);
		gear.setLevels(Map.of("Hitpoints", 99, "Prayer", 80, "Strength", 118));
		events.add(TimelineEvent.thrall(10, false));
		events.add(TimelineEvent.thrall(30, true));
		events.add(TimelineEvent.level(20, "Strength", 99, 99));
		events.add(TimelineEvent.level(24, "Hitpoints", 12, 99));
		events.add(TimelineEvent.level(35, "Prayer", 0, 95));
		assertEquals(Arrays.asList("No thrall for 0:12.0", "No Strength boost for 0:12.0", "Down to 12 hitpoints", "Out of prayer points"),
			titles(review()));
	}

	@Test
	public void theBestHitIsAlwaysThere()
	{
		for (int tick = 0; tick < 200; tick += 10)
		{
			attack(tick);
		}
		TimelineEvent special = TimelineEvent.attack(201, "Dragon claws", "slash / aggressive", true);
		special.setSpeed(4);
		events.add(special);
		events.add(TimelineEvent.hit(202, Arrays.asList(30, 15, 7, 8), 43, .8, true));
		Review review = review();
		assertEquals("No more than anyone wants to look at", 14, review.moments.size());
		Review.Moment best = review.moments.get(13);
		assertTrue(best.good);
		assertEquals("60 damage in one go", best.title);
		assertEquals("A special with Dragon claws: 30, 15, 7, 8", best.text);
	}

	@Test
	public void dyingIsTheLastMoment()
	{
		kill.setDied(true);
		attacks(0, 4);
		taken(6, 40, "attack");
		events.add(TimelineEvent.death(7));
		List<String> titles = titles(review());
		assertEquals("You died", titles.get(titles.size() - 1));
		assertFalse(titles.contains("Down to 0 hitpoints"));
	}
}

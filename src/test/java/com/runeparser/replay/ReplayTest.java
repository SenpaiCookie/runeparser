package com.runeparser.replay;

import com.runeparser.track.Comparison;
import com.runeparser.track.KillRecord;
import com.runeparser.track.LookEvent;
import com.runeparser.track.Scenery;
import com.runeparser.track.Tally;
import com.runeparser.track.TimelineEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.SpotanimID;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ReplayTest
{
	private static final int BOSS = 7;
	private static final double CLOSE = 1e-6;

	private final List<TimelineEvent> events = new ArrayList<>();
	private final List<LookEvent> looks = new ArrayList<>();
	private final Map<String, Scenery> sceneries = new HashMap<>();

	private static KillRecord kill()
	{
		KillRecord kill = new KillRecord();
		kill.setBoss("General Graardor");
		kill.setKillCount(12);
		kill.setDurationSeconds(62.4);
		return kill;
	}

	private Replay replay()
	{
		return new Replay(kill(), events, looks, sceneries);
	}

	private void stand(int tick, int x, int y)
	{
		events.add(TimelineEvent.position(tick, x, y, 0));
	}

	private void npc(int tick, int index, int x, int y, String name, int size)
	{
		TimelineEvent event = TimelineEvent.npc(tick, index, x, y, 0);
		event.setName(name);
		event.setSize(size);
		events.add(event);
	}

	private TimelineEvent hitBoss(int tick, int... hits)
	{
		List<Integer> amounts = new ArrayList<>();
		for (int hit : hits)
		{
			amounts.add(hit);
		}
		TimelineEvent event = TimelineEvent.hit(tick, amounts, 40, .7, true);
		event.setIndex(BOSS);
		events.add(event);
		return event;
	}

	private LookEvent look(int tick, Integer index)
	{
		LookEvent look = new LookEvent();
		look.setTick(tick);
		look.setIndex(index);
		looks.add(look);
		return look;
	}

	/** You south of a boss of 2 by 2 in a room of 8 by 8 with a pillar, with something of everything going on. */
	private void aFight()
	{
		TimelineEvent gear = TimelineEvent.gear(0, Collections.singletonMap("Weapon", "Abyssal whip"), Collections.singletonList("Piety"));
		gear.setItemIds(Collections.singletonMap("Weapon", 4151));
		gear.setLevels(Map.of("Hitpoints", 99, "Prayer", 80));
		gear.setBaseLevels(Map.of("Hitpoints", 99, "Prayer", 95));
		events.add(gear);
		stand(0, 3, 1);
		stand(5, 5, 1);
		npc(0, BOSS, 3, 3, "General Graardor", 2);
		npc(2, 8, 6, 6, "Sergeant", 1);
		StringBuilder floor = new StringBuilder("1".repeat(64));
		floor.setCharAt(5 * 8 + 1, '0');
		events.add(TimelineEvent.arena(0, 0, 0, 0, 8, floor.toString()));
		TimelineEvent attack = TimelineEvent.attack(1, "Abyssal whip", "slash / controlled", false);
		attack.setIndex(BOSS);
		events.add(attack);
		hitBoss(2, 30, 0);
		TimelineEvent health = TimelineEvent.hp(2, 80);
		health.setIndex(BOSS);
		events.add(health);
		events.add(TimelineEvent.prayer(3, "Protect From Magic", true));
		TimelineEvent missile = TimelineEvent.missile(3, 100, "General Graardor", 2);
		missile.setIndex(BOSS);
		missile.setStyle("magic");
		events.add(missile);
		events.add(TimelineEvent.effect(4, 200, 4, 1, 0));
		events.add(TimelineEvent.taken(5, 17, "damage"));
		events.add(TimelineEvent.level(5, "Hitpoints", 82, 99));
		TimelineEvent gone = TimelineEvent.npc(9, 8, null, null, null);
		gone.setOn(false);
		events.add(gone);
		stand(10, 5, 2);
	}

	private void looksOfTheFight()
	{
		LookEvent me = look(0, null);
		me.setEquipment(new int[]{2048 + 4151});
		me.setTarget(BOSS);
		LookEvent boss = look(0, BOSS);
		boss.setNpc(2215);
		boss.setTarget(LookEvent.YOU);
	}

	/** A floor of 8 by 8 that rises to the north, with a pillar of 4 tiles high on it. */
	private void theRealRoom(int pillarX, int pillarY)
	{
		int[] heights = new int[9 * 9];
		for (int i = 0; i < heights.length; i++)
		{
			heights[i] = -100 - i / 9 * 16;
		}
		int side = 8 * 128;
		Scenery.Shape floor = new Scenery.Shape(new int[]{0, side, side, 0}, new int[]{-100, -100, -228, -228}, new int[]{0, 0, side, side},
			new int[]{0, 0}, new int[]{1, 2}, new int[]{2, 3}, new int[]{60, 60}, new int[]{60, 60}, new int[]{-1, 60}, new int[]{-1, 4}, null);
		Scenery.Shape pillar = new Scenery.Shape(new int[]{-64, 64, 64, -64, 0}, new int[]{0, 0, 0, 0, -512}, new int[]{-64, -64, 64, 64, 0},
			new int[]{0, 1, 2, 3}, new int[]{1, 2, 3, 0}, new int[]{4, 4, 4, 4}, new int[]{90, 90, 90, 90}, new int[]{90, 90, 90, 90},
			new int[]{90, 90, 90, 90}, null, new int[]{0, 0, 0, 120});
		sceneries.put("abc", new Scenery(8, 8, heights, Arrays.asList(floor, pillar),
			new int[]{1, pillarX * 128 + 64, -100 - pillarY * 16, pillarY * 128 + 64, 0}, Collections.singletonMap(4, 5000)));
		look(0, null).setPlace(new LookEvent.Place("abc", 0, 0));
	}

	@Test
	public void theRealRoomIsInItsPlace()
	{
		aFight();
		looksOfTheFight();
		assertNull("Not recorded", replay().landscapeAt(3));
		theRealRoom(1, 5);
		sceneries.put("def", sceneries.get("abc"));
		look(6, null).setPlace(new LookEvent.Place("def", 100, 200));
		look(8, null).setPlace(new LookEvent.Place("deleted", 0, 0));
		Replay replay = replay();
		Landscape room = replay.landscapeAt(-1);
		assertEquals(-100, room.floorAt(0, 0), .01);
		assertEquals("Halfway up the first tile", -108, room.floorAt(300, 64), .01);
		assertEquals("Outside it's the nearest", -228, room.floorAt(-500, 9999), .1);
		Landscape.Piece pillar = room.things.get(0);
		assertEquals(1.5 * 128, pillar.middleX, .01);
		assertEquals(5.5 * 128, pillar.middleZ, .01);
		assertEquals(-180 - 512, pillar.top, .01);
		assertSame(room, replay.landscapeAt(5.9));
		assertEquals(101.5 * 128, replay.landscapeAt(6).things.get(0).middleX, .01);
		assertSame("One that's gone changes nothing", replay.landscapeAt(6), replay.landscapeAt(9));
	}

	private void axe(int tick, int index, int id, int x, int y)
	{
		TimelineEvent event = TimelineEvent.npc(tick, index, x, y, 0);
		event.setId(id);
		event.setSize(3);
		events.add(event);
	}

	private void gone(int tick, int index)
	{
		TimelineEvent event = TimelineEvent.npc(tick, index, null, null, null);
		event.setOn(false);
		events.add(event);
	}

	@Test
	public void anAxeFliesFromWhereItWasHeld()
	{
		aFight();
		axe(4, 20, NpcID.VARDORVIS_BIG_TENTACLE, 0, 0);
		axe(4, 21, NpcID.VARDORVIS_BIG_TENTACLE, 6, 6);
		// The new one comes before the old one goes
		axe(7, 30, NpcID.VARDORVIS_AXE, 4, 6);
		gone(7, 20);
		gone(7, 21);
		axe(7, 31, NpcID.VARDORVIS_AXE, 2, 2);
		axe(8, 31, NpcID.VARDORVIS_AXE, 4, 4);
		// Nobody held this one
		axe(9, 32, NpcID.VARDORVIS_AXE, 5, 5);
		look(4, 20).setAnimation(10364);
		look(5, 20).setAnimation(10365);
		Replay replay = replay();
		Mover axe = replay.npcAt(31, 7);
		assertArrayEquals(new double[]{0, 0}, axe.at(7), CLOSE);
		assertArrayEquals("As fast as it goes on", new double[]{1, 1}, axe.at(7.5), CLOSE);
		assertArrayEquals(new double[]{2, 2}, axe.at(8), CLOSE);
		assertArrayEquals(new double[]{3, 3}, axe.at(8.5), CLOSE);
		assertArrayEquals(new double[]{6, 6}, replay.npcAt(30, 7).at(7), CLOSE);
		assertNotNull(replay.npcAt(20, 6.9));
		assertNull("There's only one of it", replay.npcAt(20, 7));
		assertArrayEquals("Nobody held this one", new double[]{5, 5}, replay.npcAt(32, 9).at(9), CLOSE);
	}

	@Test
	public void itStartsBeforeTheFight()
	{
		aFight();
		look(-14, null).setAt(new int[]{3, -6, 1});
		look(-14, BOSS).setAt(new int[]{4, 4, 2});
		look(-3, null).setAt(new int[]{3, 0, 1});
		look(-2, null).setAt(new int[]{3, 1, 1});
		Replay replay = replay();
		assertEquals("Never longer than this", -LookEvent.LEAD_IN, replay.getStart());
		assertArrayEquals(new double[]{3, -6}, replay.you.at(-10), CLOSE);
		assertArrayEquals(new double[]{3, .5}, replay.you.at(-1.5), CLOSE);
		assertNull("Standing still until the fight starts is no step", replay.you.stride(-.5));
		assertArrayEquals(new double[]{4, 4}, replay.npcAt(BOSS, -5).at(-5), CLOSE);
		assertEquals("The same one that is fought", "General Graardor", replay.npcAt(BOSS, -5).name);
		assertEquals(100, (int) replay.healthAt(BOSS, -5));
		assertEquals(100, (int) replay.healthAt(BOSS, 1));
		assertTrue(replay.condition.isBefore(-1));
		assertFalse(replay.condition.isBefore(0));
	}

	private TimelineEvent lowered(int tick, int index, int to)
	{
		TimelineEvent lowered = TimelineEvent.defence(tick, "General Graardor", 250, to, "Elder maul");
		lowered.setIndex(index);
		events.add(lowered);
		return lowered;
	}

	private void health(int tick, Integer index, int percent)
	{
		TimelineEvent health = TimelineEvent.hp(tick, percent);
		health.setIndex(index);
		events.add(health);
	}

	@Test
	public void defenceIsTheBosssInThisPhase()
	{
		aFight();
		health(1, BOSS, 80);
		TimelineEvent first = lowered(2, BOSS, 160);
		lowered(3, 99, 20);
		health(5, BOSS, 40);
		health(6, BOSS, 45);
		health(7, BOSS, 100);
		health(20, BOSS, 90);
		TimelineEvent second = lowered(20, BOSS, 150);
		hitBoss(22, 40);
		Replay replay = replay();
		assertNull(replay.defenceAt(1));
		assertSame(first, replay.defenceAt(2));
		assertSame("Another monster's is its own, and healing a little is no new phase", first, replay.defenceAt(6));
		assertNull("Back to full", replay.defenceAt(7));
		assertSame(second, replay.defenceAt(21));
	}

	@Test
	public void healthOfAnOlderKillIsTheOnlyMonsters()
	{
		events.add(TimelineEvent.position(0, 3, 3, 0));
		health(4, null, 70);
		hitBoss(2, 10);
		hitBoss(8, 40);
		Replay replay = replay();
		assertEquals(100, (int) replay.healthAt(BOSS, 0));
		assertEquals(70, (int) replay.healthAt(BOSS, 5));
		assertEquals(0, (int) replay.healthAt(BOSS, 8));
		TimelineEvent other = TimelineEvent.hit(6, Collections.singletonList(3), 10, null, true);
		other.setIndex(99);
		events.add(other);
		assertNull("With two it can't be told", replay().healthAt(BOSS, 5));
	}

	@Test
	public void theBossIsDeadAfterTheLastHit()
	{
		aFight();
		hitBoss(8, 40);
		assertEquals(80, (int) replay().healthAt(BOSS, 7.9));
		assertEquals(0, (int) replay().healthAt(BOSS, 8));
		KillRecord failed = kill();
		failed.setDied(true);
		assertEquals("Unless you died", 80, (int) new Replay(failed, events, looks, sceneries).healthAt(BOSS, 10));
	}

	/** Has its models only until some moment, and notes what it was asked to have ready. */
	private static final class Late implements Pictures, Models
	{
		private final Fake game = new Fake(true);
		private final List<Double> ahead = new ArrayList<>();
		private boolean late;

		@Override
		public BufferedImage overhead(String prayer)
		{
			return null;
		}

		@Override
		public BufferedImage prayer(String name)
		{
			return null;
		}

		@Override
		public BufferedImage skill(String name)
		{
			return null;
		}

		@Override
		public BufferedImage thrall()
		{
			return null;
		}

		@Override
		public BufferedImage emptySlot(String slot)
		{
			return null;
		}

		@Override
		public BufferedImage item(int id, int amount)
		{
			return null;
		}

		@Override
		public BufferedImage npc(Integer id, String name)
		{
			return null;
		}

		@Override
		public void next()
		{
		}

		@Override
		public Models ahead()
		{
			return new Models()
			{
				@Override
				public void next()
				{
				}

				@Override
				public Models ahead()
				{
					return this;
				}

				@Override
				public Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks)
				{
					return null;
				}

				@Override
				public Mesh graphic(int id, double ticks, boolean repeat)
				{
					ahead.add(ticks);
					return null;
				}
			};
		}

		@Override
		public Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks)
		{
			return late ? null : game.mesh(figure, action, actionTicks, ending, pose, poseTicks);
		}

		@Override
		public Mesh graphic(int id, double ticks, boolean repeat)
		{
			return late ? null : game.graphic(id, ticks, repeat);
		}
	}

	@Test
	public void aModelThatIsLateDoesntFlicker()
	{
		aFight();
		look(0, null).setEquipment(new int[]{1});
		look(0, BOSS).setNpc(2215);
		// Without anything that moves by itself
		events.removeIf(event -> TimelineEvent.MISSILE.equals(event.getType()) || TimelineEvent.TAKEN.equals(event.getType()));
		Replay replay = replay();
		Late game = new Late();
		ModelView view = new ModelView(game, game);
		int[] ready = paint(view, replay, 7.1).getRGB(0, 0, 320, 240, null, 0, 320);
		game.late = true;
		assertArrayEquals("What was there stays", ready, paint(view, replay, 7.1).getRGB(0, 0, 320, 240, null, 0, 320));
	}

	@Test
	public void aFigureWithoutAModelYetIsNoBlockAtFirst()
	{
		aFight();
		look(0, BOSS).setNpc(2215);
		Replay replay = replay();
		Late game = new Late();
		game.late = true;
		ModelView view = new ModelView(game, game);
		int block = Marks.BOSS.getRGB() & 0xFFFFFF;
		long name = count(paint(view, replay, 7), block);
		assertTrue("Only its name has that colour: " + name, name < 50);
		for (int i = 0; i < 30; i++)
		{
			paint(view, replay, 7);
		}
		assertTrue("Until it takes too long", count(paint(view, replay, 7), block) > name + 200);
	}

	@Test
	public void whatComesNextIsAskedForInTime()
	{
		aFight();
		events.removeIf(event -> TimelineEvent.MISSILE.equals(event.getType()));
		Late game = new Late();
		ModelView view = new ModelView(game, game);
		Replay replay = replay();
		paint(view, replay, 2);
		assertTrue("The effect on tick 4 is too far away", game.ahead.isEmpty());
		paint(view, replay, 3.5);
		assertFalse(game.ahead.isEmpty());
		assertTrue(game.ahead.contains(0.0));
	}

	@Test
	public void howSomebodyStandsStartsWhenTheyAppear()
	{
		aFight();
		look(2, 8).setStand(10348);
		look(4, 8).setFacing(3);
		look(6, 8).setStand(20);
		Mover sergeant = replay().npcAt(8, 3);
		assertEquals(2, sergeant.standsSince(5));
		assertEquals(6, sergeant.standsSince(6.5));
	}

	@Test
	public void somethingInFrontOfYouIsSeeThrough()
	{
		aFight();
		looksOfTheFight();
		theRealRoom(1, 7);
		long free = greenish(replay());
		sceneries.clear();
		theRealRoom(3, 0);
		looks.remove(looks.size() - 1);
		long covered = greenish(replay());
		assertTrue("You're green in this test", free > 30);
		assertTrue(covered + " of " + free, covered > free * .8);
	}

	private static long greenish(Replay replay)
	{
		Fake game = new Fake(true);
		BufferedImage image = paint(new ModelView(game, game), replay, 1);
		return Arrays.stream(image.getRGB(0, 0, 320, 240, null, 0, 320)).filter(pixel ->
			(pixel >> 8 & 255) > (pixel >> 16 & 255) + 25 && (pixel >> 8 & 255) > (pixel & 255) + 25).count();
	}

	@Test
	public void shotsAndGraphicsStartAndEndOnTheirTick()
	{
		aFight();
		LookEvent hit = look(4, BOSS);
		hit.setGlows(new int[]{300, 92, 301, 0});
		// What you see of it, which the game says takes no time
		TimelineEvent seen = TimelineEvent.missile(6, SpotanimID.VFX_VARDORVIS_HEAD_PROJECTILE_MAGIC_01, null, 0);
		seen.setX(6);
		seen.setY(6);
		TimelineEvent real = TimelineEvent.missile(6, SpotanimID.OLM_WEAK_MAGE_PROJ, null, 3);
		real.setX(6);
		real.setY(6);
		events.add(seen);
		events.add(real);
		Replay replay = replay();
		assertEquals("magic", replay.missiles.get(0).style());
		assertEquals(5, replay.missiles.get(0).to);
		assertEquals("It says nothing about itself", "magic", replay.missiles.get(1).style());
		assertEquals("Together with the other one", 9, replay.missiles.get(1).to);
		assertEquals(1, replay.graphics.size());
		assertEquals(200, replay.graphics.get(0).id);
		assertEquals(4, replay.graphics.get(0).from);
		assertEquals(2, replay.glows.size());
		assertEquals(92, replay.glows.get(0).height);
		assertEquals(BOSS, (int) replay.glows.get(1).on.index);
	}

	@Test
	public void everybodyWalksToTheTileTheyAreAlreadyOn()
	{
		aFight();
		Mover you = replay().you;
		assertNull(you.at(-1));
		assertArrayEquals(new double[]{3, 1}, you.at(0), CLOSE);
		assertArrayEquals("Not on the way yet", new double[]{3, 1}, you.at(5), CLOSE);
		assertEquals("But the game has you there", 5, you.trueTile(5).x);
		assertArrayEquals(new double[]{4, 1}, you.at(5.5), CLOSE);
		assertArrayEquals(new double[]{5, 1}, you.at(6), CLOSE);
		assertArrayEquals(new int[]{2, 0}, you.stride(5.5));
		assertNull(you.stride(6.5));
	}

	@Test
	public void nobodyWalksAcrossTheRoomInATick()
	{
		aFight();
		stand(12, 5, 7);
		Mover you = replay().you;
		assertArrayEquals(new double[]{5, 2}, you.at(11.9), CLOSE);
		assertArrayEquals("Teleported", new double[]{5, 7}, you.at(12), CLOSE);
		assertNull(you.stride(12.5));
	}

	@Test
	public void anIndexThatIsUsedAgainIsSomebodyElse()
	{
		stand(0, 0, 0);
		npc(0, 4, 1, 1, "Skeleton", 1);
		TimelineEvent gone = TimelineEvent.npc(5, 4, null, null, null);
		gone.setOn(false);
		events.add(gone);
		npc(8, 4, 6, 6, "Zombie", 1);
		look(0, 4).setNpc(70);
		look(8, 4).setNpc(26);
		Replay replay = replay();
		assertEquals("Skeleton", replay.npcAt(4, 4.9).name);
		assertNull(replay.npcAt(4, 6));
		assertEquals("Zombie", replay.npcAt(4, 8).name);
		assertEquals(70, (int) replay.npcs.get(0).lookAt(4).getNpc());
		assertEquals(26, (int) replay.npcs.get(1).lookAt(9).getNpc());
	}

	@Test
	public void everyTickSaysHowYouWereDoing()
	{
		aFight();
		hitBoss(10, 50);
		Replay replay = replay();
		assertEquals("General Graardor #12  1:02.4", replay.getTitle());
		assertEquals(0, replay.getStart());
		assertEquals(10, replay.getEnd());
		assertEquals(99, replay.condition.levelAt("Hitpoints", 4).level);
		assertEquals(82, replay.condition.levelAt("Hitpoints", 5).level);
		assertEquals(4151, (int) replay.condition.weaponAt(6));
		assertEquals(BOSS, (int) replay.boss);
		assertEquals(80, (int) replay.healthAt(BOSS, 4));
		assertEquals("The hit goes with the attack before it", 2, replay.shots.get(0).to);
		assertTrue(replay.shots.get(0).melee);
	}

	@Test
	public void anEffectFades()
	{
		aFight();
		Replay replay = replay();
		Replay.Tile tile = new Replay.Tile(4, 1);
		assertTrue(replay.effectsAt(3.9).isEmpty());
		assertEquals(1, replay.effectsAt(4).get(tile), CLOSE);
		assertEquals(.5, replay.effectsAt(5.5).get(tile), CLOSE);
		assertTrue(replay.effectsAt(7).isEmpty());
	}

	@Test
	public void theRoomHasAnInsideAndAnOutside()
	{
		// A room of 3 by 3 with a pillar in the middle, a tile of nothing around it, and a wall between two tiles
		String floor = "00000" + "01510" + "01010" + "01310" + "00000";
		Room room = Room.of(TimelineEvent.arena(0, 10, 20, 0, 5, floor));
		assertTrue(room.isOpen(11, 21));
		assertFalse(room.isOpen(10, 20));
		assertTrue(room.isSolid(12, 22));
		assertFalse("Outside isn't a pillar", room.isSolid(10, 20));
		assertTrue("A wall on its east side", room.isWall(12, 21, 1, 0));
		assertTrue("From the other side too", room.isWall(13, 21, -1, 0));
		assertFalse(room.isWall(11, 21, 1, 0));
		assertTrue(room.isWall(11, 21, 0, -1));
		assertNull("Half a room", Room.of(TimelineEvent.arena(0, 0, 0, 0, 5, "11")));
	}

	@Test
	public void threeDNeedsWhatYouLookedLike()
	{
		aFight();
		assertFalse(replay().isThreeD());
		looksOfTheFight();
		assertTrue(replay().isThreeD());
		events.removeIf(event -> TimelineEvent.POSITION.equals(event.getType()));
		assertFalse("In the Wilderness there is no map", replay().isThreeD());
		assertFalse(replay().hasTiles());
	}

	@Test
	public void aLookOnlySaysWhatChanged()
	{
		aFight();
		looksOfTheFight();
		look(4, null).setAnimation(1658);
		Mover you = replay().you;
		LookEvent look = you.lookAt(6);
		assertEquals(1658, (int) look.getAnimation());
		assertArrayEquals(new int[]{2048 + 4151}, look.getEquipment());
		assertEquals(BOSS, (int) look.getTarget());
	}

	@Test
	public void youFaceWhatYouFightAndWhereYouGo()
	{
		aFight();
		looksOfTheFight();
		Replay replay = replay();
		// The boss's middle is half a tile east and three north of yours
		assertEquals(Math.atan2(-.5, -2.5), ModelView.facing(replay, replay.you, 2.5), .01);
		assertEquals("Walking east", -Math.PI / 2, Math.IEEEremainder(ModelView.facing(replay, replay.you, 5.9), 2 * Math.PI), .01);
		Mover boss = replay.npcs.get(0);
		assertEquals("South, where you are", 0, Math.IEEEremainder(ModelView.facing(replay, boss, 2.5), 2 * Math.PI), .25);
	}

	/** Pictures and models that are there, or never come. */
	private static final class Fake implements Pictures, Models
	{
		private final boolean there;

		Fake(boolean there)
		{
			this.there = there;
		}

		@Override
		public BufferedImage overhead(String prayer)
		{
			return there ? new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB) : null;
		}

		@Override
		public BufferedImage prayer(String name)
		{
			return overhead("");
		}

		@Override
		public BufferedImage skill(String name)
		{
			return overhead("");
		}

		@Override
		public BufferedImage thrall()
		{
			return overhead("");
		}

		@Override
		public BufferedImage emptySlot(String slot)
		{
			return overhead("");
		}

		@Override
		public BufferedImage item(int id, int amount)
		{
			return overhead("");
		}

		@Override
		public BufferedImage npc(Integer id, String name)
		{
			return there ? Portrait.of(pyramid(), 64) : null;
		}

		@Override
		public void next()
		{
		}

		@Override
		public Models ahead()
		{
			return this;
		}

		@Override
		public Mesh mesh(Figure figure, int action, double actionTicks, boolean ending, int pose, double poseTicks)
		{
			return there ? pyramid() : null;
		}

		@Override
		public Mesh graphic(int id, double ticks, boolean repeat)
		{
			return !there ? Mesh.MISSING : ticks > 2 && !repeat ? Mesh.NOTHING : pyramid();
		}
	}

	/** Green in front, and red at its back. */
	private static Mesh pyramid()
	{
		int green = 0x00FF00;
		int red = 0xFF0000;
		return new Mesh(new float[]{-60, 60, 0, 0}, new float[]{0, 0, -200, 0}, new float[]{-40, -40, 0, 60},
			new Mesh.Faces(new int[]{0, 1, 0}, new int[]{1, 3, 2}, new int[]{2, 2, 3}, new int[]{green, red, red}, new int[]{green, red, red},
				new int[]{green, red, red}, null, null));
	}

	private static BufferedImage paint(ReplayView view, Replay replay, double tick)
	{
		BufferedImage image = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		view.paint(g, 320, 240, replay, tick, EnumSet.allOf(TileMark.class));
		g.dispose();
		return image;
	}

	private static long count(BufferedImage image, int rgb)
	{
		return Arrays.stream(image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()))
			.filter(pixel -> (pixel & 0xFFFFFF) == rgb).count();
	}

	@Test
	public void bothViewsDrawEveryMoment()
	{
		aFight();
		looksOfTheFight();
		Replay bare = replay();
		theRealRoom(1, 5);
		look(4, BOSS).setGlows(new int[]{300, 92});
		Replay real = replay();
		for (Replay replay : new Replay[]{bare, real})
		{
			drawEveryMoment(replay, true);
			drawEveryMoment(replay, false);
		}
	}

	/** @param there whether the game's models are */
	private static void drawEveryMoment(Replay replay, boolean there)
	{
		Fake game = new Fake(there);
		for (ReplayView view : new ReplayView[]{new FlatView(game, game), new ModelView(game, game)})
		{
			for (double tick = -1; tick <= replay.getEnd() + 1; tick += .25)
			{
				assertNotNull(paint(view, replay, tick));
			}
			view.zoom(-20);
			view.drag(500, 700);
			paint(view, replay, 3);
			view.zoom(60);
			view.drag(-900, -900);
			paint(view, replay, 3);
		}
	}

	@Test
	public void youSeeTheFrontOfWhatFacesYou()
	{
		BufferedImage portrait = Portrait.of(pyramid(), 64);
		assertTrue(count(portrait, 0x00FF00) > 300);
		assertTrue(count(portrait, 0xFF0000) < 100);
	}

	private static String marksOf(Replay replay, double tick, Set<TileMark> marks)
	{
		return TileMark.at(replay, tick, marks).stream().map(square -> square.mark + " " + square.x + "," + square.y + " " + square.size)
			.collect(Collectors.joining("; "));
	}

	@Test
	public void trueTilesAreWhereTheGameHasEverybody()
	{
		aFight();
		axe(4, 31, NpcID.VARDORVIS_AXE, 2, 2);
		LookEvent click = look(4, null);
		click.setEnergy(100);
		click.setGoing(new int[]{5, 2});
		look(6, null).setGoing(new int[0]);
		Replay replay = replay();
		Set<TileMark> all = EnumSet.allOf(TileMark.class);
		assertEquals("You're still walking, but already there", "BOSS 3,3 2; OTHERS 6,6 1; HAZARDS 2,2 3; CLICK 5,2 1; YOU 5,1 1", marksOf(replay, 5.1, all));
		assertEquals("Arrived", "CLICK 5,2 1", marksOf(replay, 5.9, EnumSet.of(TileMark.CLICK)));
		assertEquals("", marksOf(replay, 6, EnumSet.of(TileMark.CLICK)));
		assertEquals("Only what you want", "YOU 3,1 1", marksOf(replay, 4.9, EnumSet.of(TileMark.YOU)));
		assertTrue(TileMark.HAZARDS.isIn(replay));
		assertTrue(TileMark.CLICK.isIn(replay));
	}

	@Test
	public void whichTilesToMarkIsKept()
	{
		assertEquals("All of them until you choose", EnumSet.allOf(TileMark.class), TileMark.read(null));
		Set<TileMark> some = EnumSet.of(TileMark.BOSS, TileMark.HAZARDS);
		assertEquals(some, TileMark.read(TileMark.write(some)));
		assertTrue(TileMark.read(TileMark.write(EnumSet.noneOf(TileMark.class))).isEmpty());
		assertEquals("From another version", EnumSet.of(TileMark.YOU), TileMark.read("YOU,SOMETHING"));
	}

	@Test
	public void theLogSaysWhatHappened()
	{
		aFight();
		events.add(TimelineEvent.prayer(6, "Protect From Magic", false));
		events.add(TimelineEvent.prayer(6, "Protect From Magic", true));
		events.add(TimelineEvent.prayer(8, "Protect From Magic", false));
		events.add(TimelineEvent.prayer(8, "Protect From Melee", true));
		events.sort((a, b) -> Integer.compare(a.getTick(), b.getTick()));
		List<String> lines = EventLog.linesOf(replay()).stream().map(line -> line.tick + " " + line.text).collect(Collectors.toList());
		assertTrue(lines.toString(), lines.contains("3 Prayer on: Protect From Magic"));
		assertTrue(lines.toString(), lines.contains("5 Took 17"));
		assertTrue("Off and on again is nothing", lines.stream().noneMatch(line -> line.startsWith("6 Prayer")));
		assertTrue(lines.contains("8 Prayer on: Protect From Melee"));
		assertFalse("The other one going off goes without saying", lines.contains("8 Prayer off: Protect From Magic"));
		assertTrue("The bars show it", lines.stream().noneMatch(line -> line.contains("Hitpoints")));
	}

	@Test
	public void aKillWithoutPositionsCanStillBeOpened()
	{
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		ReplayWindow window = new ReplayWindow(new Fake(true), new Fake(true), null, marks -> { });
		load(window);
		events.add(TimelineEvent.taken(3, 5, "damage"));
		load(window);
		window.seek(3);
		assertNotNull(contents(window));
		window.dispose();
	}

	@Test
	public void nothingShowsDuringAFight()
	{
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		aFight();
		ReplayWindow window = new ReplayWindow(new Fake(true), new Fake(true), null, marks -> { });
		load(window);
		window.seek(2);
		int[] before = contents(window);
		window.seek(5);
		assertFalse("Another tick looks different", Arrays.equals(before, contents(window)));
		window.setFighting(true);
		int[] hidden = contents(window);
		window.seek(2);
		assertArrayEquals("You can't go anywhere in it either", hidden, contents(window));
		load(window);
		window.setFighting(false);
		window.seek(2);
		assertArrayEquals("All back when it's over", before, contents(window));
		window.dispose();
	}

	@Test
	public void theKillIsShownNextToEarlierOnes()
	{
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		aFight();
		List<KillRecord> earlier = new ArrayList<>();
		for (int i = 1; i <= 3; i++)
		{
			KillRecord other = new KillRecord();
			other.setTimestamp(i);
			other.setTally(new Tally(6, 0));
			earlier.add(other);
		}
		KillRecord kill = new KillRecord();
		kill.setTimestamp(4);
		Replay replay = replay();
		ReplayWindow window = new ReplayWindow(new Fake(true), new Fake(true), null, marks -> { });
		window.load(replay, new Comparison(kill, new Tally(0, 40), earlier));
		assertTrue(texts(window.getContentPane()).containsAll(Arrays.asList("0 ticks lost, usually 6", "40 damage taken, usually 0")));
		window.setFighting(true);
		assertTrue(texts(window.getContentPane()).stream().noneMatch(text -> text.contains("usually")));
		window.setFighting(false);
		window.load(replay, new Comparison(kill, new Tally(0, 40), Collections.emptyList()));
		assertTrue(texts(window.getContentPane()).contains("0 ticks lost, 40 damage taken"));
		window.dispose();
	}

	private void load(ReplayWindow window)
	{
		Replay replay = replay();
		window.load(replay, new Comparison(new KillRecord(), replay.getTally(), Collections.emptyList()));
	}

	private static List<String> texts(Container in)
	{
		List<String> texts = new ArrayList<>();
		for (Component part : in.getComponents())
		{
			if (part instanceof JLabel && ((JLabel) part).getText() != null)
			{
				texts.add(((JLabel) part).getText());
			}
			if (part instanceof Container)
			{
				texts.addAll(texts((Container) part));
			}
		}
		return texts;
	}

	private static int[] contents(ReplayWindow window)
	{
		Container content = window.getContentPane();
		content.setSize(700, 500);
		layOut(content);
		BufferedImage image = new BufferedImage(700, 500, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		content.paint(g);
		g.dispose();
		return image.getRGB(0, 0, 700, 500, null, 0, 700);
	}

	private static void layOut(Container container)
	{
		container.doLayout();
		for (Component part : container.getComponents())
		{
			if (part instanceof Container)
			{
				layOut((Container) part);
			}
		}
	}
}

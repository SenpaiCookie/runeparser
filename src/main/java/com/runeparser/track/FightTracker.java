package com.runeparser.track;

import com.runeparser.calc.CalcOptions;
import com.runeparser.calc.CombatStyle;
import com.runeparser.calc.CombatType;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.MonsterRepository;
import com.runeparser.calc.MonsterStats;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GraphicsObject;
import net.runelite.api.Hitsplat;
import net.runelite.api.HitsplatID;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.Projectile;
import net.runelite.api.Skill;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.SpotanimID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.util.Text;

/**
 * Follows fights against known bosses and turns each kill into a {@link KillRecord}.
 *
 * Time and damage: a fight starts at the first hitsplat anyone lands on the boss and ends when
 * it dies. The game's own "Fight duration" message replaces our tick count when the boss has one.
 * Every one of your hitsplats counts towards your damage.
 *
 * Luck needs each hitsplat tied to the setup that caused it:
 * <ol>
 * <li>When you start an animation while targeting a known boss, and your weapon's attack
 * cooldown has passed, we snapshot your setup (this skips block and eat animations).</li>
 * <li>Your hitsplats on the boss are grouped per tick (a scythe makes three).</li>
 * <li>Each group is matched to the oldest snapshot that could have produced it. Groups with no
 * snapshot (thralls, recoil, vengeance) still count as damage but not for luck.</li>
 * <li>When the fight is over, {@link AttackScorer} works out what each attack should have done.</li>
 * </ol>
 *
 * All methods run on the client thread.
 */
@Slf4j
public class FightTracker
{
	private static final int SESSION_TIMEOUT_TICKS = 100;
	/** As long as the game keeps you from logging out after a fight. */
	private static final int COMBAT_TICKS = 16;
	/** Puzzle rooms have long gaps between hits (Het's seal is only open now and then). */
	private static final int ROOM_TIMEOUT_TICKS = 500;
	/**
	 * After a boss despawns, how long to wait for its kill count and duration messages. Some bosses
	 * (Brutus) send them a few seconds after they're gone.
	 */
	private static final int DEATH_GRACE_TICKS = 10;
	/** Dying sooner than this after the first hit says nothing about a fight. */
	private static final int SHORTEST_FAILED_TICKS = 3;
	/** Once the kill count arrives, how long to wait for the duration message that follows it. */
	private static final int KILL_COUNT_GRACE_TICKS = 2;
	/** A kill count this soon after a kill was recorded belongs to that kill, not the next fight. */
	private static final int LATE_MESSAGE_TICKS = 20;
	private static final int MAX_HIT_DELAY_TICKS = 6;
	private static final int SNAPSHOT_LIMIT = 10;
	/** How much later than its target an attack that hits several monsters can reach the next (a venator bow's arrow). */
	private static final int SPREAD_TICKS = 2;
	private static final int MESSAGE_WINDOW_TICKS = 5;
	/** How long you must stop hitting a boss before hitting something else starts a new fight. */
	private static final int SWITCH_TARGET_TICKS = 15;
	/** A bar this much fuller after it was empty is a new phase's. */
	private static final int REFILL_PERCENT = 50;
	/** Bork's stun: for this long he has no armour, and most melee attacks can't miss. */
	private static final int STUN_TICKS = 32;
	private static final String VORKATH = "Vorkath";
	/** Vorkath takes half damage from his acid until the last of the fire he shoots every tick after it. */
	private static final int ACID_PAUSE_TICKS = 3;
	/** Nothing hurts him from his icy breath until the spawn he spits out is dead; it reaches you by then. */
	private static final int SPAWN_PHASE_TICKS = 13;
	/** Blocking a hit with what you hold. Never an attack, whatever lands on the boss right after it. */
	private static final Set<Integer> FLINCHES = Set.of(
		AnimationID.HUMAN_DDAGGER_BLOCK, AnimationID.HUMAN_DDAGGER_DEF, AnimationID.HUMAN_DSPEAR_BLOCK, AnimationID.HUMAN_DSPEAR_DEF,
		AnimationID.HUMAN_SWORD_BLOCK, AnimationID.HUMAN_SWORD_DEF, AnimationID.HUMAN_AXE_BLOCK, AnimationID.HUMAN_AXE_DEF,
		AnimationID.HUMAN_TRANS_AXE_DEF, AnimationID.HUMAN_BLUNT_BLOCK, AnimationID.HUMAN_BLUNT_DEF,
		AnimationID.HUMAN_DHSWORD_BLOCK, AnimationID.HUMAN_DHSWORD_DEF, AnimationID.HUMAN_STAFF_BLOCK, AnimationID.HUMAN_STAFF_DEF,
		AnimationID.HUMAN_STAFFORB_BLOCK, AnimationID.HUMAN_STAFFORB_DEF, AnimationID.HUMAN_UNARMEDBLOCK, AnimationID.HUMAN_UNARMED_DEF,
		AnimationID.HUMAN_SPEAR_BLOCK, AnimationID.HUMAN_SPEAR_DEF, AnimationID.HUMAN_SCYTHE_BLOCK, AnimationID.HUMAN_SCYTHE_DEF,
		AnimationID.HUMAN_SHIELD_DEFENCE, AnimationID.HUMAN_ZAMORAKSPEAR_BLOCK, AnimationID.HUMAN_CHINCHOMPA_DEFEND,
		AnimationID.HUMAN_DINHS_BULWARK_BLOCK, AnimationID.HUMAN_ELDER_MAUL_BLOCK, AnimationID.HUMAN_2H_AXE_DEFEND);
	/** Bork's armour grows by this much for every quarter of the Smorks' hitpoints that's gone, at most this often. */
	private static final int ARMOUR_PER_QUARTER = 2;
	private static final int ARMOUR_QUARTERS = 3;
	private static final Pattern KILL_COUNT = Pattern.compile("Your (.+?) kill count is: ?([\\d,]+)");
	private static final Set<String> RAIDS = new HashSet<>(Arrays.asList(
		RaidMessages.COX, RaidMessages.TOB, RaidMessages.TOA, RaidMessages.TFA));
	/** The boss table's category for Wilderness bosses, whose kills keep no positions. */
	public static final String WILDERNESS = "Wilderness";

	private final Client client;
	private final LoadoutCapture capture;
	private final TimelineRecorder recorder;
	private final MonsterRepository monsters;
	private final Supplier<CalcOptions> options;
	private final Consumer<KillRecord> onKill;
	private final IncomingDamage incoming;
	private final PositionRecorder positions;
	private final ArenaReader arena;
	private final LookRecorder looks;
	private final LeadIn leadIn;
	/** Null when nobody wants to keep the rooms. */
	private SceneryReader scenery;
	private final XpSplit xpSplit = new XpSplit();
	private final AttackScorer scorer;
	/** Set when a fight starts, until everyone's starting position is recorded. */
	private boolean positionsPending;

	private final Deque<AttackSnapshot> snapshots = new ArrayDeque<>();
	private AttackSnapshot lastAccepted;
	/** Weapon -> the animations its attacks have had, to know a swing that comes early from a flinch. */
	private final Map<String, Set<Integer>> swings = new HashMap<>();
	private int lastSpecialEnergy = -1;
	private int specialTick = Integer.MIN_VALUE / 2;

	private FightSession session;
	private HitGroup pending;
	/** Your hits on adds that {@link #flushAdds} hasn't noted yet. */
	private final List<HitGroup> pendingAdds = new ArrayList<>();
	/** Tick -> your damage on adds on it, for the last few ticks. */
	private final TreeMap<Integer, Integer> addDamage = new TreeMap<>();
	/** The bosses in the scene, to know when there's nothing of yours to attack. */
	private final Set<NPC> bossesHere = new HashSet<>();
	/** The last hitsplats matched to an attack, for a claws special's second pair a tick later. */
	private HitGroup lastMatched;
	private boolean lastMatchedContinues;
	private final Set<String> learnedBosses = new HashSet<>();
	private Consumer<String> raidListener;
	private Consumer<KillRecord> updateListener;
	private Consumer<LiveFight> startListener;
	private KillRecord lastRecord;
	private int lastRecordTick;
	/** The boss of the last recorded kill if its body is still there: a hit that lands late isn't a new fight. */
	private NPC killedNpc;

	private Double earlyDuration;
	private int earlyDurationTick = Integer.MIN_VALUE / 2;

	public FightTracker(Client client, LoadoutCapture capture, TimelineRecorder recorder, ItemNames items, MonsterRepository monsters,
		Supplier<CalcOptions> options, Consumer<KillRecord> onKill)
	{
		this.client = client;
		this.capture = capture;
		this.recorder = recorder;
		this.monsters = monsters;
		this.options = options;
		this.onKill = onKill;
		this.incoming = new IncomingDamage(client);
		this.positions = new PositionRecorder(client);
		this.arena = new ArenaReader(client);
		this.looks = new LookRecorder(client, items);
		this.leadIn = new LeadIn(client, items);
		this.scorer = new AttackScorer(monsters);
	}

	/** @param onRoom gets every room you fight in the first time you do since the client started, with its name */
	public void setRoomListener(BiConsumer<String, Scenery> onRoom)
	{
		scenery = new SceneryReader(client, onRoom);
	}

	private void resetScenery()
	{
		if (scenery != null)
		{
			scenery.reset();
		}
	}

	/** You logged out or hopped: a boss that already died still counts, any other fight is over. */
	public void reset()
	{
		finishEnded();
		killedNpc = null;
		snapshots.clear();
		lastAccepted = null;
		session = null;
		pending = null;
		pendingAdds.clear();
		bossesHere.clear();
		lastMatched = null;
		lastSpecialEnergy = -1;
		earlyDuration = null;
		recorder.reset();
		incoming.reset();
		positions.reset();
		arena.reset();
		looks.reset();
		leadIn.reset();
		resetScenery();
		positionsPending = false;
		xpSplit.reset();
	}

	/** Records a kill whose boss has died now, instead of waiting for more messages about it. */
	public void finishEnded()
	{
		if (session != null && session.isEnding())
		{
			finishKill();
		}
	}

	/** Whether a raid boss has died whose kill hasn't been recorded yet. */
	public boolean isRaidKillPending()
	{
		return session != null && session.isEnding() && RAIDS.contains(session.category);
	}

	/** A raid was completed, so its last boss is dead even if we didn't see it die. */
	public void onRaidCompleted(String raid)
	{
		if (isFighting() && raid.equals(session.category))
		{
			markEnded(null);
		}
	}

	public void onItemContainerChanged(int containerId, ItemContainer container)
	{
		int tick = client.getTickCount();
		if (containerId == InventoryID.WORN)
		{
			record(recorder.onEquipmentChanged(tick, container));
		}
		else if (containerId == InventoryID.INV)
		{
			record(recorder.onInventoryChanged(tick, container));
		}
	}

	public void onVarbitChanged(int varbitId, int value)
	{
		TimelineEvent event = recorder.onVarbitChanged(client.getTickCount(), varbitId, value);
		if (event != null)
		{
			record(Collections.singletonList(event));
		}
	}

	public void onAnimationChanged(Actor actor)
	{
		if (actor instanceof NPC || actor == client.getLocalPlayer())
		{
			if (isFighting())
			{
				looks.onAnimationChanged(actor);
			}
			else
			{
				leadIn.onAnimationChanged(actor);
			}
		}
		if (actor instanceof NPC)
		{
			NPC npc = (NPC) actor;
			incoming.onNpcAnimation(npc, client.getTickCount());
			if (isFighting() && isStun(npc.getAnimation()))
			{
				session.stunnedUntil = client.getTickCount() + STUN_TICKS;
			}
			if (isFighting() && npc.getInteracting() != null && npc.getInteracting() == client.getLocalPlayer())
			{
				// Something attacking you: show it in the replay
				positions.follow(npc);
			}
			return;
		}
		Player local = client.getLocalPlayer();
		if (local == null || actor != local)
		{
			return;
		}
		int animation = local.getAnimation();
		if (animation == -1 || animation == AnimationID.HUMAN_EAT || FLINCHES.contains(animation))
		{
			return;
		}
		Actor target = local.getInteracting();
		if (!(target instanceof NPC))
		{
			return;
		}
		boolean sure = isAttackable((NPC) target);
		if (!sure && !canBeAdd((NPC) target))
		{
			return;
		}

		int tick = client.getTickCount();
		Loadout loadout = capture.capture();
		// Something that may not have been an attack doesn't make the next one early
		boolean early = lastAccepted != null && (lastAccepted.sure || !sure)
			&& tick - lastAccepted.tick < Math.min(lastAccepted.loadout.getAttackSpeed(), loadout.getAttackSpeed());
		AttackSnapshot last = snapshots.peekLast();
		if (early && last != null && last.tick == tick)
		{
			return;
		}

		AttackSnapshot snapshot = new AttackSnapshot(tick, loadout, tick - specialTick <= 1);
		snapshot.animation = animation;
		snapshot.early = early;
		snapshot.target = (NPC) target;
		snapshot.sure = sure;
		snapshots.addLast(snapshot);
		if (!early)
		{
			lastAccepted = snapshot;
		}
		while (snapshots.size() > SNAPSHOT_LIMIT)
		{
			snapshots.removeFirst();
		}
	}

	/**
	 * Whether an animation aimed at an NPC is an attack. Some bosses have no combat level (the Wardens'
	 * Obelisk and core); in puzzle rooms something without one is a thing to work on, like Het's seal.
	 */
	private boolean isAttackable(NPC npc)
	{
		if (npc.getCombatLevel() > 0)
		{
			return true;
		}
		String encounter = monsters.encounterOf(npc.getId(), npc.getName());
		return encounter != null && !monsters.isRoom(encounter);
	}

	/** Whether something without a combat level can be an add of the fight going on, like an Inert Guardian. */
	private boolean canBeAdd(NPC npc)
	{
		return isFighting() && !monsters.isRoom(session.boss) && monsters.encounterOf(npc.getId(), npc.getName()) == null;
	}

	private static boolean isStun(int animation)
	{
		return animation == AnimationID.NPC_BORK_STUN01 || animation == AnimationID.NPC_BORK_12_CYCLE_STUN01
			|| animation == AnimationID.NPC_BORK_14_CYCLE_STUN01;
	}

	/** Some bosses only say that their next phase starts: the NPC stays the same. */
	public void onOverheadText(Actor actor, String text)
	{
		if (!isFighting() || !(actor instanceof NPC) || text == null)
		{
			return;
		}
		NPC npc = (NPC) actor;
		MonsterStats form = monsters.afterShout(npc.getId(), ownName(npc), Text.removeTags(text));
		if (form != null && session.boss.equalsIgnoreCase(form.getEncounter()))
		{
			session.shouted.put(npc.getIndex(), form);
		}
	}

	public void onSpecialEnergyChanged(int energy)
	{
		if (lastSpecialEnergy >= 0 && energy < lastSpecialEnergy)
		{
			int tick = client.getTickCount();
			specialTick = tick;
			AttackSnapshot last = snapshots.peekLast();
			if (last != null && (last.tick == tick || (tick - last.tick == 1 && !last.early)))
			{
				last.special = true;
			}
		}
		lastSpecialEnergy = energy;
	}

	public void onProjectile(Projectile projectile)
	{
		int tick = client.getTickCount();
		if (isFighting())
		{
			session.shieldedUntil = Math.max(session.shieldedUntil, shieldedUntil(projectile.getId(), tick));
		}
		TimelineEvent missile = incoming.onProjectile(projectile, tick);
		if (missile != null && recordingPositions())
		{
			session.addEvent(missile);
		}
	}

	/** Until when what the boss just fired means that he takes less damage. The game sends it again while it flies. */
	private int shieldedUntil(int projectile, int tick)
	{
		switch (projectile)
		{
			case SpotanimID.VORKATH_ACID_TRAVEL:
			case SpotanimID.VORKATH_AREA_SMALL_TRAVEL:
				return tick + ACID_PAUSE_TICKS;
			case SpotanimID.DRAGON_RANGED_ICE_ATTACK:
				return VORKATH.equalsIgnoreCase(session.boss) ? tick + SPAWN_PHASE_TICKS : Integer.MIN_VALUE;
			default:
				return Integer.MIN_VALUE;
		}
	}

	public void onGraphicsObject(GraphicsObject graphic)
	{
		incoming.onGraphicsObject(graphic, client.getTickCount());
		if (recordingPositions())
		{
			TimelineEvent effect = positions.onGraphicsObject(graphic, client.getTickCount());
			if (effect != null)
			{
				session.addEvent(effect);
			}
		}
	}

	/** A fight is going on and its boss is still alive. Also on the tick you die, as the rest of that tick comes after it. */
	public boolean isFighting()
	{
		return session != null && (!session.isEnding() || (session.died && session.endTick == client.getTickCount()));
	}

	/**
	 * You're fighting right now. A fight is kept for longer than this, as a boss can be back after a phase; but with
	 * the boss gone, or an ordinary monster you haven't hit for a while, there's nothing going on.
	 */
	public boolean isInCombat()
	{
		if (!isFighting())
		{
			return false;
		}
		return client.getTickCount() - session.lastActivityTick <= COMBAT_TICKS || monsters.isRoom(session.boss)
			|| bossesHere.stream().anyMatch(npc -> session.boss.equalsIgnoreCase(targetName(npc)) && isKnownBoss(session.boss));
	}

	private int timeoutFor(FightSession fight)
	{
		return monsters.isRoom(fight.boss) ? ROOM_TIMEOUT_TICKS : SESSION_TIMEOUT_TICKS;
	}

	/**
	 * Whether to record positions for the replay. Not at Wilderness bosses: where you stand there is
	 * what player killers look for, so those kills keep no tiles at all. Positions start with the first
	 * hitsplat, once the boss (and so whether it's in the Wilderness) is known.
	 */
	private boolean recordingPositions()
	{
		return isFighting() && !positionsPending && !WILDERNESS.equals(session.category);
	}

	public void onStatChanged(Skill skill, int boosted, int real, int xp)
	{
		xpSplit.onXp(client.getTickCount(), skill, xp);
		TimelineEvent event = recorder.onStatChanged(client.getTickCount(), skill, boosted, real);
		if (event != null)
		{
			record(Collections.singletonList(event));
		}
	}

	public void onHitsplat(Actor actor, Hitsplat hitsplat)
	{
		if (actor != null && actor == client.getLocalPlayer())
		{
			if (isFighting())
			{
				TimelineEvent taken = incoming.onHitOnMe(hitsplat, client.getTickCount());
				if (taken != null)
				{
					session.addEvent(taken);
				}
			}
			return;
		}
		if (!(actor instanceof NPC))
		{
			return;
		}
		NPC npc = (NPC) actor;
		MonsterStats stats = find(npc);
		String name = targetName(npc);
		if (name == null || isAlreadyKilled(npc))
		{
			return;
		}
		boolean inFight = session != null && session.boss.equalsIgnoreCase(name);
		if (inFight)
		{
			int[] seen = session.hitsplatTypes.computeIfAbsent(hitsplat.getHitsplatType(), t -> new int[2]);
			seen[0]++;
			seen[1] += hitsplat.getAmount();
		}
		String overTime = IncomingDamage.damageOverTime(hitsplat.getHitsplatType());
		if (overTime != null)
		{
			// Poison, venom, burn or bleed on the boss; counted as yours only if the kill turns out solo
			if (inFight && isFighting())
			{
				int tick = client.getTickCount();
				session.damageOverTime += hitsplat.getAmount();
				TimelineEvent event = TimelineEvent.hit(tick, new ArrayList<>(Collections.singletonList(hitsplat.getAmount())),
					null, null, false);
				event.setKind(overTime);
				event.setIndex(npc.getIndex());
				session.addEvent(event);
			}
			return;
		}
		boolean mine = hitsplat.isMine();
		if (!mine && !hitsplat.isOthers())
		{
			// Heals and the like
			return;
		}
		if (mine && isFighting())
		{
			// An add or minion you hit: show it in the replay
			positions.follow(npc);
		}
		if (!mine && !inFight && !isKnownBoss(name))
		{
			// Other players fighting something we don't know is a boss
			return;
		}

		int tick = client.getTickCount();
		FightSession before = session;
		FightSession fight = sessionFor(name, mine, stats != null && RAIDS.contains(stats.getCategory()), tick);
		if (fight == null)
		{
			if (mine && isFighting())
			{
				noteAddHit(npc, hitsplat.getAmount(), tick);
			}
			return;
		}
		fight.lastActivityTick = tick;
		fight.bossNpc = npc;
		fight.bossIndex = npc.getIndex();
		bossesHere.add(npc);
		if (fight != before)
		{
			// Something that's hit without the option (or before the game sent it) says nothing by not having it
			fight.attackOption = hasAttackOption(npc);
		}
		if (mine)
		{
			fight.joined = true;
			fight.lastMyHitTick = tick;
		}
		positions.follow(npc);
		if (stats != null)
		{
			fight.noteForm(stats.getCategory(), stats.getMode());
			xpSplit.setBonus(stats.getXpBonus());
			if (RAIDS.contains(stats.getCategory()) && raidListener != null)
			{
				raidListener.accept(stats.getCategory());
			}
		}
		if (positionsPending)
		{
			positionsPending = false;
			if (recordingPositions())
			{
				record(positions.snapshot(tick));
				session.addLooks(leadIn.take(positions.followed(), looks));
			}
		}

		noteHealth(fight, npc, stats, tick);

		if (ImpossibleHits.isImpossible(hitsplat.getAmount()))
		{
			log.debug("Hitsplat {} on {} at tick {} isn't damage", hitsplat.getAmount(), name, tick);
			return;
		}
		if (!mine)
		{
			fight.othersDamage += hitsplat.getAmount();
			return;
		}

		fight.myDamage += hitsplat.getAmount();
		boolean shield = isOnShield(hitsplat.getHitsplatType());
		if (pending != null && (pending.tick != tick || pending.npcIndex != npc.getIndex() || pending.shield != shield))
		{
			flushPending();
		}
		if (pending == null)
		{
			pending = new HitGroup(tick, npc, name, stats, shield);
			if (stats != null)
			{
				FightSession.Health health = fight.healthOf(npc.getIndex());
				pending.hpFraction = stats.getDefenceFollows() == null ? health.fraction : health.settled;
				pending.hitpoints = hitpointsLeft(npc, stats, health.fraction);
				pending.armour = armourOf(fight, stats);
				pending.stunned = stats.getArmourGrowsWith() != null && tick <= fight.stunnedUntil;
				pending.shielded = tick <= fight.shieldedUntil;
			}
		}
		pending.hitsplats.add(hitsplat.getAmount());
	}

	/** Keeps track of an NPC's hitpoints, and notes them in the timeline when they changed. */
	private void noteHealth(FightSession fight, NPC npc, MonsterStats stats, int tick)
	{
		FightSession.Health health = fight.healthOf(npc.getIndex());
		health.name = ownName(npc);
		if (isOnHealthHud(npc))
		{
			// The latest, as the bar can still show the kill before when the fight starts
			fight.bossHitpoints = client.getVarbitValue(VarbitID.HPBAR_HUD_BASEHP);
		}
		Double fraction = hpFraction(npc);
		if (fraction == null)
		{
			return;
		}
		health.fraction = fraction;
		if (stats != null && stats.getDefenceFollows() != null)
		{
			if (stats.getDefenceFollows().equals(stats.getVariant()))
			{
				health.deciding = fraction;
			}
			else
			{
				health.settled = health.deciding;
			}
		}
		// A room's NPCs each have their own hitpoints; there's no one boss bar to follow
		if (monsters.isRoom(fight.boss))
		{
			return;
		}
		int percent = (int) Math.round(fraction * 100);
		if (percent == 0)
		{
			// Dead, its shield gone, or not its hitpoints at all: the game can show another bar there, like the time
			// until Moia explodes. What comes after it tells
			health.emptyTick = tick;
			return;
		}
		if (health.emptyTick != null)
		{
			if (health.percent >= 0 && percent >= health.percent + REFILL_PERCENT)
			{
				fight.noteEmpty(npc.getIndex(), health);
			}
			health.emptyTick = null;
		}
		if (percent != health.percent)
		{
			health.percent = percent;
			TimelineEvent event = onNpc(TimelineEvent.hp(tick, percent), npc.getIndex());
			if (isOnHealthHud(npc))
			{
				int hitpoints = client.getVarbitValue(VarbitID.HPBAR_HUD_BASEHP);
				if (hitpoints != health.hitpoints)
				{
					health.hitpoints = hitpoints;
					event.setHitpoints(hitpoints);
				}
			}
			fight.addEvent(event);
		}
	}

	/** The hitpoints an NPC has left: the game's own number where it shows one, else from the boss table's. */
	private int hitpointsLeft(NPC npc, MonsterStats stats, double fraction)
	{
		return isOnHealthHud(npc) ? client.getVarbitValue(VarbitID.HPBAR_HUD_HP) : (int) Math.round(stats.getHitpoints() * fraction);
	}

	/** An NPC's flat armour when it changes during the fight, else null. */
	private static Integer armourOf(FightSession fight, MonsterStats stats)
	{
		if (stats.getArmourGrowsWith() == null || stats.getFlatArmour() == null)
		{
			return null;
		}
		int quarters = (int) (4 * (1 - fight.fractionOf(stats.getArmourGrowsWith())));
		return stats.getFlatArmour() + ARMOUR_PER_QUARTER * Math.min(ARMOUR_QUARTERS, quarters);
	}

	private void noteAddHit(NPC npc, int amount, int tick)
	{
		addDamage.headMap(tick - MAX_HIT_DELAY_TICKS).clear();
		addDamage.merge(tick, amount, Integer::sum);
		for (HitGroup group : pendingAdds)
		{
			if (group.tick == tick && group.npcIndex == npc.getIndex())
			{
				group.hitsplats.add(amount);
				return;
			}
		}
		HitGroup group = new HitGroup(tick, npc, ownName(npc), null, false);
		group.hitsplats.add(amount);
		pendingAdds.add(group);
	}

	/**
	 * Notes your hits on adds and the attacks they came from. Runs after the boss's hits are matched: an attack
	 * that hits several monsters is one on the boss when the boss was among them.
	 */
	private void flushAdds(int tick)
	{
		Iterator<HitGroup> it = pendingAdds.iterator();
		while (it.hasNext())
		{
			HitGroup group = it.next();
			if (group.tick >= tick)
			{
				continue;
			}
			AttackSnapshot snapshot = attackOnAdd(group);
			if (snapshot != null && snapshot.canHitSeveral() && tick - group.tick <= SPREAD_TICKS)
			{
				// It may still turn out to have hit the boss
				continue;
			}
			it.remove();
			if (session == null)
			{
				continue;
			}
			if (snapshot != null)
			{
				snapshots.remove(snapshot);
				session.addEvent(onNpc(attackEvent(snapshot).onAdd(group.name), group.npcIndex));
			}
			session.addEvent(onNpc(TimelineEvent.addHit(group.tick, group.name, group.hitsplats), group.npcIndex));
		}
	}

	/** The oldest attack aimed at this add that can have landed on that tick, or null (a thrall, recoil). */
	private AttackSnapshot attackOnAdd(HitGroup group)
	{
		for (AttackSnapshot snapshot : snapshots)
		{
			if (snapshot.target != null && snapshot.target.getIndex() == group.npcIndex && (!snapshot.early || wasAttack(snapshot))
				&& snapshot.earliestHitTick() <= group.tick && snapshot.tick >= group.tick - MAX_HIT_DELAY_TICKS)
			{
				return snapshot;
			}
		}
		return null;
	}

	/** A hit that lands on a boss after its kill, like a thrall's or a slow projectile's. */
	private boolean isAlreadyKilled(NPC npc)
	{
		int tick = client.getTickCount();
		if (session != null && session.isEnding() && npc == session.bossNpc && tick > session.endTick)
		{
			return true;
		}
		return npc == killedNpc && tick - lastRecordTick <= LATE_MESSAGE_TICKS;
	}

	public void onGameTick()
	{
		int tick = client.getTickCount();
		if (lastSpecialEnergy < 0)
		{
			// The plugin was turned on while you were logged in: the game only tells when it changes
			lastSpecialEnergy = client.getVarpValue(VarPlayerID.SA_ENERGY);
		}
		AttackSnapshot last = snapshots.peekLast();
		if (last != null && last.tick == tick)
		{
			// The game sends a tick's changes in any order: when you switch and attack at once, the animation
			// can come before the new weapon's combat style. By now all of the tick is in
			last.loadout = capture.capture();
			CombatStyle style = last.loadout.getStyle();
			last.protection = style == null ? null : Overheads.protectionFrom(style.getType(), last.target);
		}
		record(recorder.onGameTick(tick));
		incoming.onGameTick(tick, session == null ? null : session.boss);
		xpSplit.prune(tick);
		if (recordingPositions())
		{
			record(positions.onGameTick(tick));
			TimelineEvent room = arena.onGameTick(tick);
			if (room != null)
			{
				session.addEvent(room);
				LookEvent place = scenery == null ? null : scenery.onArena(tick, room);
				if (place != null)
				{
					session.addLooks(Collections.singletonList(place));
				}
			}
		}
		if (session != null && !positionsPending && !WILDERNESS.equals(session.category))
		{
			// Also once the boss is dead, to see it fall
			session.addLooks(looks.onGameTick(tick, positions.followed()));
		}
		if (!isFighting())
		{
			leadIn.onGameTick(tick, bossesToCome());
		}
		if (pending != null && pending.tick < tick)
		{
			flushPending();
		}
		flushAdds(tick);
		if (session == null)
		{
			return;
		}
		if (session.isEnding())
		{
			if (tick >= session.finishTick)
			{
				finishKill();
			}
		}
		else if (tick - session.lastActivityTick > timeoutFor(session))
		{
			log.debug("Dropping {} fight: no hitsplats for {} ticks", session.boss, timeoutFor(session));
			session = null;
		}
		else
		{
			countTeam();
			noteAway(tick);
		}
	}

	/** The bosses here that a fight with a replay can start with. */
	private List<NPC> bossesToCome()
	{
		return bossesHere.stream().filter(npc ->
		{
			MonsterStats stats = find(npc);
			return stats != null && !npc.isDead() && !WILDERNESS.equals(stats.getCategory());
		}).limit(PositionRecorder.MAX_NPCS).collect(Collectors.toList());
	}

	/** Keeps track of when there was nothing of the boss to attack, as between two phases. */
	private void noteAway(int tick)
	{
		if (monsters.isRoom(session.boss))
		{
			return;
		}
		boolean away = true;
		for (NPC npc : bossesHere)
		{
			if (session.boss.equalsIgnoreCase(targetName(npc)) && (!session.attackOption || hasAttackOption(npc)))
			{
				away = false;
				break;
			}
		}
		if (away != session.away)
		{
			session.away = away;
			session.addEvent(TimelineEvent.away(tick, away));
		}
	}

	private static boolean hasAttackOption(NPC npc)
	{
		NPCComposition composition = npc.getTransformedComposition();
		String[] actions = composition == null ? null : composition.getActions();
		return actions == null || Arrays.stream(actions).anyMatch("Attack"::equalsIgnoreCase);
	}

	/** Counts other players attacking the boss, so group kills aren't ranked as solo. */
	private void countTeam()
	{
		Player local = client.getLocalPlayer();
		for (Player player : client.getTopLevelWorldView().players())
		{
			if (player == null || player == local)
			{
				continue;
			}
			Actor target = player.getInteracting();
			if (target instanceof NPC)
			{
				NPC npc = (NPC) target;
				if (session.boss.equalsIgnoreCase(targetName(npc)))
				{
					session.otherPlayers.add(player.getId());
				}
			}
		}
	}

	public void onNpcSpawned(NPC npc)
	{
		if (find(npc) != null)
		{
			bossesHere.add(npc);
		}
		followHazard(npc);
	}

	/** An object, wall or piece of floor came or went. */
	public void onSceneChanged()
	{
		arena.onSceneChanged();
	}

	/** An NPC that becomes something else: a hazard can start as one that isn't. */
	public void onNpcChanged(NPC npc)
	{
		followHazard(npc);
	}

	private void followHazard(NPC npc)
	{
		if (recordingPositions() && PositionRecorder.isHazard(npc))
		{
			positions.follow(npc);
		}
	}

	public void onNpcDespawned(NPC npc)
	{
		bossesHere.remove(npc);
		leadIn.onNpcDespawned(npc);
		if (session != null && session.bossNpc == npc)
		{
			// Gone (dead, or you left): its adds no longer belong to this fight
			session.bossNpc = null;
		}
		if (session != null && !WILDERNESS.equals(session.category))
		{
			TimelineEvent gone = positions.onNpcDespawned(npc, client.getTickCount());
			if (gone != null)
			{
				session.addEvent(gone);
			}
		}
		if (session == null || !npc.isDead())
		{
			return;
		}
		MonsterStats form = find(npc);
		if (form != null && !form.endsFightOnDeath())
		{
			// A phase that dies on the way, like the Wardens' Obelisk: the fight goes on
			return;
		}
		if (session.boss.equalsIgnoreCase(targetName(npc)))
		{
			markEnded(null);
		}
	}

	/** Remembers a boss name from an earlier kill, so its fights are tracked like known bosses. */
	public void learnBoss(String name)
	{
		if (name != null)
		{
			learnedBosses.add(name.toLowerCase(Locale.ROOT));
		}
	}

	/**
	 * You died. With a team the fight goes on, and the kill still counts if they finish the boss (your
	 * parse just shows the death). Alone, the fight is over: it's kept as a failed kill, to see what went wrong.
	 */
	public void onLocalPlayerDeath()
	{
		if (!isFighting() || session.died)
		{
			return;
		}
		int tick = client.getTickCount();
		flushPending();
		session.addEvent(TimelineEvent.death(tick));
		if (!session.otherPlayers.isEmpty() || session.othersDamage > 0)
		{
			return;
		}
		if (isWorthKeeping(session, tick))
		{
			log.debug("Died alone fighting {}: a failed kill", session.boss);
			session.died = true;
			session.endTick = tick;
			session.finishTick = tick + DEATH_GRACE_TICKS;
		}
		else
		{
			log.debug("Died alone fighting {}: dropping the attempt", session.boss);
			session = null;
			pending = null;
		}
	}

	/**
	 * Whether a fight you died in is kept. Raids only count as full runs, and in the Wilderness another player may have
	 * killed you, which is nobody's business.
	 */
	private boolean isWorthKeeping(FightSession fight, int tick)
	{
		return fight.myDamage > 0 && tick - fight.startTick >= SHORTEST_FAILED_TICKS && isKnownBoss(fight.boss) && !monsters.isRoom(fight.boss)
			&& !RAIDS.contains(fight.category) && !WILDERNESS.equals(fight.category);
	}

	public void onChatMessage(ChatMessageType type, String message)
	{
		// The game sends kill counts as spam to players who have them filtered
		if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.SPAM)
		{
			return;
		}
		String text = Text.removeTags(message);

		String restarted = RaidMessages.parseChallengeStarted(text);
		if (restarted != null && session != null && !session.isEnding() && RaidMessages.roomIsBoss(restarted, session.boss))
		{
			// The room starts again while its fight never ended: the team wiped, and that attempt isn't a kill
			log.debug("{} started again: the last attempt failed, dropping it", restarted);
			session = null;
			pending = null;
		}

		Double duration = DurationParser.fromMessage(text);
		if (duration != null)
		{
			if (session != null && session.isEnding())
			{
				session.officialSeconds = duration;
			}
			else
			{
				earlyDuration = duration;
				earlyDurationTick = client.getTickCount();
			}
		}

		RaidMessages.Split room = RaidMessages.parseSplit(text);
		if (room != null && room.getDuration() != null)
		{
			applyRoomTime(room);
		}

		Matcher matcher = KILL_COUNT.matcher(text);
		if (!matcher.find())
		{
			return;
		}
		String boss = matcher.group(1);
		learnBoss(boss);
		Integer killCount;
		try
		{
			killCount = Integer.parseInt(matcher.group(2).replace(",", ""));
		}
		catch (NumberFormatException e)
		{
			killCount = null;
		}

		int tick = client.getTickCount();
		boolean sameBoss = session != null && session.boss.equalsIgnoreCase(boss);
		if (sameBoss && session.isEnding())
		{
			markEnded(killCount);
		}
		else if (lastRecord != null && !lastRecord.isDied() && lastRecord.getKillCount() == null && lastRecord.getBoss().equalsIgnoreCase(boss)
			&& tick - lastRecordTick <= LATE_MESSAGE_TICKS)
		{
			// The message for a kill we already recorded; the fight going on now is a new one
			lastRecord.setKillCount(killCount);
			if (updateListener != null)
			{
				updateListener.accept(lastRecord);
			}
		}
		else if (sameBoss)
		{
			// Kill count before the boss despawns (most bosses)
			markEnded(killCount);
		}
	}

	/**
	 * A raid room ended with the game's own time ("Challenge complete: Moia. Duration: 2:02"). When the
	 * room is the boss being fought, that time becomes the kill's time, so it matches the in-game timer.
	 */
	private void applyRoomTime(RaidMessages.Split room)
	{
		if (session != null && RaidMessages.roomIsBoss(room.getRoom(), session.boss))
		{
			log.debug("{} takes the game's room time {}s from \"{}\"", session.boss, room.getDuration(), room.getRoom());
			session.officialSeconds = room.getDuration();
			if (!session.isEnding())
			{
				// The room is done: for a puzzle path that's the end of the fight, as no death ends it
				markEnded(null);
				session.officialSeconds = room.getDuration();
			}
		}
		else if (lastRecord != null && lastRecord.getRaid() != null && client.getTickCount() - lastRecordTick <= LATE_MESSAGE_TICKS
			&& RaidMessages.roomIsBoss(room.getRoom(), lastRecord.getBoss()))
		{
			// The room message came after the kill was saved: correct it (raid kills aren't uploaded until the raid ends)
			lastRecord.setDurationSeconds(room.getDuration());
			lastRecord.setOfficialDuration(true);
			lastRecord.setDps(lastRecord.getDamage() / room.getDuration());
			if (updateListener != null)
			{
				updateListener.accept(lastRecord);
			}
		}
	}

	/** Called when a recorded kill gets its kill count late. */
	public void setUpdateListener(Consumer<KillRecord> updateListener)
	{
		this.updateListener = updateListener;
	}

	/**
	 * The fight a hitsplat on {@code boss} belongs to, starting one if needed. Other players' hits can start
	 * a fight (your team may reach the boss first), but only yours end the one you're in.
	 *
	 * @param raidBoss whether {@code boss} is a boss of a raid
	 * @return null when the hitsplat is on something else (an add or minion) while a fight is going on
	 */
	private FightSession sessionFor(String boss, boolean mine, boolean raidBoss, int tick)
	{
		if (session != null && session.isEnding() && (tick > session.endTick || !session.boss.equalsIgnoreCase(boss)))
		{
			// That boss is dead: this hit is on the next one
			if (!mine)
			{
				return null;
			}
			finishKill();
		}
		if (session != null && !session.boss.equalsIgnoreCase(boss))
		{
			if (!isKnownBoss(boss) && isKnownBoss(session.boss) && (session.bossNpc != null || RAIDS.contains(session.category)))
			{
				// An add or minion while the boss is still here (Moia's Undead binders): part of this fight, not a
				// new one, however long it's been since you last hit the boss. In a raid also while the boss is out
				// of sight, as there's nothing else to fight there.
				if (session.bossNpc != null)
				{
					// It also keeps the fight from timing out
					session.lastActivityTick = tick;
				}
				return null;
			}
			if (!isSwitch(boss, mine, raidBoss, tick))
			{
				return null;
			}
			log.debug("Switched from {} to {}, dropping the old fight", session.boss, boss);
			session = null;
			pending = null;
		}
		if (session == null)
		{
			session = new FightSession(boss, tick, System.currentTimeMillis());
			if (monsters.isKnownBoss(boss))
			{
				session.live = LiveFight.start(client, boss);
				if (startListener != null && !raidBoss)
				{
					// A raid's fights go with the raid
					startListener.accept(session.live);
				}
			}
			pendingAdds.clear();
			positions.reset();
			arena.reset();
			looks.reset();
			resetScenery();
			positionsPending = true;
			xpSplit.newFight();
			TimelineEvent gear = recorder.gearSnapshot(tick);
			gear.setBonuses(bonuses(capture.capture()));
			session.addEvent(gear);
		}
		return session;
	}

	/** Whether a hit on another boss means the fight going on is over. */
	private boolean isSwitch(String boss, boolean mine, boolean raidBoss, int tick)
	{
		if (raidBoss && !isKnownBoss(session.boss))
		{
			// You started on an add (an Inert Guardian): the boss's fight starts with your team's first hit on it
			return true;
		}
		if (!session.joined)
		{
			// So far only other players fought this one
			return mine || tick - session.lastActivityTick > SWITCH_TARGET_TICKS;
		}
		return mine && ((isKnownBoss(boss) && !isKnownBoss(session.boss))
			|| tick - session.lastMyHitTick > SWITCH_TARGET_TICKS);
	}

	/** Called when a fight with a boss outside raids starts. */
	public void setStartListener(Consumer<LiveFight> startListener)
	{
		this.startListener = startListener;
	}

	/** Called with the raid name whenever a raid boss is hit. */
	public void setRaidListener(Consumer<String> raidListener)
	{
		this.raidListener = raidListener;
	}

	/** The difficulty a kill is ranked in, e.g. "Hard mode" or "Awakened"; null for bosses with only one. */
	private String modeOf(FightSession fight)
	{
		if (RaidMessages.COX.equals(fight.category))
		{
			return client.getVarbitValue(VarbitID.RAIDS_CHALLENGE_MODE) == 1 ? "Challenge Mode" : "Normal mode";
		}
		String mode = fight.mode();
		// Awakened DT2 bosses use the normal NPC ids; their hitpoints give them away. The damage they took says
		// about the same when the game's bar is off, but it's more for one that heals (Vardorvis)
		return mode != null ? mode
			: monsters.inferMode(fight.boss, fight.bossHitpoints > 0 ? fight.bossHitpoints : fight.hitpointsByDamage());
	}

	/** Bosses in the stats table and any name seen in a kill count message. */
	private boolean isKnownBoss(String name)
	{
		return monsters.isKnownBoss(name) || learnedBosses.contains(name.toLowerCase(Locale.ROOT));
	}

	/** The name fights are grouped by: the table's boss name, or the NPC's own name. */
	private String targetName(NPC npc)
	{
		String encounter = monsters.encounterOf(npc.getId(), npc.getName());
		if (encounter != null)
		{
			return encounter;
		}
		return ownName(npc);
	}

	private static String ownName(NPC npc)
	{
		String name = npc.getName();
		return name == null || name.isEmpty() || "null".equals(name) ? null : Text.removeTags(name);
	}

	private void record(List<TimelineEvent> events)
	{
		if (session != null)
		{
			for (TimelineEvent event : events)
			{
				session.addEvent(event);
			}
		}
	}

	private void markEnded(Integer killCount)
	{
		int tick = client.getTickCount();
		if (session.died)
		{
			if (killCount == null)
			{
				return;
			}
			// The game counts it as a kill: the boss died with you, or right after
			session.died = false;
			session.endTick = null;
		}
		if (session.endTick == null)
		{
			session.endTick = tick;
			session.finishTick = tick + (killCount != null ? KILL_COUNT_GRACE_TICKS : DEATH_GRACE_TICKS);
			if (earlyDuration != null && tick - earlyDurationTick <= MESSAGE_WINDOW_TICKS)
			{
				session.officialSeconds = earlyDuration;
			}
			earlyDuration = null;
		}
		else if (killCount != null)
		{
			session.finishTick = Math.min(session.finishTick, tick + KILL_COUNT_GRACE_TICKS);
		}
		if (killCount != null)
		{
			session.killCount = killCount;
		}
	}

	private void finishKill()
	{
		flushPending();
		flushAdds(Integer.MAX_VALUE);
		FightSession finished = session;
		session = null;
		if (finished == null)
		{
			return;
		}
		if (finished.killCount == null && !isKnownBoss(finished.boss))
		{
			// No kill count and not in our table: a regular monster, not a boss
			log.debug("{} died without a kill count; not a boss, not recorded", finished.boss);
			return;
		}

		// Attacks still waiting for the XP per damage: a short fight uses the boss table's bonus
		for (XpSplit.Split late : xpSplit.flush())
		{
			finished.addEvent(onNpc(TimelineEvent.hit(late.tick, new ArrayList<>(late.hitsplats), null, null, false), late.npcIndex));
		}
		explainXp(finished);
		if (!finished.died)
		{
			finished.noteEmptyBars();
		}

		String mode = modeOf(finished);
		finished.score(scorer, mode);
		KillRecord record = finished.toRecord();
		record.setMode(mode);
		record.setRaid(RAIDS.contains(finished.category) ? finished.category : null);
		record.setRaidLevel(RaidMessages.TOA.equals(finished.category) ? client.getVarbitValue(VarbitID.TOA_CLIENT_RAID_LEVEL) : null);
		record.setWilderness(WILDERNESS.equals(finished.category));
		record.setRoom(monsters.isRoom(finished.boss));
		if (log.isDebugEnabled())
		{
			StringBuilder types = new StringBuilder();
			finished.hitsplatTypes.forEach((type, seen) ->
				types.append(' ').append(type).append('=').append(seen[0]).append('/').append(seen[1]));
			log.debug("{} {}: {} attacks matched, {} other players, hitsplat type=count/total:{}", finished.boss,
				finished.died ? "failed kill" : "kill", finished.attackCount(), finished.otherPlayers.size(), types);
			log.debug("{} kill record {}", finished.boss, record);
		}
		lastRecord = record;
		lastRecordTick = client.getTickCount();
		killedNpc = finished.bossNpc;
		onKill.accept(record);
	}

	private void flushPending()
	{
		HitGroup group = pending;
		pending = null;
		if (group == null || session == null)
		{
			return;
		}

		AttackSnapshot snapshot = takeSnapshotFor(group);
		if (snapshot == null && lastMatchedContinues && lastMatched != null && lastMatched.tick == group.tick - 1
			&& lastMatched.npcIndex == group.npcIndex)
		{
			// The second pair of a claws special: part of the same attack (its timeline event shares the list)
			lastMatched.hitsplats.addAll(group.hitsplats);
			lastMatchedContinues = false;
			log.debug("Hitsplats {} on {} at tick {} join the claws special a tick earlier", group.hitsplats, group.name, group.tick);
			return;
		}
		lastMatchedContinues = false;
		if (snapshot == null)
		{
			log.debug("Hitsplats {} on {} at tick {} match no attack; counted as damage only", group.hitsplats,
				group.name, group.tick);
			session.addEvent(group.event(group.hitsplats, false));
			return;
		}

		// Hitsplats on the same tick that the attack's XP doesn't explain (a thrall, recoil) aren't its own
		CombatStyle style = snapshot.loadout.getStyle();
		List<Integer> notMine = Collections.emptyList();
		int xp = 0;
		if (style != null)
		{
			xp = xpSplit.claim(snapshot.tick, style.getType());
			boolean learn = !snapshot.special && !snapshot.loadout.weaponContains("chinchompa", "venatorbow");
			notMine = xpSplit.splitOff(group.hitsplats, xp, style.getType(), learn, group.tick, group.npcIndex);
			if (!notMine.isEmpty())
			{
				log.debug("Hitsplats {} on {} at tick {} aren't from the attack: its {} XP only explains {}", notMine,
					group.name, group.tick, xp, group.hitsplats);
			}
		}

		lastMatched = group;
		lastMatchedContinues = snapshot.hitsOverTwoTicks();

		TimelineEvent attack = attackEvent(snapshot);
		if (xp > 0)
		{
			attack.setXp(xp);
		}
		if (snapshot.early)
		{
			// It was an attack after all: the time to the next one counts from here
			lastAccepted = lastAccepted == null || lastAccepted.tick < snapshot.tick ? snapshot : lastAccepted;
		}
		else if (!snapshot.special && (xp > 0 || !xpSplit.givesXp()))
		{
			swings.computeIfAbsent(snapshot.loadout.getWeaponKey(), w -> new HashSet<>()).add(snapshot.animation);
		}
		TimelineEvent hit = group.event(group.hitsplats, true);
		// Which NPC it hit, so the replay draws it there (an encounter can have several, like Bork and the Smorks)
		session.addEvent(onNpc(attack, group.npcIndex));
		session.addEvent(hit);
		session.add(TrackedAttack.builder()
			.loadout(snapshot.loadout)
			.special(snapshot.special)
			.stats(group.stats)
			.npcName(group.npcName)
			.hpFraction(group.hpFraction)
			.options(options.get().toBuilder().targetHitpoints(group.hitpoints).flatArmour(group.armour).build())
			.unmodelled(group.stunned ? "stunned: no armour, and melee can't miss"
				: group.shielded ? "he takes less damage during this attack, or none" : null)
			.protection(snapshot.protection)
			.hitsplats(group.hitsplats)
			.attack(attack)
			.hit(hit)
			.build());
		if (!notMine.isEmpty())
		{
			session.addEvent(group.event(new ArrayList<>(notMine), false));
		}
		// Attacks from before the XP per damage was known can be checked now; their hit events share the lists
		for (XpSplit.Split late : xpSplit.catchUp())
		{
			log.debug("Hitsplats {} on {} at tick {} weren't from the attack, now that its XP can be checked",
				late.hitsplats, group.name, late.tick);
			session.addEvent(onNpc(TimelineEvent.hit(late.tick, new ArrayList<>(late.hitsplats), null, null, false), late.npcIndex));
		}
		log.debug("{} tick {} (attack tick {}): hitsplats {} | {} {} | special {} | xp {}", group.name, group.tick, snapshot.tick,
			group.hitsplats, snapshot.loadout.getWeaponName(), style == null ? "?" : style.describe(), snapshot.special, xp);
	}

	private static TimelineEvent attackEvent(AttackSnapshot snapshot)
	{
		Loadout loadout = snapshot.loadout;
		CombatStyle style = loadout.getStyle();
		TimelineEvent attack = TimelineEvent.attack(snapshot.tick, loadout.getWeaponName(),
			style == null ? null : style.describe(), snapshot.special);
		attack.setSpeed(loadout.getAttackSpeed() > 0 ? loadout.getAttackSpeed() : null);
		return attack;
	}

	/** Notes on every attack how much damage its XP stands for, at the fight's XP per damage. */
	private void explainXp(FightSession fight)
	{
		for (TrackedAttack attack : fight.trackedAttacks())
		{
			TimelineEvent event = attack.getAttack();
			if (event.getXp() == null)
			{
				continue;
			}
			Double rate = xpSplit.bestXpPerDamage(attack.getLoadout().getStyle().getType());
			if (rate != null && rate > 0)
			{
				event.setXpDamage((int) Math.round(event.getXp() / rate));
			}
		}
	}

	/** Notes on a hit or attack event which NPC (by its index in the scene) it landed on. */
	private static TimelineEvent onNpc(TimelineEvent event, int npcIndex)
	{
		if (npcIndex >= 0)
		{
			event.setIndex(npcIndex);
		}
		return event;
	}

	/** Oldest snapshot that could have produced these hitsplats; stale ones are dropped. */
	private AttackSnapshot takeSnapshotFor(HitGroup group)
	{
		int hitTick = group.tick;
		Iterator<AttackSnapshot> it = snapshots.iterator();
		while (it.hasNext())
		{
			AttackSnapshot snapshot = it.next();
			if (snapshot.tick < hitTick - MAX_HIT_DELAY_TICKS)
			{
				it.remove();
				continue;
			}
			if (snapshot.earliestHitTick() > hitTick)
			{
				return null;
			}
			if (!snapshot.canHit(group.npcIndex))
			{
				// A thrall or recoil on something else than you attacked
				continue;
			}
			if (!reachedBoss(snapshot, group) || (snapshot.early && !isEarlyAttack(snapshot, group)))
			{
				continue;
			}
			if (isFlinch(snapshot) && !xpSplit.canBeWithoutXp(group.hitsplats))
			{
				continue;
			}
			if (snapshot.xpTellsItsHits()
				&& !xpSplit.canBeFrom(snapshot.tick, snapshot.loadout.getStyle().getType(), group.hitsplats))
			{
				continue;
			}
			AttackSnapshot better = betterFit(snapshot, group);
			if (better != null)
			{
				// It never landed (the boss changed form), and neither did those between them
				snapshots.removeIf(s -> s.tick <= better.tick && s.canHit(group.npcIndex));
				return better;
			}
			it.remove();
			return snapshot;
		}
		return null;
	}

	/** Whether a swing that came sooner than the weapon's speed allows was an attack, and did this damage. */
	private boolean isEarlyAttack(AttackSnapshot snapshot, HitGroup group)
	{
		return wasAttack(snapshot) && xpSplit.canBeFrom(snapshot.tick, snapshot.loadout.getStyle().getType(), group.hitsplats);
	}

	/** Whether an animation was an attack: a special, one that gave XP, or one this weapon's attacks have. */
	private boolean wasAttack(AttackSnapshot snapshot)
	{
		CombatStyle style = snapshot.loadout.getStyle();
		return style != null && (snapshot.special || xpSplit.gainedOn(snapshot.tick, style.getType())
			|| swings.getOrDefault(snapshot.loadout.getWeaponKey(), Collections.emptySet()).contains(snapshot.animation));
	}

	/** Whether an animation looks like no attack: it gave no XP, and this weapon's attacks look different. */
	private boolean isFlinch(AttackSnapshot snapshot)
	{
		return !snapshot.early && snapshot.loadout.getStyle() != null && !wasAttack(snapshot)
			&& swings.containsKey(snapshot.loadout.getWeaponKey());
	}

	/**
	 * A later attack that these hitsplats are more likely from: this one may be a flinch just before it, or an attack
	 * that never landed. The next one would give its hits to it, and so would every attack after that.
	 */
	private AttackSnapshot betterFit(AttackSnapshot snapshot, HitGroup group)
	{
		if (snapshot.special || snapshot.loadout.getStyle() == null)
		{
			return null;
		}
		boolean flinch = isFlinch(snapshot);
		boolean neverLanded = snapshot.xpTellsItsHits()
			&& !xpSplit.explains(snapshot.tick, snapshot.loadout.getStyle().getType(), group.hitsplats);
		for (AttackSnapshot later : snapshots)
		{
			if (later.tick <= snapshot.tick || later.earliestHitTick() > group.tick || later.loadout.getStyle() == null
				|| !later.canHit(group.npcIndex))
			{
				continue;
			}
			CombatType type = later.loadout.getStyle().getType();
			if ((flinch && wasAttack(later) && xpSplit.canBeFrom(later.tick, type, group.hitsplats))
				|| (neverLanded && !later.special && later.xpTellsItsHits() && xpSplit.explains(later.tick, type, group.hitsplats)))
			{
				return later;
			}
		}
		return null;
	}

	/** Whether an attack aimed at something else (a venator bow's, at an add) also did what landed on the boss. */
	private boolean reachedBoss(AttackSnapshot snapshot, HitGroup group)
	{
		CombatStyle style = snapshot.loadout.getStyle();
		if (snapshot.target == null || snapshot.target.getIndex() == group.npcIndex || style == null)
		{
			return true;
		}
		int onAdds = 0;
		for (int damage : addDamage.subMap(snapshot.earliestHitTick(), true, group.tick + 1, true).values())
		{
			onAdds += damage;
		}
		return xpSplit.reachedBoss(snapshot.tick, style.getType(), group.hitsplats, onAdds,
			client.getVarbitValue(VarbitID.ARCEUUS_RESURRECTION_ACTIVE) == 1);
	}

	/** Equipment bonuses added up, with the ammo the weapon fires. */
	private static Map<String, Integer> bonuses(Loadout loadout)
	{
		Map<String, Integer> bonuses = new LinkedHashMap<>();
		bonuses.put("Stab", loadout.getStabBonus());
		bonuses.put("Slash", loadout.getSlashBonus());
		bonuses.put("Crush", loadout.getCrushBonus());
		bonuses.put("Magic", loadout.getMagicBonus());
		bonuses.put("Ranged", loadout.getRangedBonus() + loadout.getAmmoRangedBonus());
		bonuses.put("Melee strength", loadout.getStrengthBonus());
		bonuses.put("Ranged strength", loadout.getRangedStrengthBonus() + loadout.getAmmoRangedStrengthBonus());
		bonuses.put("Magic damage %", (int) Math.round(loadout.getMagicDamagePercent()));
		return bonuses;
	}

	private MonsterStats find(NPC npc)
	{
		MonsterStats stats = monsters.find(npc.getId(), npc.getName());
		MonsterStats shouted = session == null ? null : session.shouted.get(npc.getIndex());
		return shouted != null && stats != null && stats.getIds()[0] == shouted.getIds()[0] ? shouted : stats;
	}

	/**
	 * The part of its hitpoints an NPC has left, between 0 and 1, or null when the game doesn't show it. The bar
	 * over its head isn't always its hitpoints, so an empty one is checked with the boss's bar on top of the screen.
	 */
	private Double hpFraction(NPC npc)
	{
		int ratio = npc.getHealthRatio();
		int scale = npc.getHealthScale();
		boolean shown = ratio >= 0 && scale > 0;
		if (shown && ratio > 0)
		{
			return ratio / (double) scale;
		}
		if (isOnHealthHud(npc))
		{
			double left = client.getVarbitValue(VarbitID.HPBAR_HUD_HP) / (double) client.getVarbitValue(VarbitID.HPBAR_HUD_BASEHP);
			return Math.max(0, Math.min(1, left));
		}
		return shown ? 0.0 : null;
	}

	private boolean isOnHealthHud(NPC npc)
	{
		return client.getVarpValue(VarPlayerID.HPBAR_HUD_NPC) == npc.getId() && client.getVarbitValue(VarbitID.HPBAR_HUD_BASEHP) > 0;
	}

	/** Hitsplats a boss gives its shield instead of its hitpoints (Kephri's): the game colours those cyan. */
	private static boolean isOnShield(int hitsplatType)
	{
		return hitsplatType == HitsplatID.DAMAGE_ME_CYAN || hitsplatType == HitsplatID.DAMAGE_MAX_ME_CYAN;
	}

	private static final class HitGroup
	{
		final int tick;
		final int npcIndex;
		final String npcName;
		/** The fight's name, which can differ from the NPC's. */
		final String name;
		final boolean shield;
		/** Null for bosses missing from the stats table. */
		final MonsterStats stats;
		/** What's left of the hitpoints that decide its defence, between 0 and 1. */
		double hpFraction = 1;
		Integer hitpoints;
		Integer armour;
		boolean stunned;
		boolean shielded;
		final List<Integer> hitsplats = new ArrayList<>();

		HitGroup(int tick, NPC npc, String name, MonsterStats stats, boolean shield)
		{
			this.tick = tick;
			this.npcIndex = npc.getIndex();
			this.npcName = ownName(npc);
			this.name = name;
			this.stats = stats;
			this.shield = shield;
		}

		/** The timeline's event for hitsplats of this group. */
		TimelineEvent event(List<Integer> hits, boolean matched)
		{
			TimelineEvent event = onNpc(TimelineEvent.hit(tick, hits, null, null, matched), npcIndex);
			event.setShield(shield ? Boolean.TRUE : null);
			return event;
		}
	}
}

package com.runeparser.replay;

import com.runeparser.track.DurationParser;
import com.runeparser.track.KillRecord;
import com.runeparser.track.LookEvent;
import com.runeparser.track.Scenery;
import com.runeparser.track.Tally;
import com.runeparser.track.TimelineEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import lombok.Getter;
import net.runelite.api.gameval.NpcID;

/** A saved kill, sorted out for watching: who stood where, what was in the air, and how you were doing on any tick. */
public final class Replay
{
	/** How long an effect stays lit on its tiles, in ticks. */
	static final int EFFECT_TICKS = 3;
	/** The tiles an axe flies in a tick. */
	private static final int AXE_STEP = 2;
	/** No graphic goes on for longer than this. */
	static final int LONGEST_GRAPHIC = 50;
	/** No attack of yours takes more ticks to land. */
	private static final int LONGEST_FLIGHT = 6;
	/** No boss heals this much of its hitpoints, in percent, but for its next phase. */
	private static final int NEXT_PHASE = 20;

	@Getter
	private final String title;
	@Getter
	private final int start;
	@Getter
	private final int end;
	@Getter
	private final boolean threeD;

	final Mover you = new Mover(null);
	final List<Mover> npcs = new ArrayList<>();
	final List<Missile> missiles = new ArrayList<>();
	final List<Shot> shots = new ArrayList<>();
	/** The index of the NPC you hit most: the boss. Null when nothing says which one it is. */
	final Integer boss;

	/** What appeared on the floor. */
	final List<Graphic> graphics = new ArrayList<>();
	/** What started to glow on somebody. */
	final List<Glow> glows = new ArrayList<>();
	/** How you were doing. */
	final Condition condition;
	/** What is worth another look. */
	final Review review;

	private final List<Room> rooms = new ArrayList<>();
	private final List<Place> places = new ArrayList<>();
	/** The tiles effects appeared on, by tick. */
	private final Map<Integer, Set<Tile>> effects = new HashMap<>();
	private final Map<Integer, List<TimelineEvent>> byTick = new HashMap<>();
	private final Set<Integer> bosses = new HashSet<>();
	private final Map<Integer, TreeMap<Integer, Integer>> health = new HashMap<>();
	/** Older kills didn't record whose health it was. */
	private final TreeMap<Integer, Integer> namelessHealth = new TreeMap<>();
	/** Each time somebody lowered the boss's defence. */
	private final TreeMap<Integer, TimelineEvent> defence = new TreeMap<>();
	/** The attack each of your hits came from. */
	private final Map<TimelineEvent, TimelineEvent> attacks = new IdentityHashMap<>();

	/** Something fired at you: at your tile, or at one next to it. */
	static final class Missile
	{
		final TimelineEvent event;
		final int from;
		int to;

		/** What it hits with: "magic", "ranged" or "melee", or null when that isn't known. */
		String style()
		{
			String known = Review.styleOf(event.getProjectile());
			return known != null ? known : event.getStyle();
		}

		Missile(TimelineEvent event)
		{
			this.event = event;
			from = event.getTick();
			to = from + Math.max(1, event.getFlight() == null ? 0 : event.getFlight());
		}
	}

	/** Something on the floor from a tick on. */
	static final class Graphic
	{
		final int id;
		final int from;
		final Tile tile;

		Graphic(int id, int from, Tile tile)
		{
			this.id = id;
			this.from = from;
			this.tile = tile;
		}
	}

	/** Something on you or an NPC from a tick on, such as a spell that hits. */
	static final class Glow
	{
		final int id;
		final int from;
		/** Over the floor, in 128ths of a tile. */
		final int height;
		final Mover on;

		Glow(int id, int from, int height, Mover on)
		{
			this.id = id;
			this.from = from;
			this.height = height;
			this.on = on;
		}
	}

	/** The real room, from a tick on. */
	private static final class Place
	{
		final int tick;
		final Landscape landscape;

		Place(int tick, Landscape landscape)
		{
			this.tick = tick;
			this.landscape = landscape;
		}
	}

	/** An attack of yours, from the tick you made it until its hit lands. */
	static final class Shot
	{
		final boolean melee;
		final boolean special;
		final Integer target;
		final int from;
		final int to;

		Shot(TimelineEvent attack, int landed)
		{
			String style = attack.getStyle() == null ? "" : attack.getStyle().toLowerCase(Locale.ROOT);
			melee = style.startsWith("stab") || style.startsWith("slash") || style.startsWith("crush");
			special = Boolean.TRUE.equals(attack.getSpecial());
			target = attack.getIndex();
			from = attack.getTick();
			to = Math.max(from + 1, landed);
		}
	}

	public static final class Tile
	{
		final int x;
		final int y;

		Tile(int x, int y)
		{
			this.x = x;
			this.y = y;
		}

		@Override
		public boolean equals(Object other)
		{
			return other instanceof Tile && ((Tile) other).x == x && ((Tile) other).y == y;
		}

		@Override
		public int hashCode()
		{
			return 31 * x + y;
		}
	}

	/**
	 * @param timeline what happened, as saved with the kill
	 * @param looks what everyone looked like; empty for a kill from before that was recorded, which has no 3D view
	 * @param sceneries the rooms the looks name; without one, there's a plain floor and low walls
	 */
	public Replay(KillRecord kill, List<TimelineEvent> timeline, List<LookEvent> looks, Map<String, Scenery> sceneries)
	{
		title = kill.getBoss() + (kill.getKillCount() == null ? "" : " #" + kill.getKillCount()) + "  "
			+ DurationParser.format(kill.getDurationSeconds()) + (kill.isDied() ? "  (you died)" : "");
		List<TimelineEvent> events = new ArrayList<>(timeline);
		events.sort(Comparator.comparingInt(TimelineEvent::getTick));
		Map<Integer, Mover> here = new HashMap<>();
		int leadIn = addLeadIn(looks, here);
		start = events.isEmpty() ? 0 : Math.min(leadIn, events.get(0).getTick());
		end = events.isEmpty() ? 0 : Math.max(start, events.get(events.size() - 1).getTick());

		Map<Integer, Integer> hits = new HashMap<>();
		for (TimelineEvent event : events)
		{
			byTick.computeIfAbsent(event.getTick(), tick -> new ArrayList<>()).add(event);
			add(event, here, hits);
		}
		bosses.addAll(hits.keySet());
		boss = hits.isEmpty() ? guessBoss(kill.getBoss())
			: Collections.max(hits.entrySet(), Map.Entry.comparingByValue()).getKey();
		completeHealth(events, kill.isDied());
		addDefence(events);
		throwAxes();
		addShots(events);
		shareFlights();
		addLooks(looks);
		addPlaces(looks, sceneries);
		condition = new Condition(events, you.looks);
		// Alone in a raid, damage that isn't yours came from the room itself. The kill only says it was solo once the raid is done
		boolean solo = kill.isSolo() || kill.getRaid() != null && kill.getTeamSize() == 1;
		review = new Review(events, this, solo, kill.getDps());
		// Without your own clothes there's nobody to show
		threeD = hasTiles() && you.looks.stream().anyMatch(look -> look.getEquipment() != null);
	}

	/** What a kill cost you, for when nobody is going to watch it. */
	public static Tally tallyOf(KillRecord kill, List<TimelineEvent> timeline)
	{
		return new Replay(kill, timeline, Collections.emptyList(), Collections.emptyMap()).getTally();
	}

	public Tally getTally()
	{
		return review.tally();
	}

	/** Whether the kill has a map: not in the Wilderness, and not from before positions were recorded. */
	public boolean hasTiles()
	{
		return !you.steps.isEmpty();
	}

	private void add(TimelineEvent event, Map<Integer, Mover> here, Map<Integer, Integer> hits)
	{
		int tick = event.getTick();
		switch (event.getType())
		{
			case TimelineEvent.POSITION:
				you.stand(tick, event.getX(), event.getY());
				break;
			case TimelineEvent.NPC:
				addNpc(event, here);
				break;
			case TimelineEvent.ARENA:
				Room room = Room.of(event);
				if (room != null)
				{
					rooms.add(room);
				}
				break;
			case TimelineEvent.EFFECT:
				addEffect(event);
				break;
			case TimelineEvent.MISSILE:
				missiles.add(new Missile(event));
				break;
			case TimelineEvent.HIT:
				if (event.getIndex() != null)
				{
					hits.merge(event.getIndex(), 1, Integer::sum);
				}
				break;
			case TimelineEvent.HP:
				if (event.getPercent() != null)
				{
					(event.getIndex() == null ? namelessHealth : health.computeIfAbsent(event.getIndex(), index -> new TreeMap<>()))
						.put(tick, event.getPercent());
				}
				break;
			default:
				break;
		}
	}

	private Mover appear(Integer index)
	{
		Mover npc = new Mover(index);
		npcs.add(npc);
		return npc;
	}

	/**
	 * Where you and the boss stood before the fight, as the timeline only starts with it.
	 *
	 * @return the tick that starts with
	 */
	private int addLeadIn(List<LookEvent> looks, Map<Integer, Mover> here)
	{
		for (LookEvent look : looks)
		{
			int[] at = look.getAt();
			if (at != null && at.length == 3)
			{
				Mover mover = look.getIndex() == null ? you : here.computeIfAbsent(look.getIndex(), this::appear);
				mover.stand(look.getTick(), at[0], at[1]);
				mover.size = Math.max(1, at[2]);
			}
		}
		return you.steps.isEmpty() ? 0 : Math.max(-LookEvent.LEAD_IN, Math.min(0, you.steps.get(0).tick));
	}

	/** The game's bar says nothing before the first hit, and is gone with the last: it was full before, and empty after. */
	private void completeHealth(List<TimelineEvent> events, boolean died)
	{
		if (bosses.size() == 1 && !namelessHealth.isEmpty())
		{
			// There's only one it can be of
			health.putIfAbsent(boss, namelessHealth);
		}
		for (Integer index : bosses)
		{
			TreeMap<Integer, Integer> readings = health.get(index);
			if (readings != null && readings.firstKey() > start)
			{
				readings.put(start, 100);
			}
		}
		if (died)
		{
			return;
		}
		for (int i = events.size() - 1; i >= 0; i--)
		{
			TimelineEvent event = events.get(i);
			if (TimelineEvent.HIT.equals(event.getType()) && event.getIndex() != null)
			{
				TreeMap<Integer, Integer> readings = health.get(event.getIndex());
				if (readings != null)
				{
					readings.tailMap(event.getTick(), true).clear();
					readings.put(event.getTick(), 0);
				}
				return;
			}
		}
	}

	/** What lowered the boss's defence. Its health going up again is its next phase, and that can start with all of it. */
	private void addDefence(List<TimelineEvent> events)
	{
		TreeMap<Integer, Integer> readings = health.get(boss);
		if (readings == null)
		{
			return;
		}
		int lowest = 100;
		for (int tick = start; tick <= end; tick++)
		{
			int left = value(readings, tick);
			if (left >= lowest + NEXT_PHASE)
			{
				defence.put(tick, null);
				lowest = left;
			}
			lowest = Math.min(lowest, left);
			for (TimelineEvent event : eventsAt(tick))
			{
				if (TimelineEvent.DEFENCE.equals(event.getType()) && event.getLevel() != null && boss.equals(event.getIndex()))
				{
					defence.put(tick, event);
				}
			}
		}
	}

	private void addNpc(TimelineEvent event, Map<Integer, Mover> here)
	{
		if (event.getIndex() == null)
		{
			return;
		}
		if (Boolean.FALSE.equals(event.getOn()))
		{
			// The game gives its index to the next NPC, so what comes after this is another one
			Mover left = here.remove(event.getIndex());
			if (left != null)
			{
				left.gone = event.getTick();
			}
			return;
		}
		Mover npc = here.computeIfAbsent(event.getIndex(), this::appear);
		if (npc.id == null)
		{
			npc.id = event.getId();
		}
		if (event.getName() != null && !"null".equals(event.getName()))
		{
			npc.name = event.getName();
		}
		if (event.getSize() != null)
		{
			npc.size = Math.max(1, event.getSize());
		}
		String hazard = hazardName(event.getId());
		if (hazard != null)
		{
			// The game has no names for these
			npc.name = hazard;
			npc.hazard = true;
		}
		if (event.getX() != null && event.getY() != null)
		{
			npc.stand(event.getTick(), event.getX(), event.getY());
		}
	}

	/**
	 * Vardorvis' axes are two NPCs each: one that is held and swung back, and once that's gone one that flies, already two
	 * tiles on its way. Here it leaves from where it was held.
	 */
	private void throwAxes()
	{
		for (Mover axe : npcs)
		{
			if (!Objects.equals(axe.id, NpcID.VARDORVIS_AXE) || axe.steps.isEmpty())
			{
				continue;
			}
			Mover.Step first = axe.steps.get(0);
			for (Mover held : npcs)
			{
				Mover.Step from = held.steps.isEmpty() ? null : held.steps.get(held.steps.size() - 1);
				if (from != null && Objects.equals(held.id, NpcID.VARDORVIS_BIG_TENTACLE) && Objects.equals(held.gone, first.tick)
					&& Math.abs(from.x - first.x) <= AXE_STEP && Math.abs(from.y - first.y) <= AXE_STEP)
				{
					axe.from = from;
					break;
				}
			}
		}
	}

	private static String hazardName(Integer id)
	{
		if (id == null)
		{
			return null;
		}
		switch (id)
		{
			case NpcID.VARDORVIS_BIG_TENTACLE:
			case NpcID.VARDORVIS_AXE:
				return "Swinging axe";
			case NpcID.VARDORVIS_HEAD_TENTACLE:
				return "Vardorvis' Head";
			default:
				return null;
		}
	}

	private void addEffect(TimelineEvent event)
	{
		Set<Tile> tiles = effects.computeIfAbsent(event.getTick(), tick -> new HashSet<>());
		List<Integer> pairs = event.getTiles();
		if (pairs != null && pairs.size() >= 2)
		{
			for (int i = 0; i + 1 < pairs.size(); i += 2)
			{
				addGraphic(event, tiles, new Tile(pairs.get(i), pairs.get(i + 1)));
			}
		}
		else if (event.getX() != null && event.getY() != null)
		{
			addGraphic(event, tiles, new Tile(event.getX(), event.getY()));
		}
	}

	private void addGraphic(TimelineEvent event, Set<Tile> lit, Tile tile)
	{
		// The same one twice in the same place looks like one
		if (lit.add(tile) || event.getGraphic() != null)
		{
			graphics.add(new Graphic(event.getGraphic() == null ? -1 : event.getGraphic(), event.getTick(), tile));
		}
	}

	/** Older kills don't say what each hit landed on: then it's the one with the boss's name, or the first there was. */
	private Integer guessBoss(String name)
	{
		for (Mover npc : npcs)
		{
			if (npc.name != null && npc.name.equalsIgnoreCase(name))
			{
				bosses.add(npc.index);
				return npc.index;
			}
		}
		return npcs.isEmpty() ? null : npcs.get(0).index;
	}

	/** Each attack goes with the first of your hits after it that no earlier attack has. */
	private void addShots(List<TimelineEvent> events)
	{
		List<TimelineEvent> landed = new ArrayList<>();
		for (TimelineEvent event : events)
		{
			if (TimelineEvent.HIT.equals(event.getType()) && Boolean.TRUE.equals(event.getMatched()))
			{
				landed.add(event);
			}
		}
		int next = 0;
		for (TimelineEvent event : events)
		{
			if (!TimelineEvent.ATTACK.equals(event.getType()))
			{
				continue;
			}
			while (next < landed.size() && landed.get(next).getTick() < event.getTick())
			{
				next++;
			}
			TimelineEvent hit = next < landed.size() && landed.get(next).getTick() <= event.getTick() + LONGEST_FLIGHT ? landed.get(next++) : null;
			if (hit != null)
			{
				attacks.put(hit, event);
			}
			shots.add(new Shot(event, hit == null ? event.getTick() + 1 : hit.getTick()));
		}
	}

	/** Fills in what didn't change since the look before, and gives each its NPC. */
	private void addLooks(List<LookEvent> looks)
	{
		Map<Mover, LookEvent> last = new LinkedHashMap<>();
		for (LookEvent look : looks)
		{
			Mover mover = look.getIndex() == null ? you : npcAt(look.getIndex(), look.getTick());
			if (mover == null)
			{
				continue;
			}
			LookEvent whole = look.after(last.get(mover));
			last.put(mover, whole);
			mover.looks.add(whole);
			int[] glowing = look.getGlows();
			for (int i = 0; glowing != null && i + 1 < glowing.length; i += 2)
			{
				glows.add(new Glow(glowing[i], look.getTick(), glowing[i + 1], mover));
			}
		}
	}

	private void addPlaces(List<LookEvent> looks, Map<String, Scenery> sceneries)
	{
		for (LookEvent look : looks)
		{
			LookEvent.Place place = look.getPlace();
			Scenery scenery = place == null ? null : sceneries.get(place.getRoom());
			if (scenery != null)
			{
				places.add(new Place(look.getTick(), new Landscape(scenery, place.getX(), place.getY())));
			}
		}
	}

	/**
	 * Some shots are two in one: what you see, which the game says is there right away, and with it something you can't
	 * see that takes the real time.
	 */
	private void shareFlights()
	{
		for (Missile missile : missiles)
		{
			TimelineEvent event = missile.event;
			if (event.getFlight() != null && event.getFlight() > 0)
			{
				continue;
			}
			for (Missile other : missiles)
			{
				if (other.from == missile.from && Objects.equals(other.event.getX(), event.getX())
					&& Objects.equals(other.event.getY(), event.getY()) && Objects.equals(other.event.getIndex(), event.getIndex()))
				{
					missile.to = Math.max(missile.to, other.to);
				}
			}
		}
	}

	/** The real room at a moment, or null when it wasn't recorded. */
	Landscape landscapeAt(double tick)
	{
		Place found = places.isEmpty() ? null : places.get(0);
		for (Place place : places)
		{
			if (place.tick <= tick)
			{
				found = place;
			}
		}
		return found == null ? null : found.landscape;
	}

	/** The NPC that had an index on a tick. */
	Mover npcAt(Integer index, double tick)
	{
		for (Mover npc : npcs)
		{
			if (npc.index.equals(index) && npc.isHere(tick))
			{
				return npc;
			}
		}
		return null;
	}

	Room roomAt(double tick)
	{
		Room found = rooms.isEmpty() ? null : rooms.get(0);
		for (Room room : rooms)
		{
			if (room.tick <= tick)
			{
				found = room;
			}
		}
		return found;
	}

	List<Room> rooms()
	{
		return rooms;
	}

	/** How brightly effects light up each tile at a moment, between 0 and 1. */
	Map<Tile, Double> effectsAt(double tick)
	{
		Map<Tile, Double> lit = new HashMap<>();
		int now = (int) Math.floor(tick);
		for (int from = now; from > now - EFFECT_TICKS - 1; from--)
		{
			double strength = 1 - (tick - from) / EFFECT_TICKS;
			if (strength > 0)
			{
				for (Tile tile : effects.getOrDefault(from, Collections.emptySet()))
				{
					lit.merge(tile, strength, Math::max);
				}
			}
		}
		return lit;
	}

	/** Whether an effect came up on a tile on just this tick. */
	boolean isEffectNew(int tick, Tile tile)
	{
		return effects.getOrDefault(tick, Collections.emptySet()).contains(tile);
	}

	public List<TimelineEvent> eventsAt(int tick)
	{
		return byTick.getOrDefault(tick, Collections.emptyList());
	}

	boolean isBoss(Mover npc)
	{
		return npc.index != null && (bosses.contains(npc.index) || npc.index.equals(boss));
	}

	/** The percentage of its hitpoints an NPC has left; null before it was seen. */
	Integer healthAt(Integer index, double tick)
	{
		return index == null || !health.containsKey(index) ? null : value(health.get(index), tick);
	}

	/** The attack a hit of yours came from, or null when that can't be told. */
	TimelineEvent attackOf(TimelineEvent hit)
	{
		return attacks.get(hit);
	}

	/** The last time before a moment that the boss's defence was lowered in this phase, or null. */
	TimelineEvent defenceAt(double tick)
	{
		Map.Entry<Integer, TimelineEvent> last = defence.floorEntry((int) Math.floor(tick));
		return last == null ? null : last.getValue();
	}

	/** The tile you clicked and were on your way to, or null. */
	Tile goingAt(double tick)
	{
		LookEvent look = you.lookAt(tick);
		int[] going = look == null || look.getTick() > tick ? null : look.getGoing();
		return going == null || going.length < 2 ? null : new Tile(going[0], going[1]);
	}

	/** Whether where you clicked was recorded. */
	boolean hasClicks()
	{
		return you.looks.stream().anyMatch(look -> look.getEnergy() != null);
	}

	private static Integer value(TreeMap<Integer, Integer> values, double tick)
	{
		Map.Entry<Integer, Integer> entry = values.floorEntry((int) Math.floor(tick));
		if (entry == null)
		{
			entry = values.firstEntry();
		}
		return entry == null ? null : entry.getValue();
	}
}

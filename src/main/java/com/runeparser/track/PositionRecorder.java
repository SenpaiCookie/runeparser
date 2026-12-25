package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import net.runelite.api.Client;
import net.runelite.api.GraphicsObject;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.util.Text;

/**
 * Where you, the boss and the NPCs in the fight stand, tick by tick, for the replay.
 * A position is only recorded when it changes. Only your own position is recorded, never other
 * players'. NPCs are followed once they are hit during the fight or attack you, and a boss's hazards
 * as soon as they appear.
 *
 * Coordinates are the game's world coordinates; in an instance they are the instance's own, which is
 * all a replay of one fight needs. Client thread only.
 */
class PositionRecorder
{
	/** Enough for a boss and its adds without following a whole room of NPCs. */
	static final int MAX_NPCS = 24;
	/** Effects further away than this can't matter to you. */
	private static final int EFFECT_RANGE = 12;
	/** Tiles kept for one effect on one tick; more than any attack covers near you. */
	private static final int MAX_EFFECT_TILES = 600;

	private final Client client;
	private WorldPoint lastPlayer;
	private final Map<Integer, Followed> npcs = new LinkedHashMap<>();
	/** Effects seen this tick by graphic id, so one attack covering many tiles is one event. */
	private final Map<Integer, TimelineEvent> effectsThisTick = new HashMap<>();
	private int effectsTick = Integer.MIN_VALUE;

	PositionRecorder(Client client)
	{
		this.client = client;
	}

	void reset()
	{
		lastPlayer = null;
		npcs.clear();
		effectsThisTick.clear();
		effectsTick = Integer.MIN_VALUE;
	}

	/** What a boss sends across the room: it can't be hit and never targets you, so nothing else has it followed. */
	static boolean isHazard(NPC npc)
	{
		switch (npc.getId())
		{
			// The tentacle that brings an axe up, and the axe once it flies
			case NpcID.VARDORVIS_BIG_TENTACLE:
			case NpcID.VARDORVIS_AXE:
			case NpcID.VARDORVIS_HEAD_TENTACLE:
				return true;
			default:
				return false;
		}
	}

	/** Starts following an NPC (the boss, an add, something attacking you, a hazard). */
	void follow(NPC npc)
	{
		if (npc != null && !npcs.containsKey(npc.getIndex()) && npcs.size() < MAX_NPCS)
		{
			npcs.put(npc.getIndex(), new Followed(npc));
		}
	}

	/** The NPCs that are followed right now. */
	List<NPC> followed()
	{
		return npcs.values().stream().map(followed -> followed.npc).collect(Collectors.toList());
	}

	/** Everything's position right now, for the start of a fight. */
	List<TimelineEvent> snapshot(int tick)
	{
		lastPlayer = null;
		for (Followed followed : npcs.values())
		{
			followed.last = null;
		}
		return onGameTick(tick);
	}

	/** Positions that changed since the last tick. */
	List<TimelineEvent> onGameTick(int tick)
	{
		List<TimelineEvent> events = new ArrayList<>();
		Player local = client.getLocalPlayer();
		if (local != null)
		{
			WorldPoint here = local.getWorldLocation();
			if (here != null && !here.equals(lastPlayer))
			{
				lastPlayer = here;
				events.add(TimelineEvent.position(tick, here.getX(), here.getY(), here.getPlane()));
			}
		}
		for (Followed followed : npcs.values())
		{
			WorldPoint at = followed.npc.getWorldLocation();
			Integer id = followed.hazard ? followed.npc.getId() : null;
			if (at != null && (!at.equals(followed.last) || !Objects.equals(id, followed.id)))
			{
				TimelineEvent event = TimelineEvent.npc(tick, followed.npc.getIndex(), at.getX(), at.getY(), at.getPlane());
				if (followed.last == null)
				{
					// The first position says who it is
					event.setName(followed.name);
					event.setSize(followed.size);
				}
				event.setId(id);
				followed.id = id;
				followed.last = at;
				events.add(event);
			}
		}
		return events;
	}

	/** @return an event saying the NPC is gone, or null if it wasn't followed */
	TimelineEvent onNpcDespawned(NPC npc, int tick)
	{
		Followed followed = npcs.remove(npc.getIndex());
		if (followed == null || followed.npc != npc)
		{
			return null;
		}
		TimelineEvent event = TimelineEvent.npc(tick, npc.getIndex(), null, null, null);
		event.setOn(false);
		return event;
	}

	/**
	 * @return an event for a graphic effect near you (a falling rock, a pool), or null when it's a player's
	 * weapon or the effect already has one this tick (its tile is added to that event, which is in the timeline)
	 */
	TimelineEvent onGraphicsObject(GraphicsObject graphic, int tick)
	{
		Player local = client.getLocalPlayer();
		LocalPoint location = graphic.getLocation();
		if (local == null || location == null || local.getWorldLocation() == null
			// Those would show where your teammates stand
			|| IncomingDamage.isWeaponSwing(graphic.getId()))
		{
			return null;
		}
		WorldPoint at = WorldPoint.fromLocal(client, location);
		if (at.distanceTo(local.getWorldLocation()) > EFFECT_RANGE)
		{
			return null;
		}
		if (tick != effectsTick)
		{
			effectsTick = tick;
			effectsThisTick.clear();
		}
		TimelineEvent grouped = effectsThisTick.get(graphic.getId());
		if (grouped != null && grouped.getPlane() == at.getPlane())
		{
			if (grouped.getTiles().size() < MAX_EFFECT_TILES * 2)
			{
				grouped.getTiles().add(at.getX());
				grouped.getTiles().add(at.getY());
			}
			return null;
		}
		TimelineEvent event = TimelineEvent.effect(tick, graphic.getId(), at.getX(), at.getY(), at.getPlane());
		event.setTiles(new ArrayList<>(Arrays.asList(at.getX(), at.getY())));
		effectsThisTick.put(graphic.getId(), event);
		return event;
	}

	private static final class Followed
	{
		final NPC npc;
		final String name;
		final int size;
		final boolean hazard;
		WorldPoint last;
		Integer id;

		Followed(NPC npc)
		{
			this.npc = npc;
			String raw = npc.getName();
			this.name = raw == null ? null : Text.removeTags(raw);
			NPCComposition composition = npc.getTransformedComposition();
			this.size = composition != null ? composition.getSize() : 1;
			this.hazard = isHazard(npc);
		}
	}
}

package com.runeparser.track;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;

/**
 * Keeps the last moments before a fight, so its replay can start a bit before the first hit: where you and the boss
 * stood, and what you both looked like. It goes with the looks, which stay on this computer. Client thread only.
 */
class LeadIn
{
	/** Further than this in one tick isn't walking: you came in here. */
	private static final int FARTHEST_STEP = 8;

	private final Client client;
	private final LookRecorder looks;
	/** How everything was before the recent changes, by NPC index; you're under null. */
	private final Map<Integer, LookEvent> before = new HashMap<>();
	private final Deque<LookEvent> recent = new ArrayDeque<>();
	private final Map<Integer, WorldPoint> places = new HashMap<>();

	LeadIn(Client client, ItemNames items)
	{
		this.client = client;
		looks = new LookRecorder(client, items);
	}

	void reset()
	{
		looks.reset();
		before.clear();
		recent.clear();
		places.clear();
	}

	void onAnimationChanged(Actor actor)
	{
		looks.onAnimationChanged(actor);
	}

	void onNpcDespawned(NPC npc)
	{
		// The next NPC with its index is another one
		Integer index = npc.getIndex();
		before.remove(index);
		places.remove(index);
		recent.removeIf(event -> index.equals(event.getIndex()));
	}

	/** @param bosses those a fight can start with; without any there's nothing to keep */
	void onGameTick(int tick, Collection<NPC> bosses)
	{
		Player local = client.getLocalPlayer();
		WorldPoint here = local == null ? null : local.getWorldLocation();
		if (here == null || bosses.isEmpty())
		{
			reset();
			return;
		}
		WorldPoint last = places.get(null);
		if (last != null && last.distanceTo(here) > FARTHEST_STEP)
		{
			reset();
		}
		Map<Integer, LookEvent> changes = new LinkedHashMap<>();
		for (LookEvent event : looks.onGameTick(tick, bosses))
		{
			changes.put(event.getIndex(), event);
		}
		notePlace(changes, tick, null, here, 1);
		for (NPC npc : bosses)
		{
			NPCComposition composition = npc.getTransformedComposition();
			notePlace(changes, tick, npc.getIndex(), npc.getWorldLocation(), composition == null ? 1 : composition.getSize());
		}
		recent.addAll(changes.values());
		while (!recent.isEmpty() && recent.peek().getTick() < tick - LookEvent.LEAD_IN)
		{
			LookEvent old = recent.remove();
			before.merge(old.getIndex(), old, LeadIn::fold);
		}
	}

	private void notePlace(Map<Integer, LookEvent> changes, int tick, Integer index, WorldPoint at, int size)
	{
		if (at != null && !at.equals(places.put(index, at)))
		{
			changes.computeIfAbsent(index, key -> LookEvent.of(tick, key)).setAt(new int[]{at.getX(), at.getY(), size});
		}
	}

	/** Two changes as one, at the moment its last animation started so that isn't played again. */
	private static LookEvent fold(LookEvent old, LookEvent change)
	{
		LookEvent whole = change.after(old);
		if (change.getAnimation() == null)
		{
			whole.setAnimation(old.getAnimation());
			whole.setTick(old.getTick());
		}
		return whole;
	}

	/**
	 * The fight starts.
	 *
	 * @param inFight the NPCs that are part of it; the others are left out
	 * @param recorder goes on from here
	 */
	List<LookEvent> take(Collection<NPC> inFight, LookRecorder recorder)
	{
		Set<Integer> kept = new HashSet<>();
		kept.add(null);
		inFight.forEach(npc -> kept.add(npc.getIndex()));
		List<LookEvent> events = new ArrayList<>(before.values());
		events.addAll(recent);
		events.removeIf(event -> !kept.contains(event.getIndex()));
		if (!events.isEmpty())
		{
			recorder.goOnFrom(looks, kept);
		}
		reset();
		return events;
	}
}

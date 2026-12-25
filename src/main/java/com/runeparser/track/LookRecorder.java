package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.runelite.api.Actor;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;

/**
 * Records what the replay needs to show you and the NPCs in the fight the way the game did: which NPC it is, its
 * animations, where it's turned and what you wear, and for you also what you carry and where you clicked to go. Never
 * anything about other players. Client thread only.
 */
class LookRecorder
{
	/** The game divides a turn into 2048. */
	private static final int FACING_STEP = 2048 / 16;
	private static final int[] NOWHERE = {};

	private final Client client;
	private final ItemNames items;
	/** What was last recorded, by NPC index; you're under null. */
	private final Map<Integer, Last> last = new HashMap<>();
	/** Whose animation started this tick: the same one twice in a row is two attacks. */
	private final Set<Actor> started = new HashSet<>();

	LookRecorder(Client client, ItemNames items)
	{
		this.client = client;
		this.items = items;
	}

	void reset()
	{
		last.clear();
		started.clear();
	}

	/** Goes on from what another one has seen, so only what changes after that is recorded. */
	void goOnFrom(LookRecorder other, Set<Integer> indexes)
	{
		reset();
		other.last.forEach((index, seen) ->
		{
			if (indexes.contains(index))
			{
				last.put(index, seen);
			}
		});
		started.addAll(other.started);
	}

	void onAnimationChanged(Actor actor)
	{
		if (actor.getAnimation() != -1)
		{
			started.add(actor);
		}
	}

	/** @return what changed since the last tick */
	List<LookEvent> onGameTick(int tick, Collection<NPC> npcs)
	{
		List<LookEvent> events = new ArrayList<>();
		Player local = client.getLocalPlayer();
		if (local != null)
		{
			LookEvent event = LookEvent.of(tick, null);
			Last before = last.computeIfAbsent(null, index -> new Last(local));
			boolean changed = noteActor(event, before, local);
			changed |= noteClothes(event, before, local.getPlayerComposition());
			changed |= noteWay(event, before.event);
			changed |= noteInventory(event, before);
			if (changed)
			{
				events.add(event);
			}
		}
		for (NPC npc : npcs)
		{
			Last before = last.get(npc.getIndex());
			if (before == null || before.actor != npc)
			{
				// The game gives the index of an NPC that is gone to the next one
				before = new Last(npc);
				last.put(npc.getIndex(), before);
			}
			LookEvent event = LookEvent.of(tick, npc.getIndex());
			boolean changed = noteActor(event, before, npc);
			if (!Objects.equals(npc.getId(), before.event.getNpc()))
			{
				event.setNpc(npc.getId());
				before.event.setNpc(npc.getId());
				changed = true;
			}
			if (changed)
			{
				events.add(event);
			}
		}
		started.clear();
		return events;
	}

	private boolean noteActor(LookEvent event, Last before, Actor actor)
	{
		LookEvent old = before.event;
		boolean changed = false;
		int stand = actor.getIdlePoseAnimation();
		if (!Objects.equals(stand, old.getStand()))
		{
			event.setStand(stand);
			old.setStand(stand);
			changed = true;
		}
		int walk = actor.getWalkAnimation();
		if (!Objects.equals(walk, old.getWalk()))
		{
			event.setWalk(walk);
			old.setWalk(walk);
			changed = true;
		}
		int run = actor.getRunAnimation();
		if (!Objects.equals(run, old.getRun()))
		{
			event.setRun(run);
			old.setRun(run);
			changed = true;
		}
		int animation = actor.getAnimation();
		if (!Objects.equals(animation, old.getAnimation()) || started.contains(actor))
		{
			event.setAnimation(animation);
			old.setAnimation(animation);
			changed = true;
		}
		int target = targetOf(actor);
		if (!Objects.equals(target, old.getTarget()))
		{
			event.setTarget(target);
			old.setTarget(target);
			changed = true;
		}
		int[] glows = newGlows(before, actor);
		if (glows != null)
		{
			event.setGlows(glows);
			changed = true;
		}
		int facing = Math.floorMod(Math.round((float) actor.getOrientation() / FACING_STEP), 16);
		// With a target the replay works it out itself, a lot more precisely
		if (target == LookEvent.NOBODY && !Objects.equals(facing, old.getFacing()))
		{
			event.setFacing(facing);
			old.setFacing(facing);
			changed = true;
		}
		return changed;
	}

	/** @return the graphics on it that weren't there on the last tick, or null */
	private static int[] newGlows(Last before, Actor actor)
	{
		Set<Long> here = new HashSet<>();
		List<Integer> started = new ArrayList<>();
		if (actor.getSpotAnims() != null)
		{
			for (ActorSpotAnim glow : actor.getSpotAnims())
			{
				// The same one again is another one
				long key = (long) glow.getStartCycle() << 32 | glow.getId();
				here.add(key);
				if (glow.getId() >= 0 && !before.glows.contains(key))
				{
					started.add(glow.getId());
					started.add(glow.getHeight());
				}
			}
		}
		before.glows = here;
		return started.isEmpty() ? null : started.stream().mapToInt(Integer::intValue).toArray();
	}

	private int targetOf(Actor actor)
	{
		Actor target = actor.getInteracting();
		if (target instanceof NPC)
		{
			return ((NPC) target).getIndex();
		}
		// Another player is nobody here: where they stand isn't recorded
		return target != null && target == client.getLocalPlayer() ? LookEvent.YOU : LookEvent.NOBODY;
	}

	private static boolean noteClothes(LookEvent event, Last before, PlayerComposition composition)
	{
		if (composition == null)
		{
			return false;
		}
		LookEvent old = before.event;
		boolean changed = false;
		int[] equipment = composition.getEquipmentIds();
		if (equipment != null && !Arrays.equals(equipment, old.getEquipment()))
		{
			// The game keeps changing this array
			event.setEquipment(equipment.clone());
			old.setEquipment(equipment.clone());
			changed = true;
		}
		int[] colors = composition.getColors();
		if (colors != null && !Arrays.equals(colors, old.getColors()))
		{
			event.setColors(colors.clone());
			old.setColors(colors.clone());
			changed = true;
		}
		if (!Objects.equals(composition.isFemale(), old.getFemale()))
		{
			event.setFemale(composition.isFemale());
			old.setFemale(composition.isFemale());
			changed = true;
		}
		int npc = composition.getTransformedNpcId();
		if (npc != (old.getNpc() == null ? -1 : old.getNpc()))
		{
			event.setNpc(npc);
			old.setNpc(npc);
			changed = true;
		}
		return changed;
	}

	/** Where you're going, and how much special attack energy you have. */
	private boolean noteWay(LookEvent event, LookEvent old)
	{
		boolean changed = false;
		LocalPoint clicked = client.getLocalDestinationLocation();
		WorldPoint tile = clicked == null ? null : WorldPoint.fromLocal(client, clicked);
		int[] going = tile == null ? NOWHERE : new int[]{tile.getX(), tile.getY()};
		if (!Arrays.equals(going, old.getGoing() == null ? NOWHERE : old.getGoing()))
		{
			event.setGoing(going);
			old.setGoing(going);
			changed = true;
		}
		int energy = client.getVarpValue(VarPlayerID.SA_ENERGY) / 10;
		if (!Objects.equals(energy, old.getEnergy()))
		{
			event.setEnergy(energy);
			old.setEnergy(energy);
			changed = true;
		}
		return changed;
	}

	private boolean noteInventory(LookEvent event, Last before)
	{
		ItemContainer container = client.getItemContainer(InventoryID.INV);
		if (container == null)
		{
			return false;
		}
		Item[] contents = container.getItems();
		List<LookEvent.Slot> changed = new ArrayList<>();
		for (int i = 0; i < TimelineRecorder.INVENTORY_SLOTS; i++)
		{
			Item item = i < contents.length ? contents[i] : null;
			int amount = item == null || item.getId() < 0 ? 0 : item.getQuantity();
			int id = amount <= 0 ? -1 : item.getId();
			if (before.inventory == null || before.inventory[i] != id || before.amounts[i] != amount)
			{
				changed.add(new LookEvent.Slot(i, id, amount, id < 0 ? null : items.name(id)));
			}
		}
		if (changed.isEmpty())
		{
			return false;
		}
		if (before.inventory == null)
		{
			before.inventory = new int[TimelineRecorder.INVENTORY_SLOTS];
			before.amounts = new int[TimelineRecorder.INVENTORY_SLOTS];
		}
		for (LookEvent.Slot slot : changed)
		{
			before.inventory[slot.getSlot()] = slot.getId();
			before.amounts[slot.getSlot()] = slot.getAmount();
		}
		event.setInventory(changed);
		return true;
	}

	private static final class Last
	{
		final Actor actor;
		final LookEvent event = new LookEvent();
		/** The graphics that were on it. */
		Set<Long> glows = new HashSet<>();
		/** The item in each slot of your inventory, and how many; null before it was seen. */
		int[] inventory;
		int[] amounts;

		Last(Actor actor)
		{
			this.actor = actor;
		}
	}
}

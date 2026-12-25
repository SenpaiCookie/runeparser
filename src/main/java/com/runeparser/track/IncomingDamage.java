package com.runeparser.track;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.GraphicsObject;
import net.runelite.api.GroundObject;
import net.runelite.api.Hitsplat;
import net.runelite.api.HitsplatID;
import net.runelite.api.NPC;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Projectile;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.SpotanimID;
import net.runelite.client.util.Text;

/**
 * Works out what probably caused each hit you take. The game doesn't say, so we keep a few ticks
 * of what happened around you: NPC attack animations, projectiles aimed at you or your tile, and
 * effects that appeared near you. A tick's changes come in any order, and a hit often before the
 * animation it belongs to, so hits wait for the end of their tick. Then each is put down to the best match:
 * <ol>
 * <li>poison, venom and other damage over time, from the hitsplat itself;</li>
 * <li>a projectile landing on you that tick;</li>
 * <li>an NPC that is attacking you and just animated;</li>
 * <li>an effect that just appeared on the tile you stood on (a trap, a falling rock);</li>
 * <li>a projectile flying over you on its way to a tile (a wall of them sweeping the room);</li>
 * <li>an NPC near you that just animated without targeting you (an area attack);</li>
 * <li>otherwise unknown, noting any object on your tile.</li>
 * </ol>
 *
 * Only recorded for the post-fight timeline; nothing is shown during the fight. Client thread only.
 */
@Slf4j
class IncomingDamage
{
	/** An NPC's attack animation can show this many ticks before its hitsplat. */
	private static final int ANIMATION_WINDOW_TICKS = 3;
	private static final int GRAPHIC_WINDOW_TICKS = 4;
	private static final int KEEP_TICKS = 12;
	/** Client cycles (20 ms) per game tick (600 ms). */
	private static final int CYCLES_PER_TICK = 30;
	private static final int MAX_TRACKED = 200;
	/** No projectile is in the air this long; one that says so isn't worth more ticks in the replay. */
	private static final int MAX_FLIGHT_TICKS = 50;
	/** This close to you on screen, a projectile is flying over you: they move more than a tile a tick. */
	private static final int PASSING_DISTANCE = 2 * Perspective.LOCAL_TILE_SIZE;

	private final Client client;

	/** NPC index -> its latest animation. */
	private final Map<Integer, NpcAnimation> animations = new HashMap<>();
	/** Projectiles aimed at you or your tile, by identity: the client reports each one many times. */
	private final Map<Projectile, IncomingProjectile> projectiles = new IdentityHashMap<>();
	private final List<Graphic> graphics = new ArrayList<>();
	/** This tick's hits on you, until all of the tick is in. */
	private final List<TimelineEvent> unexplained = new ArrayList<>();
	/** Where you stood when the last tick ended: some hits land there even when you move away on theirs. */
	private WorldPoint stood;

	IncomingDamage(Client client)
	{
		this.client = client;
	}

	void reset()
	{
		animations.clear();
		projectiles.clear();
		graphics.clear();
		unexplained.clear();
		stood = null;
	}

	void onNpcAnimation(NPC npc, int tick)
	{
		int animation = npc.getAnimation();
		if (animation == -1 || (animations.size() > MAX_TRACKED && !animations.containsKey(npc.getIndex())))
		{
			return;
		}
		Player local = client.getLocalPlayer();
		animations.put(npc.getIndex(), new NpcAnimation(tick, animation, name(npc),
			local != null && npc.getInteracting() == local));
	}

	/**
	 * @return an event for the replay the first time something fired at you is seen, else null. What another
	 * player fires never gets one: it would show where they stand
	 */
	TimelineEvent onProjectile(Projectile projectile, int tick)
	{
		if (projectiles.containsKey(projectile) || projectiles.size() > MAX_TRACKED)
		{
			return null;
		}
		Player local = client.getLocalPlayer();
		if (local == null)
		{
			return null;
		}
		Actor target = projectile.getTargetActor();
		boolean atMe = target == local;
		if (!atMe && target == null)
		{
			// Aimed at a tile: counts when it's yours or next to it
			WorldPoint point = projectile.getTargetPoint();
			atMe = point != null && point.distanceTo(local.getWorldLocation()) <= 1;
		}
		if (!atMe)
		{
			return null;
		}
		int landTick = tick + (projectile.getRemainingCycles() + CYCLES_PER_TICK - 1) / CYCLES_PER_TICK;
		Actor source = projectile.getSourceActor();
		String name = source instanceof NPC ? name((NPC) source) : null;
		projectiles.put(projectile, new IncomingProjectile(projectile.getId(), landTick, name));
		if (source instanceof Player)
		{
			return null;
		}

		log.debug("Projectile {} flies from cycle {} to {}, now {}", projectile.getId(), projectile.getStartCycle(), projectile.getEndCycle(),
			client.getGameCycle());
		TimelineEvent event = TimelineEvent.missile(tick, projectile.getId(), name,
			Math.max(0, Math.min(landTick - tick, MAX_FLIGHT_TICKS)));
		if (source instanceof NPC)
		{
			event.setIndex(((NPC) source).getIndex());
		}
		WorldPoint from = projectile.getSourcePoint();
		if (from != null)
		{
			event.setX(from.getX());
			event.setY(from.getY());
			event.setPlane(from.getPlane());
		}
		WorldPoint to = target == null ? projectile.getTargetPoint() : null;
		if (to != null)
		{
			event.setTiles(Arrays.asList(to.getX(), to.getY()));
		}
		return event;
	}

	void onGraphicsObject(GraphicsObject graphic, int tick)
	{
		Player local = client.getLocalPlayer();
		LocalPoint location = graphic.getLocation();
		if (local == null || location == null || graphics.size() > MAX_TRACKED || isWeaponSwing(graphic.getId()))
		{
			return;
		}
		WorldPoint point = WorldPoint.fromLocal(client, location);
		// Only effects near you can explain a hit on you
		if (point.distanceTo(local.getWorldLocation()) <= 3)
		{
			graphics.add(new Graphic(tick, graphic.getId(), point));
		}
	}

	/** The effect of a player's weapon, yours or a teammate's: it never hurts players, and shows where they stand. */
	static boolean isWeaponSwing(int graphic)
	{
		switch (graphic)
		{
			// Swings of scythes and halberds, on the floor
			case SpotanimID.DRAGON_HALBERD_SPECIAL_SOUTH_RED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_RED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_EAST_RED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_WEST_RED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_SOUTH_WHITE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_WHITE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_EAST_WHITE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_WEST_WHITE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_SOUTH_DARKRED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_DARKRED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_EAST_DARKRED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_WEST_DARKRED:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_SOUTH_BLUE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_NORTH_BLUE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_EAST_BLUE:
			case SpotanimID.DRAGON_HALBERD_SPECIAL_WEST_BLUE:
			// Special attacks of melee weapons. The Soulreaper axe is the "ancient axe" here
			case SpotanimID.VFX_NOXIOUS_HALBERD_SPEC:
			case SpotanimID.ANCIENT_AXE_SPECIAL_SPOTANIM:
			case SpotanimID.ANCIENT_AXE_SPECIAL_SPOTANIM_ORN:
			case SpotanimID.ANCIENT_AXE_SPECIAL_SPOTANIM_OLD:
			case SpotanimID.VFX_SUNSPEAR_SPECIAL:
			case SpotanimID.VFX_CRIMSON_KISTEN_SPECIAL:
			case SpotanimID.SPOTANIM_ELDER_MAUL_SPECIAL:
			case SpotanimID.SPOTANIM_ELDER_MAUL_SPECIAL_IMPACT:
			case SpotanimID.DRAGON_WARHAMMER_SA_SPOTANIM:
			case SpotanimID.GRANITE_HAMMER_SA_SPOTANIM:
			case SpotanimID.STATIUS_HAMMER_SA_SPOTANIM:
			case SpotanimID.VESTAS_SPEAR_SA_SPOTANIM:
			case SpotanimID.ABYSSAL_MIASMA_SPOTANIM_BLUDGEON:
			case SpotanimID.ABYSSAL_DAGGER_SPECIAL_SPOTANIM:
			case SpotanimID.DRAGON_CLAWS_SPOT:
			case SpotanimID.VFX_BURNING_CLAWS_SPEC_02:
			case SpotanimID.VFX_EMBERLIGHT_SPEC_02:
			case SpotanimID.DRAGON_SWORD_SPEC_SPOTANIM:
			case SpotanimID.DRAGON_HASTA_SPEC_SPOTANIM:
			case SpotanimID.DH_SWORD_UPDATE_DRAGON_2H_SWORD_SPECIAL_SPOTANIM:
			case SpotanimID.SPOTANIM_WEAPON_SWORD_OSMUMTEN_SPECIAL:
			case SpotanimID.KERIS_PARTISAN_SPECIAL01:
			case SpotanimID.FX_VOIDWAKER_IMPACT:
			case SpotanimID.FX_VOIDWAKER02_SPECIAL:
			case SpotanimID.GODWARS_GODSWORD_ZAMORAK_SPOT:
			case SpotanimID.GODWARS_GODSWORD_ARMADYL_SPOT:
			case SpotanimID.GODWARS_GODSWORD_SARADOMIN_SPOT:
			case SpotanimID.GODWARS_GODSWORD_BANDOS_SPOT:
			case SpotanimID.DH_SWORD_UPDATE_SARADOMIN_SPECIAL_SPOTANIM:
			case SpotanimID.DH_SWORD_UPDATE_ZAMORAK_SPECIAL_SPOTANIM:
			case SpotanimID.DH_SWORD_UPDATE_ARMADYL_SPECIAL_SPOTANIM:
			case SpotanimID.DH_SWORD_UPDATE_BANDOS_SPECIAL_SPOTANIM:
			case SpotanimID.DH_SWORD_UPDATE_SARADOMIN_GOD_SPECIAL_SPOTANIM:
			case SpotanimID.SARADOMIN_SPECIAL_SPOTANIM_GOLD:
			case SpotanimID.ZAMORAK_SPECIAL_SPOTANIM_GOLD:
			case SpotanimID.ARMADYL_SPECIAL_SPOTANIM_GOLD:
			case SpotanimID.BANDOS_SPECIAL_SPOTANIM_GOLD:
			case SpotanimID.NGS_SPECIAL_SPOTANIM:
				return true;
			default:
				return false;
		}
	}

	/** The end of a tick: works out what its hits came from, and forgets what's too old to matter. */
	void onGameTick(int tick, String boss)
	{
		Player local = client.getLocalPlayer();
		WorldPoint here = local == null ? null : local.getWorldLocation();
		for (TimelineEvent hit : unexplained)
		{
			explain(hit, tick, boss, here);
		}
		unexplained.clear();
		stood = here;
		prune(tick);
	}

	private void prune(int tick)
	{
		animations.values().removeIf(a -> tick - a.tick > KEEP_TICKS);
		projectiles.values().removeIf(p -> tick - p.landTick > 2);
		graphics.removeIf(g -> tick - g.tick > KEEP_TICKS);
	}

	/**
	 * @return the timeline event for a hitsplat on you, or null for hitsplats that aren't damage. What it
	 * came from is filled in when the tick ends
	 */
	TimelineEvent onHitOnMe(Hitsplat hitsplat, int tick)
	{
		String kind = kind(hitsplat.getHitsplatType());
		if (kind == null)
		{
			return null;
		}
		TimelineEvent event = TimelineEvent.taken(tick, hitsplat.getAmount(), kind);
		if (!"damage".equals(kind) && !"blocked".equals(kind))
		{
			// Damage over time names itself
			event.setCause(kind);
			return event;
		}
		event.setCause("unknown");
		unexplained.add(event);
		return event;
	}

	private void explain(TimelineEvent event, int tick, String boss, WorldPoint here)
	{
		IncomingProjectile projectile = landingProjectile(tick);
		if (projectile != null)
		{
			event.setCause("projectile");
			event.setProjectile(projectile.id);
			event.setSource(projectile.source);
			return;
		}

		NpcAnimation aimed = latestAnimation(tick, true);
		if (aimed != null)
		{
			event.setCause("attack");
			event.setAnimation(aimed.animation);
			event.setSource(aimed.name);
			event.setAimed(true);
			return;
		}

		// What you took no damage from was an attack, not the floor
		Graphic graphic = event.getAmount() == null || event.getAmount() == 0 ? null : graphicUnder(tick, here);
		if (graphic != null)
		{
			event.setCause("ground");
			event.setGraphic(graphic.id);
			return;
		}

		Projectile passing = passingProjectile();
		if (passing != null)
		{
			event.setCause("projectile");
			event.setProjectile(passing.getId());
			event.setSource(passing.getSourceActor() instanceof NPC ? name((NPC) passing.getSourceActor()) : null);
			return;
		}

		NpcAnimation area = latestBossAnimation(tick, boss);
		if (area != null)
		{
			event.setCause("area");
			event.setAnimation(area.animation);
			event.setSource(area.name);
			event.setAimed(false);
			return;
		}

		Integer object = objectUnder(client.getLocalPlayer());
		if (object != null)
		{
			event.setObject(object);
		}
	}

	private IncomingProjectile landingProjectile(int tick)
	{
		IncomingProjectile best = null;
		for (IncomingProjectile p : projectiles.values())
		{
			int off = Math.abs(p.landTick - tick);
			if (!p.landed && off <= 1 && (best == null || off < Math.abs(best.landTick - tick)))
			{
				best = p;
			}
		}
		if (best != null)
		{
			// One projectile, one hit. It stays on the list: the client can go on reporting it for a moment,
			// and it would count as a new one
			best.landed = true;
		}
		return best;
	}

	/** The nearest projectile flying over you that isn't aimed at anyone. Only looked for when you were hit. */
	private Projectile passingProjectile()
	{
		Player local = client.getLocalPlayer();
		LocalPoint here = local == null ? null : local.getLocalLocation();
		Iterable<Projectile> flying = client.getProjectiles();
		if (here == null || flying == null)
		{
			return null;
		}
		Projectile best = null;
		double nearest = PASSING_DISTANCE;
		for (Projectile projectile : flying)
		{
			if (projectile.getTargetActor() != null || projectile.getSourceActor() instanceof Player
				|| projectile.getStartCycle() > client.getGameCycle())
			{
				continue;
			}
			double distance = Math.max(Math.abs(projectile.getX() - here.getX()), Math.abs(projectile.getY() - here.getY()));
			if (distance <= nearest)
			{
				nearest = distance;
				best = projectile;
			}
		}
		return best;
	}

	private NpcAnimation latestAnimation(int tick, boolean aimed)
	{
		NpcAnimation best = null;
		for (NpcAnimation a : animations.values())
		{
			if (a.aimed == aimed && tick - a.tick <= ANIMATION_WINDOW_TICKS && tick >= a.tick
				&& (best == null || a.tick > best.tick))
			{
				best = a;
			}
		}
		return best;
	}

	private NpcAnimation latestBossAnimation(int tick, String boss)
	{
		NpcAnimation best = null;
		for (NpcAnimation a : animations.values())
		{
			if (tick - a.tick <= ANIMATION_WINDOW_TICKS && tick >= a.tick && boss != null && boss.equalsIgnoreCase(a.name)
				&& (best == null || a.tick > best.tick))
			{
				best = a;
			}
		}
		return best;
	}

	/** The latest effect on the tile you're on, or were on until this tick. */
	private Graphic graphicUnder(int tick, WorldPoint here)
	{
		Graphic best = null;
		for (Graphic g : graphics)
		{
			if (tick - g.tick <= GRAPHIC_WINDOW_TICKS && (g.point.equals(here) || g.point.equals(stood))
				&& (best == null || g.tick > best.tick))
			{
				best = g;
			}
		}
		return best;
	}

	/** The id of an object on your tile, for hits nothing else explains (a trap that is part of the room). */
	private Integer objectUnder(Player local)
	{
		if (local == null)
		{
			return null;
		}
		LocalPoint location = local.getLocalLocation();
		WorldView view = client.getTopLevelWorldView();
		if (location == null || view == null)
		{
			return null;
		}
		Scene scene = view.getScene();
		Tile[][][] tiles = scene == null ? null : scene.getTiles();
		int plane = view.getPlane();
		int x = location.getSceneX();
		int y = location.getSceneY();
		if (tiles == null || plane < 0 || plane >= tiles.length || x < 0 || x >= tiles[plane].length
			|| y < 0 || y >= tiles[plane][x].length || tiles[plane][x][y] == null)
		{
			return null;
		}
		Tile tile = tiles[plane][x][y];
		GameObject[] objects = tile.getGameObjects();
		if (objects != null)
		{
			for (GameObject object : objects)
			{
				if (object != null && object.getId() > 0)
				{
					return object.getId();
				}
			}
		}
		GroundObject ground = tile.getGroundObject();
		return ground == null ? null : ground.getId();
	}

	/** "damage", "blocked", or the kind of damage over time; null for heals and the like. */
	static String kind(int hitsplatType)
	{
		switch (hitsplatType)
		{
			case HitsplatID.BLOCK_ME:
				return "blocked";
			case HitsplatID.DAMAGE_ME:
			case HitsplatID.DAMAGE_ME_CYAN:
			case HitsplatID.DAMAGE_ME_ORANGE:
			case HitsplatID.DAMAGE_ME_YELLOW:
			case HitsplatID.DAMAGE_ME_WHITE:
			case HitsplatID.DAMAGE_MAX_ME:
			case HitsplatID.DAMAGE_MAX_ME_CYAN:
			case HitsplatID.DAMAGE_MAX_ME_ORANGE:
			case HitsplatID.DAMAGE_MAX_ME_YELLOW:
			case HitsplatID.DAMAGE_MAX_ME_WHITE:
			case HitsplatID.DAMAGE_ME_POISE:
			case HitsplatID.DAMAGE_MAX_ME_POISE:
				return "damage";
			case HitsplatID.POISON:
				return "poison";
			case HitsplatID.VENOM:
				return "venom";
			case HitsplatID.DISEASE:
				return "disease";
			case HitsplatID.BURN:
				return "burn";
			case HitsplatID.BLEED:
				return "bleed";
			case HitsplatID.DOOM:
				return "doom";
			default:
				return null;
		}
	}

	/** "poison", "venom", "burn" or "bleed" for damage over time on a monster; null for anything else. */
	static String damageOverTime(int hitsplatType)
	{
		switch (hitsplatType)
		{
			case HitsplatID.POISON:
				return "poison";
			case HitsplatID.VENOM:
				return "venom";
			case HitsplatID.BURN:
				return "burn";
			case HitsplatID.BLEED:
				return "bleed";
			default:
				return null;
		}
	}

	private static String name(NPC npc)
	{
		String name = npc.getName();
		return name == null || name.isEmpty() || "null".equals(name) ? null : Text.removeTags(name);
	}

	private static final class NpcAnimation
	{
		final int tick;
		final int animation;
		final String name;
		final boolean aimed;

		NpcAnimation(int tick, int animation, String name, boolean aimed)
		{
			this.tick = tick;
			this.animation = animation;
			this.name = name;
			this.aimed = aimed;
		}
	}

	private static final class IncomingProjectile
	{
		final int id;
		final int landTick;
		final String source;
		/** It has hit you. */
		boolean landed;

		IncomingProjectile(int id, int landTick, String source)
		{
			this.id = id;
			this.landTick = landTick;
			this.source = source;
		}
	}

	private static final class Graphic
	{
		final int tick;
		final int id;
		final WorldPoint point;

		Graphic(int tick, int id, WorldPoint point)
		{
			this.tick = tick;
			this.id = id;
			this.point = point;
		}
	}
}

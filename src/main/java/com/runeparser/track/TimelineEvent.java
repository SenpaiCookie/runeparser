package com.runeparser.track;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One thing that happened during a fight. Only the fields for its type are set; the rest stay
 * null so the saved JSON stays small. Ticks are relative to the start of the fight once the kill
 * is recorded (attacks can start a tick or two before the first hitsplat, so ticks can be negative).
 */
@Data
public class TimelineEvent
{
	/** Worn items and active prayers when the fight started. */
	public static final String GEAR = "gear";
	/** An item put on or taken off. */
	public static final String EQUIP = "equip";
	public static final String ATTACK = "attack";
	public static final String HIT = "hit";
	public static final String PRAYER = "prayer";
	/** Food, potion or other inventory item used up. */
	public static final String CONSUME = "consume";
	/** Boss hitpoints after a hitsplat. */
	public static final String HP = "hp";
	/** A hit you took, with what probably caused it. */
	public static final String TAKEN = "taken";
	/** One of your levels changed: hitpoints, prayer points, or a boost wearing off or a potion. */
	public static final String LEVEL = "level";
	/** Your thrall appeared or went away. */
	public static final String THRALL = "thrall";
	/** The tile you moved to. */
	public static final String POSITION = "pos";
	/** The tile an NPC in the fight moved to, or (on = false) that it is gone. */
	public static final String NPC = "npc";
	/** The room you fight in: where you can walk and where the walls are. */
	public static final String ARENA = "arena";
	/** A graphic effect near you, such as a falling rock or a pool. */
	public static final String EFFECT = "fx";
	/** Something fired at you, or at your tile or one next to it. */
	public static final String MISSILE = "missile";
	/** You died. The kill still counts if your team finishes the boss. */
	public static final String DEATH = "death";
	/** An attack on an add ("name"), which isn't one on the boss: only so that its time doesn't look lost. */
	public static final String ADD_ATTACK = "addAttack";
	/** Your hitsplats on an add, a thrall's included. They don't count as damage in the fight. */
	public static final String ADD_HIT = "addHit";
	/** Your special attack lowered a monster's defence, from "base" to "level". */
	public static final String DEFENCE = "defence";
	/** The boss can't be attacked ("on"), e.g. between two phases, or can be again: that time isn't lost. */
	public static final String AWAY = "away";

	private int tick;
	private String type;

	/* equip */
	private String slot;
	private String from;
	private String to;
	private Integer fromId;
	private Integer toId;

	/* attack (item = weapon) and consume (item = what was used) */
	private String item;
	private String style;
	private Boolean special;
	/** attack: the weapon's attack speed in ticks, for lost ticks. */
	private Integer speed;
	/** attack: another stance on the same weapon that averages more damage per tick, e.g. "slash / aggressive". */
	private String better;
	/** attack: how much more, in percent. */
	private Integer gain;
	/** attack: the combat XP it gave (thralls and recoil give none, so it tells your hitsplats apart). */
	private Integer xp;
	/** attack: the damage that XP stands for, at the fight's XP per damage. */
	private Integer xpDamage;
	/** attack: why it couldn't do anything, e.g. "Protect from Melee" or "invulnerable while charging". */
	private String immune;
	/** hit: its hitsplats were on the target's shield rather than its hitpoints. */
	private Boolean shield;
	/** consume: "potion" or "item"; taken: "damage", "blocked", "poison", "venom", ... */
	private String kind;

	/* taken */
	private Integer amount;
	/** "projectile", "attack", "ground", "area", "unknown" or the kind of damage over time. */
	private String cause;
	/** NPC the hit probably came from. */
	private String source;
	private Integer animation;
	private Integer projectile;
	private Integer graphic;
	private Integer object;
	/** Whether that NPC was attacking you, rather than someone else. */
	private Boolean aimed;

	/** missile: how many ticks it takes to land. */
	private Integer flight;

	/**
	 * arena: a digit for every tile, row by row from the south-west corner (x, y): 0 when you can't get there, else 1,
	 * plus 2 for a wall on its north side and 4 for one on its east side
	 */
	private String floor;
	/** arena: the tiles in a row. */
	private Integer width;

	/* pos, npc and fx: world tile; missile: the tile it comes from; npc: the NPC's index in the scene, and its
	   name and size the first time */
	private Integer x;
	private Integer y;
	private Integer plane;
	private Integer index;
	/** npc: the NPC id of a boss's hazard, which changes when it does something else (an axe that starts to fly). */
	private Integer id;
	private String name;
	private Integer size;
	/**
	 * fx: every tile the effect appeared on that tick, as x, y pairs (one attack can cover hundreds); missile:
	 * the tile it's aimed at, when that isn't you
	 */
	private List<Integer> tiles;

	/* level */
	private String skill;
	private Integer level;
	private Integer base;

	/* hit */
	private List<Integer> hits;
	private Integer maxHit;
	private Double accuracy;
	/** False when no attack of yours matched the hitsplats (thralls, recoil, vengeance). */
	private Boolean matched;

	/* prayer */
	private String prayer;
	private Boolean on;

	/* hp */
	private Integer percent;
	/** hp: of how many hitpoints that is, when the bar on top of the screen shows it: the first time, and when it changes. */
	private Integer hitpoints;

	/* gear */
	private Map<String, String> items;
	private Map<String, Integer> itemIds;
	private List<InventorySlot> inventory;
	private List<String> prayers;
	/** Boosted and real levels by skill name. */
	private Map<String, Integer> levels;
	private Map<String, Integer> baseLevels;
	/** Equipment bonuses: Stab, Slash, Crush, Magic, Ranged, Strength, Ranged strength. */
	private Map<String, Integer> bonuses;
	/** Thrall up at the start (also on "thrall" events). */
	private Boolean thrall;
	/** Special attack energy at the start, 0-100. */
	private Integer spec;
	/** "Standard", "Ancient", "Lunar" or "Arceuus". */
	private String spellbook;
	/** Runes in the rune pouch, when one is in the inventory. */
	private List<InventorySlot> runePouch;
	/** The arrows or bolts in Dizana's quiver, when it's worn or in the inventory. One at most. */
	private List<InventorySlot> quiver;

	/** One inventory slot at the start of the fight; null in the list for an empty slot. */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class InventorySlot
	{
		private int id;
		private int qty;
		private String name;
	}

	public static TimelineEvent gear(int tick, Map<String, String> items, List<String> prayers)
	{
		TimelineEvent e = of(tick, GEAR);
		e.items = items;
		e.prayers = prayers;
		return e;
	}

	public static TimelineEvent equip(int tick, String slot, String from, String to)
	{
		TimelineEvent e = of(tick, EQUIP);
		e.slot = slot;
		e.from = from;
		e.to = to;
		return e;
	}

	public static TimelineEvent attack(int tick, String weapon, String style, boolean special)
	{
		TimelineEvent e = of(tick, ATTACK);
		e.item = weapon;
		e.style = style;
		e.special = special ? Boolean.TRUE : null;
		return e;
	}

	public static TimelineEvent addHit(int tick, String npc, List<Integer> hits)
	{
		TimelineEvent e = of(tick, ADD_HIT);
		e.name = npc;
		e.hits = hits;
		return e;
	}

	/** This attack as one on an add. */
	TimelineEvent onAdd(String npc)
	{
		type = ADD_ATTACK;
		name = npc;
		return this;
	}

	public static TimelineEvent defence(int tick, String npc, int from, int to, String weapon)
	{
		TimelineEvent e = of(tick, DEFENCE);
		e.name = npc;
		e.base = from;
		e.level = to;
		e.item = weapon;
		return e;
	}

	public static TimelineEvent death(int tick)
	{
		return of(tick, DEATH);
	}

	public static TimelineEvent taken(int tick, int amount, String kind)
	{
		TimelineEvent e = of(tick, TAKEN);
		e.amount = amount;
		e.kind = kind;
		return e;
	}

	public static TimelineEvent level(int tick, String skill, int level, int base)
	{
		TimelineEvent e = of(tick, LEVEL);
		e.skill = skill;
		e.level = level;
		e.base = base;
		return e;
	}

	public static TimelineEvent position(int tick, int x, int y, int plane)
	{
		TimelineEvent e = of(tick, POSITION);
		e.x = x;
		e.y = y;
		e.plane = plane;
		return e;
	}

	public static TimelineEvent arena(int tick, int x, int y, int plane, int width, String floor)
	{
		TimelineEvent e = of(tick, ARENA);
		e.x = x;
		e.y = y;
		e.plane = plane;
		e.width = width;
		e.floor = floor;
		return e;
	}

	public static TimelineEvent npc(int tick, int index, Integer x, Integer y, Integer plane)
	{
		TimelineEvent e = of(tick, NPC);
		e.index = index;
		e.x = x;
		e.y = y;
		e.plane = plane;
		return e;
	}

	public static TimelineEvent effect(int tick, int graphic, int x, int y, int plane)
	{
		TimelineEvent e = of(tick, EFFECT);
		e.graphic = graphic;
		e.x = x;
		e.y = y;
		e.plane = plane;
		return e;
	}

	public static TimelineEvent missile(int tick, int projectile, String source, int flight)
	{
		TimelineEvent e = of(tick, MISSILE);
		e.projectile = projectile;
		e.source = source;
		e.flight = flight;
		return e;
	}

	public static TimelineEvent thrall(int tick, boolean on)
	{
		TimelineEvent e = of(tick, THRALL);
		e.on = on;
		return e;
	}

	public static TimelineEvent away(int tick, boolean on)
	{
		TimelineEvent e = of(tick, AWAY);
		e.on = on;
		return e;
	}

	public static TimelineEvent hit(int tick, List<Integer> hits, Integer maxHit, Double accuracy, boolean matched)
	{
		TimelineEvent e = of(tick, HIT);
		e.hits = hits;
		e.maxHit = maxHit;
		e.accuracy = accuracy;
		e.matched = matched;
		return e;
	}

	public static TimelineEvent prayer(int tick, String prayer, boolean on)
	{
		TimelineEvent e = of(tick, PRAYER);
		e.prayer = prayer;
		e.on = on;
		return e;
	}

	public static TimelineEvent consume(int tick, String item, String kind)
	{
		TimelineEvent e = of(tick, CONSUME);
		e.item = item;
		e.kind = kind;
		return e;
	}

	public static TimelineEvent hp(int tick, int percent)
	{
		TimelineEvent e = of(tick, HP);
		e.percent = percent;
		return e;
	}

	private static TimelineEvent of(int tick, String type)
	{
		TimelineEvent e = new TimelineEvent();
		e.tick = tick;
		e.type = type;
		return e;
	}
}

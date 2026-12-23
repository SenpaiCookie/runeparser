package com.runeparser.track;

import com.runeparser.calc.CombatStyle;
import com.runeparser.calc.Loadout;
import java.util.Locale;
import net.runelite.api.NPC;

/**
 * The player's setup on the tick an attack started. Each snapshot is matched to at most one
 * group of hitsplats.
 */
final class AttackSnapshot
{
	final int tick;
	/** The setup when the attack's animation started, until the end of its tick settles it. */
	Loadout loadout;
	boolean special;
	int animation;
	/**
	 * It came sooner than the weapon's speed allows. Usually that's no attack (you were hit and flinched), but some
	 * things do let you attack faster: dodging Ocellus' void chain, a granite maul's special.
	 */
	boolean early;
	/** What it was aimed at. */
	NPC target;
	/** False when the target has no combat level: only its hitsplats show that this was an attack. */
	boolean sure = true;
	/** The protection prayer the target had on against the attack's style, or null. */
	String protection;

	AttackSnapshot(int tick, Loadout loadout, boolean special)
	{
		this.tick = tick;
		this.loadout = loadout;
		this.special = special;
	}

	/**
	 * Earliest tick its hitsplats can appear on: the tick after the attack, melee included. A
	 * hitsplat on the attack's own tick is something else (a thrall, recoil) and must not take
	 * this attack, or the attack's real hitsplats a tick later go unmatched.
	 */
	int earliestHitTick()
	{
		return tick + 1;
	}

	/** Specials that also hit the monsters next to the target. */
	private boolean sweeps()
	{
		return special && loadout.weaponContains("halberd", "dragon2hsword");
	}

	/** Whether it can have hit this NPC: the one it was aimed at, or any for what hits several at once. */
	boolean canHit(int npcIndex)
	{
		return target == null || target.getIndex() == npcIndex || (sure && canHitSeveral());
	}

	/** Whether it can hit more than what it was aimed at. */
	boolean canHitSeveral()
	{
		CombatStyle style = loadout.getStyle();
		return loadout.hitsManyTargets() || sweeps() || (style != null && style.isSpell());
	}

	/**
	 * Whether its XP tells which hitsplats are its own. Only needed for attacks that land some ticks after
	 * the swing, since a thrall can hit in between; and only possible when the XP is for one target's damage.
	 */
	boolean xpTellsItsHits()
	{
		CombatStyle style = loadout.getStyle();
		return style != null && !style.getType().isMelee() && !style.isSpell() && !loadout.hitsManyTargets();
	}

	/** Dragon and burning claws specials hit twice, then twice more on the next tick. */
	boolean hitsOverTwoTicks()
	{
		String weapon = loadout.getWeaponName();
		return special && weapon != null && weapon.toLowerCase(Locale.ROOT).endsWith("claws");
	}
}

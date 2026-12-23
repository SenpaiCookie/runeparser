package com.runeparser.track;

import com.runeparser.calc.CalcOptions;
import com.runeparser.calc.Loadout;
import com.runeparser.calc.MonsterStats;
import java.util.List;
import lombok.Builder;
import lombok.Value;

/**
 * One of your attacks with the hitsplats it made, as seen when they landed. What it should have done
 * is worked out at the end of the fight ({@link AttackScorer}), when everything that takes is known.
 */
@Value
@Builder
class TrackedAttack
{
	Loadout loadout;
	boolean special;
	/** The form it landed on, by NPC id; null for bosses missing from the stats table. */
	MonsterStats stats;
	String npcName;
	/** The target's remaining hitpoints between 0 and 1. */
	double hpFraction;
	CalcOptions options;
	/** Why the calculator can't say what this attack does, or null. */
	String unmodelled;
	/** The target's protection prayer against this attack's style when it was made, or null. */
	String protection;
	/** Shared with the hit event, so hitsplats that turn out not to be the attack's leave both. */
	List<Integer> hitsplats;
	/** The attack and its hitsplats in the timeline; the score is noted on them. */
	TimelineEvent attack;
	TimelineEvent hit;

	int damage()
	{
		int total = 0;
		for (int hitsplat : hitsplats)
		{
			total += hitsplat;
		}
		return total;
	}
}

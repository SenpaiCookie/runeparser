package com.runeparser.calc;

import java.util.Collections;
import java.util.List;
import lombok.Value;

/**
 * What one attack should do: one {@link HitRoll} per hitsplat it produces (three for a scythe
 * against a large boss), or a reason it can't be calculated.
 */
@Value
public class AttackModel
{
	List<HitRoll> rolls;
	CombatStyle style;
	/** Null when supported. */
	String unsupportedReason;

	/* Kept for debugging and tests */
	int attackRoll;
	int defenceRoll;
	int maxHit;

	public static AttackModel unsupported(String reason, CombatStyle style)
	{
		return new AttackModel(Collections.emptyList(), style, reason, 0, 0, 0);
	}

	public boolean isSupported()
	{
		return unsupportedReason == null;
	}

	public double expectedDamage()
	{
		double total = 0;
		for (HitRoll roll : rolls)
		{
			total += roll.expectedDamage();
		}
		return total;
	}
}

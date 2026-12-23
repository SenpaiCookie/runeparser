package com.runeparser.calc;

import java.util.Locale;
import lombok.Value;

/**
 * One button on the combat options tab: the attack type and the stance.
 */
@Value
public class CombatStyle
{
	CombatType type;
	Stance stance;

	public static CombatStyle of(CombatType type, Stance stance)
	{
		return new CombatStyle(type, stance);
	}

	public String describe()
	{
		return type.name().toLowerCase(Locale.ROOT) + " / " + stance.name().toLowerCase(Locale.ROOT).replace('_', ' ');
	}

	/** A spell autocast with a staff, which can hit several monsters at once. */
	public boolean isSpell()
	{
		return stance == Stance.CASTING || stance == Stance.DEFENSIVE_CASTING;
	}
}

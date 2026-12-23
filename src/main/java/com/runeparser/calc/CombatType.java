package com.runeparser.calc;

public enum CombatType
{
	STAB,
	SLASH,
	CRUSH,
	RANGED,
	MAGIC;

	public boolean isMelee()
	{
		return this == STAB || this == SLASH || this == CRUSH;
	}
}

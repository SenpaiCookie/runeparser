package com.runeparser.calc;

/**
 * Since 2024 NPCs have three ranged defence bonuses, one per ammo weight.
 *
 * The mapping from weapon category to weight in {@link WeaponCategory} is an assumption
 * (thrown = light, bows = standard, crossbows = heavy). All bosses in the bundled table
 * currently have the same value for all three, so it does not change results yet.
 */
public enum RangedDefenceType
{
	LIGHT,
	STANDARD,
	HEAVY
}

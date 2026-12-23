package com.runeparser.calc;

import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * Luck over a set of attacks. Percentiles are 0-100: 50 is exactly average, 90 means you did
 * better than 90% of the outcomes your setup could have produced.
 */
@Value
@Builder
public class LuckResult
{
	int attacksCounted;
	int specialAttacks;
	int unsupportedAttacks;
	int ambiguousAttacks;
	/** Why attacks were unsupported, with counts. */
	Map<String, Integer> unsupportedReasons;

	int damage;
	double expectedDamage;
	double damageStdDev;
	double damagePercentile;

	int hits;
	int rolls;
	double expectedHits;
	double accuracyPercentile;

	/** Luck of the damage rolls on hits that landed, independent of accuracy. */
	double damageRollPercentile;

	int maxHitObserved;
	int maxHitModel;
	/** True when a hitsplat was outside what the model allows, so the model is wrong for this setup. */
	boolean modelMismatch;
}

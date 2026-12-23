package com.runeparser.calc;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Value;

/**
 * One of the player's attacks: what the model expected and the hitsplats that actually landed.
 */
@Value
@AllArgsConstructor
public class ObservedAttack
{
	AttackModel model;
	List<Integer> hitsplats;
	boolean special;
	/**
	 * Why luck isn't judged for this attack although its damage is modelled (a boss whose hitpoints
	 * scale with the party); null when it is.
	 */
	String noLuckReason;

	public ObservedAttack(AttackModel model, List<Integer> hitsplats, boolean special)
	{
		this(model, hitsplats, special, null);
	}
}

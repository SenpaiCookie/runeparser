package com.runeparser.calc;

import lombok.Builder;
import lombok.Value;

/**
 * What an attack's damage depends on besides the player's setup and the target's stats: settings for
 * things the client can't tell us, and the state of the raid and the fight.
 */
@Value
@Builder(toBuilder = true)
public class CalcOptions
{
	/** Apply the black mask / slayer helmet bonus. */
	boolean onSlayerTask;

	/** Ranged strength of the darts loaded in a blowpipe. */
	@Builder.Default
	int blowpipeDartStrength = 35;

	/** The Tombs of Amascut raid level (0 outside ToA); raises ToA monsters' defence rolls. */
	int toaRaidLevel;

	/** The hard Kandarin diary is done: enchanted bolts' effects go off more often. */
	boolean kandarinHardDiary;

	/** The hitpoints the target has left, when the game shows them; else they follow from the table's. */
	Integer targetHitpoints;

	/** The target's flat armour when it isn't what the table says (Bork's grows during the fight). */
	Integer flatArmour;

	/** What the player's special attacks have lowered the target's defences by. */
	@Builder.Default
	DefenceDrain drain = DefenceDrain.NONE;
}

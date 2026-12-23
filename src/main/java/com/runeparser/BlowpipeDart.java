package com.runeparser;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Darts loaded in a blowpipe. The client doesn't expose them, so the user picks.
 */
@Getter
@RequiredArgsConstructor
public enum BlowpipeDart
{
	ADAMANT("Adamant", 17),
	RUNE("Rune", 26),
	AMETHYST("Amethyst", 28),
	DRAGON("Dragon", 35);

	private final String displayName;
	private final int rangedStrength;

	@Override
	public String toString()
	{
		return displayName;
	}
}

package com.runeparser.rank;

import lombok.Data;

/** What the server had about an account, and has deleted. */
@Data
public class DeletedData
{
	private int kills;
	private int runs;
	/** The account is banned, which it stays: the server keeps what it needs for that. */
	private boolean banned;
}

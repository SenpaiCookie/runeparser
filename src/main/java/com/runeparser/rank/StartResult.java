package com.runeparser.rank;

import lombok.Data;

/** The server's answer when a fight starts. */
@Data
public class StartResult
{
	/** Proof of when it started, by the server's own clock. */
	private String ticket;
}

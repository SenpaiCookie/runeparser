package com.runeparser.rank;

import lombok.Data;

/** The server's answer to "publish now". */
@Data
public class PublishResult
{
	/** Unix time (seconds) the kill or run became public. */
	private Long publicAt;
}

package com.runeparser.rank;

import java.util.List;
import lombok.Data;

/** The server's answer to "publish now". */
@Data
public class PublishResult
{
	/** Unix time (seconds) the kill or run became public. */
	private Long publicAt;
	/** Only after {@link RankingClient#publishAll}: the server's ids of the kills and runs that are public now. */
	private List<Long> kills;
	private List<Long> raids;
}

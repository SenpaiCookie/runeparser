package com.runeparser.rank;

import java.util.List;
import lombok.Data;

/**
 * The server's answer: where this kill's DPS ranks among other players' best kills of the same
 * boss (solo and group kills are ranked separately).
 */
@Data
public class RankingResult
{
	/** The kill's id on the server, for its timeline page. */
	private Long killId;
	/** All players. */
	private Ranking overall;
	/** Players whose setup DPS is within 10% of yours; null when your setup DPS is unknown. */
	private Ranking bracket;
	/** Unix time (seconds) the kill shows on the public site; null for servers without a publish delay. */
	private Long publicAt;
	/** Opens the kill on the site before it's public. Only you get it. */
	private String viewKey;
	/** False when the kill is stored but doesn't count in rankings; null from older servers. */
	private Boolean ranked;
	/** Why it doesn't count, e.g. no name shown or a failed plausibility check. */
	private List<String> notRanked;
	/** What it's still waiting for before it counts, e.g. the check of a new name. */
	private List<String> waiting;

	@Data
	public static class Ranking
	{
		/** 0-100; null when no other player has a kill to compare with yet. */
		private Double percentile;
		private int players;
	}
}

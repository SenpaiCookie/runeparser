package com.runeparser.rank;

import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * The server's answer for a raid run: where the total time ranks among other players' best runs
 * in the same raid, mode, team size (and ToA raid level), and where each room time ranks.
 */
@Data
public class RaidRankingResult
{
	private Long raidId;
	private RankingResult.Ranking overall;
	/** Room name -> percentile of your room time; missing when nobody else has that room yet. */
	private Map<String, Double> splits;
	private Long publicAt;
	private String viewKey;
	private Boolean ranked;
	private List<String> notRanked;
	private List<String> waiting;
}

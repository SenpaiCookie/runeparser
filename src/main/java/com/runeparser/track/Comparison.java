package com.runeparser.track;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Value;

/** A kill next to your own earlier ones of the same boss, to see whether you're getting better. */
@Getter
public final class Comparison
{
	/** What you did longer ago isn't how you play now. */
	private static final int MOST_KILLS = 10;
	/** With fewer, a single odd kill decides what's usual. */
	private static final int FEWEST_KILLS = 3;
	/** From this many players on, one more or less hardly matters. */
	private static final int CROWD = 6;
	/** The higher the raid level, the more hitpoints the bosses in the Tombs of Amascut have. */
	private static final int SAME_RAID_LEVEL = 50;
	/** The part of what's usual that a kill can be off by and still be as usual. */
	private static final double SAME = .05;

	public enum Verdict
	{
		BETTER,
		SAME,
		WORSE
	}

	@Value
	public static class Line
	{
		String text;
		/** Null when there is nothing to compare with. */
		Verdict verdict;
	}

	/** How many earlier kills it's compared with; 0 when there are too few. */
	private final int kills;
	private final Line time;
	private final Line ticksLost;
	private final Line damageTaken;

	/**
	 * @param tally what the kill cost you
	 * @param others the account's kills, this one and later ones too
	 */
	public Comparison(KillRecord kill, Tally tally, List<KillRecord> others)
	{
		List<KillRecord> earlier = others.stream().filter(other -> isAlike(kill, other))
			.sorted(Comparator.comparingLong(KillRecord::getTimestamp).reversed()).limit(MOST_KILLS).collect(Collectors.toList());
		if (earlier.size() < FEWEST_KILLS)
		{
			earlier = Collections.emptyList();
		}
		kills = earlier.size();
		time = line(kill.getDurationSeconds(), earlier, KillRecord::getDurationSeconds, 1, DurationParser::format, "");
		ticksLost = line(tally.getTicksLost(), earlier, other -> other.getTally().getTicksLost(), 1, Comparison::whole,
			tally.getTicksLost() == 1 ? " tick lost" : " ticks lost");
		damageTaken = line(tally.getDamageTaken(), earlier, other -> other.getTally().getDamageTaken(), 5, Comparison::whole, " damage taken");
	}

	/** Whether another kill came before this one and was the same kind of fight, to its end. */
	private static boolean isAlike(KillRecord kill, KillRecord other)
	{
		return !kill.isDied() && !other.isDied() && other.getTimestamp() < kill.getTimestamp() && Tally.isIn(other)
			&& Objects.equals(kill.getBoss(), other.getBoss())
			&& Objects.equals(kill.getMode(), other.getMode())
			&& Objects.equals(kill.getRaid(), other.getRaid())
			&& Math.min(CROWD, kill.getTeamSize()) == Math.min(CROWD, other.getTeamSize())
			&& Math.abs(raidLevel(kill) - raidLevel(other)) <= SAME_RAID_LEVEL;
	}

	private static int raidLevel(KillRecord kill)
	{
		return kill.getRaidLevel() == null ? 0 : kill.getRaidLevel();
	}

	/** @param least how much it can always be off by and still be as usual */
	private static Line line(double value, List<KillRecord> earlier, ToDoubleFunction<KillRecord> of, double least,
		DoubleFunction<String> format, String what)
	{
		String text = format.apply(value) + what;
		if (earlier.isEmpty())
		{
			return new Line(text, null);
		}
		double usual = middle(earlier.stream().mapToDouble(of).sorted().toArray());
		double off = value - usual;
		Verdict verdict = Math.abs(off) <= Math.max(least, SAME * usual) ? Verdict.SAME : off < 0 ? Verdict.BETTER : Verdict.WORSE;
		return new Line(text + ", usually " + format.apply(usual), verdict);
	}

	private static double middle(double[] sorted)
	{
		int half = sorted.length / 2;
		return sorted.length % 2 == 1 ? sorted[half] : (sorted[half - 1] + sorted[half]) / 2;
	}

	private static String whole(double value)
	{
		return String.valueOf(Math.round(value));
	}
}

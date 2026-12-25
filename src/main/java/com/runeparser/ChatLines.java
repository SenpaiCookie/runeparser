package com.runeparser;

import com.runeparser.track.DurationParser;
import com.runeparser.track.KillRecord;
import com.runeparser.track.RaidRecord;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.runelite.api.ChatMessageType;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.util.QuantityFormatter;

/**
 * The plugin's messages in your own chatbox, after a kill or a raid. Nobody else sees them.
 */
class ChatLines
{
	private final ChatMessageManager messages;
	/** Things only worth saying once a session, like being a boss's first player. */
	private final Set<String> said = new HashSet<>();

	ChatLines(ChatMessageManager messages)
	{
		this.messages = messages;
	}

	void killSummary(KillRecord record, int minAttacksForLuck)
	{
		if (record.isDied())
		{
			send(start().append(failedSummary(record)));
			return;
		}
		String damage = QuantityFormatter.formatNumber(record.getDamage());
		if (record.getOthersDamage() > 0)
		{
			int total = record.getDamage() + record.getOthersDamage();
			damage += " of " + QuantityFormatter.formatNumber(total) + " (" + Math.round(100.0 * record.getDamage() / total) + "%)";
		}
		if (record.getTeamSize() > 1)
		{
			damage += " in a group of " + record.getTeamSize();
		}

		ChatMessageBuilder message = start()
			.append(record.getBoss() + " in " + DurationParser.format(record.getDurationSeconds()) + ": you dealt " + damage
				+ " damage, ")
			.append(ChatColorType.HIGHLIGHT)
			.append(LuckText.twoDecimals(record.getDps()) + " DPS")
			.append(ChatColorType.NORMAL)
			.append(".");

		if (record.getSetupDps() != null)
		{
			message.append(" Your setup averages " + LuckText.twoDecimals(record.getSetupDps()) + " DPS.");
		}
		if (LuckText.hasLuck(record, minAttacksForLuck))
		{
			double luck = record.getLuckPercentile();
			message.append(" Luck: " + LuckText.ordinal(luck) + " percentile (" + LuckText.label(luck) + ").");
		}
		if (record.isModelMismatch())
		{
			message.append(" " + LuckText.mismatch(record));
		}
		send(message);
	}

	static String failedSummary(KillRecord record)
	{
		return "You died to " + record.getBoss() + " after " + DurationParser.format(record.getDurationSeconds())
			+ (record.getBossLeft() == null ? "" : ", with " + record.getBossLeft() + "% of its hitpoints left")
			+ ". The side panel shows what hit you.";
	}

	void killRank(KillRecord record)
	{
		if (record.isRoom())
		{
			return; // puzzle rooms aren't ranked as kills; the raid ranks their time
		}
		if (record.getNotRanked() != null && !record.getNotRanked().isEmpty())
		{
			String reason = record.getNotRanked().get(0);
			if (said.add("not ranked|" + reason))
			{
				send(start().append(record.getBoss() + " saved, but not ranked: " + reason + "."));
			}
			return;
		}
		ChatMessageBuilder message = start().append(record.getBoss() + " (" + (record.isSolo() ? "solo" : "group") + ") parse: ");
		if (record.getRankPercentile() == null)
		{
			if (!said.add("kill|" + record.getBoss() + "|" + record.getMode() + "|" + record.getTeamSize() + "|" + record.getRaidLevel()))
			{
				return;
			}
			message.append("you're the first player with a recorded kill.");
		}
		else
		{
			message.append(ChatColorType.HIGHLIGHT)
				.append(LuckText.parse(record.getRankPercentile(), record.getRankPlayers()))
				.append(ChatColorType.NORMAL);
			if (record.getBracketPercentile() != null)
			{
				message.append(", ")
					.append(ChatColorType.HIGHLIGHT)
					.append(LuckText.parse(record.getBracketPercentile(), record.getBracketPlayers()))
					.append(ChatColorType.NORMAL)
					.append(" with a similar setup");
			}
			message.append(".");
		}
		addWaiting(message, record.getWaiting());
		send(message);
	}

	/** Says once a session what results wait for before they count. */
	private void addWaiting(ChatMessageBuilder message, List<String> waiting)
	{
		if (waiting != null && !waiting.isEmpty() && said.add("waiting|" + waiting.get(0)))
		{
			message.append(" Not on the rankings yet: " + waiting.get(0) + ".");
		}
	}

	void raidSummary(RaidRecord record)
	{
		StringBuilder splits = new StringBuilder();
		double between = 0;
		for (RaidRecord.Split split : record.getSplits())
		{
			splits.append(splits.length() > 0 ? ", " : "").append(split.getRoom()).append(' ')
				.append(DurationParser.format(split.getDuration()));
			between += split.getBefore();
		}
		ChatMessageBuilder message = start()
			.append(raidLabel(record) + " in ")
			.append(ChatColorType.HIGHLIGHT)
			.append(DurationParser.format(record.getTotalSeconds()))
			.append(ChatColorType.NORMAL)
			.append(".");
		if (splits.length() > 0)
		{
			message.append(" " + splits + ". Between rooms " + DurationParser.format(between) + ".");
		}
		send(message);
	}

	void raidRank(RaidRecord record)
	{
		if (record.getNotRanked() != null && !record.getNotRanked().isEmpty())
		{
			String reason = record.getNotRanked().get(0);
			if (said.add("not ranked|" + reason))
			{
				send(start().append(raidLabel(record) + " saved, but not ranked: " + reason + "."));
			}
			return;
		}
		ChatMessageBuilder message = start().append(raidLabel(record) + " parse: ");
		if (record.getRankPercentile() == null)
		{
			if (!said.add("raid|" + raidLabel(record)))
			{
				return;
			}
			message.append("you're the first player with a recorded run.");
		}
		else
		{
			message.append(ChatColorType.HIGHLIGHT)
				.append(LuckText.parse(record.getRankPercentile(), record.getRankPlayers()))
				.append(ChatColorType.NORMAL)
				.append(".");
		}
		addWaiting(message, record.getWaiting());
		send(message);
	}

	void rankingsHint()
	{
		send(start().append("Open the RuneParser side panel to see that fight tick by tick. To watch your next kills as a replay, turn on the website there."));
	}

	static String raidLabel(RaidRecord record)
	{
		StringBuilder label = new StringBuilder(record.getRaid()).append(" (");
		if (record.getMode() != null)
		{
			label.append(record.getMode()).append(", ");
		}
		if (record.getRaidLevel() != null)
		{
			label.append("level ").append(record.getRaidLevel()).append(", ");
		}
		label.append(record.getTeamSize() == 1 ? "solo" : record.getTeamSize() + " players").append(')');
		return label.toString();
	}

	private static ChatMessageBuilder start()
	{
		return new ChatMessageBuilder()
			.append(ChatColorType.HIGHLIGHT)
			.append("RuneParser ")
			.append(ChatColorType.NORMAL);
	}

	private void send(ChatMessageBuilder message)
	{
		messages.queue(QueuedMessage.builder()
			.type(ChatMessageType.GAMEMESSAGE)
			.runeLiteFormattedMessage(message.build())
			.build());
	}
}

package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Collectors;
import net.runelite.client.config.ConfigManager;

/** The account's recent kills. Their timelines are in the {@link TimelineStore}. */
public class KillHistory extends SavedRecords<KillRecord>
{
	public KillHistory(ConfigManager configManager, Gson gson)
	{
		super(configManager, gson, "history", new TypeToken<List<KillRecord>>()
		{
		});
	}

	/**
	 * @param limit how many kills to keep, and how many failed ones: dying a lot shouldn't cost you your kills
	 * @return ids of the old kills dropped to stay within the limit
	 */
	public List<String> add(KillRecord record, int limit)
	{
		List<String> dropped = new ArrayList<>();
		records.add(0, record);
		int kept = 0;
		for (Iterator<KillRecord> it = records.iterator(); it.hasNext(); )
		{
			KillRecord old = it.next();
			if (old.isDied() == record.isDied() && ++kept > limit)
			{
				addId(dropped, old);
				it.remove();
			}
		}
		save();
		return dropped;
	}

	/** The kills of which it isn't counted yet what they cost you. */
	public List<KillRecord> withoutTally()
	{
		return records.stream().filter(record -> !Tally.isIn(record)).collect(Collectors.toList());
	}

	/**
	 * @return ids of the deleted kills
	 */
	public List<String> clear()
	{
		List<String> ids = new ArrayList<>();
		records.forEach(record -> addId(ids, record));
		unset();
		return ids;
	}

	/** Kills saved by early versions have no id. */
	private static void addId(List<String> ids, KillRecord record)
	{
		if (record.getId() != null)
		{
			ids.add(record.getId());
		}
	}
}

package com.runeparser.track;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.ArrayList;
import java.util.List;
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
	 * @return ids of the old kills dropped to stay within the limit
	 */
	public List<String> add(KillRecord record, int limit)
	{
		List<String> dropped = new ArrayList<>();
		records.add(0, record);
		while (records.size() > limit)
		{
			addId(dropped, records.remove(records.size() - 1));
		}
		save();
		return dropped;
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
